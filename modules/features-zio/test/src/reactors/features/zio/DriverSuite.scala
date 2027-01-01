package reactors.features.zio

import _root_.zio.blocks.streams.Stream
import reactors.*
import reactors.zio.{Runtime, given}

import java.util.concurrent.{CancellationException, CountDownLatch, CyclicBarrier, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

/** The thread behaviour of the ZIO driver: cancel, failure, interrupt, blocking bodies, feed. */
class DriverSuite extends munit.FunSuite:

  private val live = RunConfig(keepalive = true)

  /** A physical action with a source; `stopped` opens when the source stops. */
  private final class Sourced(stopped: CountDownLatch, onEvent: Int => Int) extends Stateless:
    val out = Output[Int]
    val in =
      PhysicalAction[Int](source = Some(Source.callback[Int](_ => () => stopped.countDown())))
    override def outputs = Vector(out)
    override def actions = Vector(in)
    override def reactions =
      Vector(Reaction[S].on(in).effects(out)((s, v) => (s, out := onEvent(v(in).getOrElse(0)))))

  /** `n` enclaves; each body waits until all bodies run at the same time. */
  private final class Together(n: Int, meet: () => Int) extends Stateless:
    final class One extends Stateless:
      val out = Output[Int]
      override def outputs = Vector(out)
      override def reactions =
        Vector(Reaction[S].on(startup).effects(out)((s, _) => (s, out := meet())))
    val ones = Bank(n, enclave = true)(_ => One())
    override def children = Vector(ones)

  private def opens(l: CountDownLatch): Boolean = l.await(5, TimeUnit.SECONDS)

  test("cancel ends a waiting program: join fails and its sources stop") {
    val stopped = CountDownLatch(1)
    Runtime.start(Sourced(stopped, identity), live).use { run =>
      run.cancel()
      val _ = intercept[CancellationException](run.join())
    }
    assert(opens(stopped), "the source still runs")
  }

  test("cancel after the end keeps the result") {
    Runtime.start(Sourced(CountDownLatch(1), identity), RunConfig(fast = true)).use { run =>
      val r = run.join()
      run.cancel()
      assertEquals(run.join(), r)
    }
  }

  test("a body that throws fails join with its exception and stops the sources") {
    val stopped = CountDownLatch(1)
    val main = Sourced(stopped, _ => sys.error("boom"))
    Runtime.start(main, live).use { run =>
      run.schedule(main.in, 1)
      val e = intercept[Throwable](run.join())
      assert(e.toString.contains("boom"), e.toString)
    }
    assert(opens(stopped), "the source still runs")
  }

  test("an interrupt of the thread in run stops the program") {
    val stopped = CountDownLatch(1)
    val seen = AtomicReference[Option[Throwable]](None)
    val t = Thread.ofPlatform().start { () =>
      try { val _ = Runtime.run(Sourced(stopped, identity), live) }
      catch case e: Throwable => seen.set(Some(e))
    }
    Thread.sleep(200)
    t.interrupt()
    t.join(5000)
    assert(seen.get.exists(_.isInstanceOf[InterruptedException]), seen.get.toString)
    assert(opens(stopped), "the source still runs")
  }

  test("blocking bodies of more enclaves than processors run at the same time") {
    val n = java.lang.Runtime.getRuntime.nn.availableProcessors * 2 + 2
    val all = CyclicBarrier(n)
    val r = Runtime.run(Together(n, () => all.await(10, TimeUnit.SECONDS)), RunConfig(fast = true))
    assertEquals(r.trace.size, n)
  }

  test("feed schedules every value of a stream, in order") {
    val main = Sourced(CountDownLatch(1), identity)
    val r = Runtime.start(main, live).use { run =>
      assertEquals(run.feed(main.in, Stream(1, 2, 3)), Right(()))
      Thread.sleep(200)
      run.stop()
      run.join()
    }
    assertEquals(r.valuesOf("main.out").map(_._2), Vector[Any](1, 2, 3))
  }
