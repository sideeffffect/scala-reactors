package reactors

import reactors.Engine.Buffer

import java.lang.management.ManagementFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/** [[LevelPool]]: results in batch order, helpers only for heavy levels, failures reach the caller.
  */
class LevelPoolSuite extends munit.FunSuite:

  private def spin(ns: Long): Unit =
    val end = System.nanoTime() + ns
    while System.nanoTime() < end do Thread.onSpinWait()

  /** Runs `batch`; each reaction spins `ns` and records its thread. */
  private def level(p: LevelPool, batch: Vector[Int], ns: Long) =
    val threads = ConcurrentHashMap.newKeySet[Thread]()
    val out = p.run(
      batch,
      rid =>
        threads.add(Thread.currentThread())
        spin(ns)
        rid -> new Buffer()
    )
    (out.map(_._1), threads.size)

  test("results come in batch order, each reaction once") {
    val p = LevelPool(4)
    val batch = Vector(7, 3, 9, 1, 4, 8, 2, 6)
    for _ <- 1 to 50 do assertEquals(level(p, batch, 0L)._1, batch)
  }

  test("a heavy level runs on helpers too") {
    val p = LevelPool(4)
    // 8 × 2 ms: a helper wakes long before the calling thread could run them all.
    val (out, threads) = level(p, Vector.range(0, 8), 2_000_000L)
    assertEquals(out, Vector.range(0, 8))
    assert(threads > 1, s"threads: $threads")
  }

  test("back-to-back heavy levels: spinning helpers join, results stay in order") {
    // Long spin: helpers of one level are still spinning when the next level starts.
    val p = LevelPool(4, spinNs = 1_000_000_000L)
    val batch = Vector.range(0, 6)
    // Each reaction waits until a second thread runs one, so a busy machine cannot fail the test. A
    // level without a helper ends at the deadline.
    for n <- 1 to 200 do
      val threads = ConcurrentHashMap.newKeySet[Thread]()
      val deadline = System.nanoTime() + 20_000_000_000L
      val out = p.run(
        batch,
        rid =>
          threads.add(Thread.currentThread())
          spin(30_000L)
          while threads.size < 2 && System.nanoTime() < deadline do Thread.`yield`()
          rid -> new Buffer()
      )
      assertEquals(out.map(_._1), batch)
      assert(threads.size > 1, s"level $n ran without a helper")
  }

  test("no spin: helpers park and are woken for each level") {
    val p = LevelPool(4, spinNs = 0L)
    for _ <- 1 to 50 do assertEquals(level(p, Vector.range(0, 6), 30_000L)._1, Vector.range(0, 6))
  }

  test("trivial levels stay on the calling thread and start no thread per level") {
    val p = LevelPool(4)
    val batch = Vector.range(0, 10)
    val _ = level(p, batch, 0L) // first run: durations unknown, helpers may wake
    val mx = ManagementFactory.getThreadMXBean
    val started = mx.getTotalStartedThreadCount
    val helped = (1 to 1000).count(_ => level(p, batch, 0L)._2 > 1)
    // Old ZIO runtime: one new thread per group, 3 per level of 10 with 4 workers.
    assert(mx.getTotalStartedThreadCount - started <= 10, "threads started per level")
    // A level wakes helpers only after one grain (20 µs) on it: a GC pause may do it.
    assert(helped <= 50, s"levels with helpers: $helped of 1000")
  }

  test("the first failure reaches the caller; later reactions do not run") {
    // No spin: a thread that has no more reactions parks.
    val p = LevelPool(4, spinNs = 0L)
    val boom = RuntimeException("boom")
    val ran = ConcurrentHashMap.newKeySet[Int]()
    val thrower = AtomicReference[Option[Thread]](None)
    val deadline = System.nanoTime() + 20_000_000_000L
    // The pool records the failure some time after the throw. The thrower parks only after that.
    def failureRecorded: Boolean =
      thrower.get.exists(t =>
        t.getState == Thread.State.WAITING || t.getState == Thread.State.TIMED_WAITING
      )
    val e = intercept[RuntimeException](
      p.run(
        Vector.range(0, 8),
        rid =>
          ran.add(rid)
          if rid == 0 then
            thrower.set(Some(Thread.currentThread()))
            throw boom
          while !failureRecorded && System.nanoTime() < deadline do Thread.`yield`()
          rid -> new Buffer()
      )
    )
    assert(e eq boom)
    // Each other thread had at most one reaction when the failure was recorded.
    assert(ran.size <= 4, s"ran: $ran")
  }

  test("a fatal error on any thread reaches the caller, without a hang") {
    val p = LevelPool(4)
    // Not `intercept`: munit rethrows fatal errors.
    val caught =
      try
        val _ = p.run(
          Vector.range(0, 8),
          rid =>
            spin(1_000_000L)
            throw StackOverflowError(s"in $rid")
        )
        None
      catch case e: StackOverflowError => Some(e)
    assert(caught.isDefined)
  }
