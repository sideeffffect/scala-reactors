package reactors

import reactors.Engine.Buffer

import java.util.concurrent.{ForkJoinPool, LinkedBlockingQueue, ThreadFactory, ThreadPoolExecutor}
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong, AtomicReference}
import java.util.concurrent.locks.LockSupport

/** Runs the reactions of one level on the calling thread and at most `workers - 1` helper threads,
  * as reactor-c's NP scheduler and reactor-cpp do: the thread that has the level runs reactions
  * itself, and it wakes a helper only for work that the helper can take (reactor-c
  * `_lf_sched_notify_workers` wakes `min(idle, reactions - 1)`). Helpers take reactions from one
  * shared index; nothing is handed over per reaction.
  *
  * Waking a parked thread costs microseconds, more than a trivial body. So a helper is woken only
  * for a level with at least [[LevelPool.Grain]] of work per thread, from the measured duration of
  * each reaction (unknown counts as one grain, so a first run is parallel). A level that takes
  * longer than predicted wakes helpers when the calling thread has spent one grain on it. The
  * schedule changes only speed: the engine commits a level in a fixed order.
  *
  * Only the calling thread (one enclave driver) calls [[run]]. Helpers are daemon threads that end
  * after 1 s idle.
  *
  * Kernel: mutable fields, arrays and atomics for speed (no allocation and no hand-off per
  * reaction; see `wiki/project/runtime-implementation.md`). No mutable state leaves it: [[run]]
  * returns an immutable vector.
  */
private[reactors] final class LevelPool(workers: Int, spinNs: Long = LevelPool.Spin):
  import LevelPool.*

  private val helpers = workers - 1

  /** Measured ns per reaction id, smoothed; -1 unknown. Read and written by the calling thread. */
  private var est = Array.empty[Long]

  /** The level that helpers may join; null between levels. Helpers that finished a level spin on it
    * for `spinNs` before they park.
    */
  @volatile private var current: Job = null
  private val spinning = AtomicInteger(0)

  private lazy val pool: ThreadPoolExecutor =
    val e = ThreadPoolExecutor(
      helpers,
      helpers,
      1,
      TimeUnit.SECONDS,
      LinkedBlockingQueue[Runnable](),
      helperThreads
    )
    e.allowCoreThreadTimeOut(true)
    e

  /** Runs `f` for each reaction of `batch` and returns the results in batch order. Rethrows the
    * first failure; after it, unclaimed reactions do not run.
    */
  def run(batch: Vector[Int], f: Int => (Int, Buffer)): Vector[(Int, Buffer)] =
    if helpers <= 0 || batch.size <= 1 then batch.map(f)
    else
      val job = Job(batch, f)
      job.wake(planned(batch))
      job.work(lead = true)
      job.await()
      current = null
      learn(batch, job.took)
      job.result()

  /** Helpers to wake at once: each thread of the level should get at least one grain of work. */
  private def planned(batch: Vector[Int]): Int =
    var sum = 0L
    batch.foreach(r => sum += (if r < est.length && est(r) >= 0 then est(r) else Grain))
    math.max(0, math.min(math.min(helpers, batch.size - 1).toLong, sum / Grain - 1)).toInt

  private def learn(batch: Vector[Int], took: Array[Long]): Unit =
    val top = batch.max
    if top >= est.length then
      val old = est.length
      est = java.util.Arrays.copyOf(est, math.max(top + 1, old * 2))
      java.util.Arrays.fill(est, old, est.length, -1L)
    var i = 0
    while i < batch.size do
      val r = batch(i)
      est(r) = if est(r) < 0 then took(i) else (3 * est(r) + took(i)) / 4
      i += 1

  /** One level: reactions are claimed through `next`; `left` counts the ones not yet finished. */
  private final class Job(batch: Vector[Int], f: Int => (Int, Buffer))
      extends Runnable,
        ForkJoinPool.ManagedBlocker:
    private val n = batch.size
    private val out = new Array[(Int, Buffer)](n)
    val took = new Array[Long](n)
    private val next = AtomicInteger(0)
    private val left = AtomicInteger(n)
    private val failure = AtomicReference[Throwable](null)
    @volatile private var waiter: Thread = null
    private var woken = 0 // calling thread only
    private val start = System.nanoTime()

    def run(): Unit =
      work(lead = false)
      linger(this)

    /** Wakes up to `k` more helpers, never more than unclaimed reactions. Calling thread only. */
    def wake(k: Int): Unit =
      val m = math.min(math.min(k, helpers - woken), n - next.get)
      if m > 0 then current = this
      // Spinning helpers join without a wake. Read after `current` is set (see `linger`).
      var i = math.min(spinning.get, math.max(m, 0))
      while i < m do
        pool.execute(this)
        i += 1
      woken += math.max(m, 0)

    // A fatal error on a helper must still reach the calling thread, which would otherwise wait.
    @annotation.nowarn("msg=Catching Throwable")
    def work(lead: Boolean): Unit =
      var i = next.getAndIncrement()
      while i < n do
        val t0 = System.nanoTime()
        try if failure.get == null then out(i) = f(batch(i))
        catch case e: Throwable => failure.compareAndSet(null, e)
        val t1 = System.nanoTime()
        took(i) = t1 - t0
        if left.decrementAndGet() == 0 then
          val w = waiter
          if w != null then LockSupport.unpark(w)
        if lead && woken < helpers && t1 - start >= Grain then wake(helpers)
        i = next.getAndIncrement()

    /** Waits until helpers have finished the reactions they claimed. */
    def await(): Unit =
      val end = System.nanoTime() + spinNs
      while left.get != 0 && System.nanoTime() < end do Thread.onSpinWait()
      if left.get != 0 then
        waiter = Thread.currentThread()
        ForkJoinPool.managedBlock(this)

    def isReleasable: Boolean = left.get == 0
    def block(): Boolean =
      if left.get != 0 then LockSupport.park(this)
      left.get == 0

    def result(): Vector[(Int, Buffer)] =
      val e = failure.get
      if e != null then throw e
      out.toVector

  /** Spins for the next level, joins it, and repeats; returns to the pool (and parks) after
    * `spinNs` without one. `spinning` is lowered before the last look at `current`, and `wake`
    * reads `spinning` after it sets `current`: so a helper that `wake` counts sees the level.
    */
  private def linger(done: Job): Unit =
    var seen = done
    var go = spinNs > 0
    while go do
      spinning.incrementAndGet()
      val end = System.nanoTime() + spinNs
      var c = current
      while ((c eq null) || (c eq seen)) && System.nanoTime() < end do
        Thread.onSpinWait()
        c = current
      spinning.decrementAndGet()
      c = current
      if (c ne null) && (c ne seen) then
        c.work(lead = false)
        seen = c
      else go = false

private[reactors] object LevelPool:

  /** How long an idle helper, and the calling thread at the end of a level, spin before they park:
    * longer than the gap between two levels of one tag, so a fast-mode run of heavy levels keeps
    * its helpers awake.
    */
  val Spin: Long = 50_000L

  /** Work per thread that pays for waking a helper (a futex wake and a queue hand-off take 5–50 µs
    * on a loaded machine).
    */
  val Grain: Long = 20_000L

  private val helperThreads: ThreadFactory = r =>
    val t = Thread(r, s"reactor-worker-${threadIds.incrementAndGet()}")
    t.setDaemon(true)
    t

  private val threadIds = AtomicLong()
