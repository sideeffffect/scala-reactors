package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import reactors.Engine.Buffer

import java.util.concurrent.{ForkJoinPool, LinkedBlockingQueue, ThreadFactory, ThreadPoolExecutor}
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.{
  AtomicInteger,
  AtomicLong,
  AtomicLongArray,
  AtomicReference,
  AtomicReferenceArray
}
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
  * returns an immutable vector. Separation-checked: only the calling thread's update methods
  * change `est`, `woken` and `current`; helpers get a read-only view (`Runnable^{this.rd}`).
  */
private[reactors] final class LevelPool(workers: Int, spinNs: Long = LevelPool.Spin)
    extends caps.Mutable:
  import LevelPool.*

  private val helpers = workers - 1

  /** Measured ns per reaction id, smoothed; -1 unknown. Calling thread only (update methods). */
  private var est: Array[Long]^ = new Array[Long](0)

  /** The level that helpers may join; null between levels. Helpers that finished a level spin on it
    * for `spinNs` before they park. Written by the calling thread only (update methods).
    */
  @volatile private var current: Job | Null = null

  /** Helpers woken for the current level. Calling thread only. */
  private var woken = 0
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
  update def run(batch: Vector[Int], f: Int -> (Int, Buffer)): Vector[(Int, Buffer)] =
    if helpers <= 0 || batch.size <= 1 then batch.map(f)
    else
      val job = Job(batch, f, spinNs)
      woken = 0
      wake(job, planned(batch))
      lead(job)
      job.await()
      current = null
      learn(batch, job.took)
      job.result()

  // `private[LevelPool]`, not `private`: a `private update def` trips -Wunused.

  /** The calling thread's share of the level; it wakes all helpers once it has spent one grain. */
  private[LevelPool] update def lead(job: Job): Unit =
    var i = job.claim()
    while i < job.n do
      val t1 = job.runClaimed(i)
      if woken < helpers && t1 - job.start >= Grain then wake(job, helpers)
      i = job.claim()

  /** Wakes up to `k` more helpers, never more than unclaimed reactions. */
  private[LevelPool] update def wake(job: Job, k: Int): Unit =
    val m = math.min(math.min(k, helpers - woken), job.unclaimed)
    if m > 0 then current = job
    // Spinning helpers join without a wake. Read after `current` is set (see `linger`).
    var i = math.min(spinning.get, math.max(m, 0))
    if i < m then
      // Helpers get the read-only view of the pool: they cannot change `est`, `woken`, `current`.
      val helper: Runnable^{this.rd} = () =>
        job.work()
        linger(job)
      while i < m do
        pool.execute(helper)
        i += 1
    woken += math.max(m, 0)

  /** Helpers to wake at once: each thread of the level should get at least one grain of work. */
  private def planned(batch: Vector[Int]): Int =
    var sum = 0L
    batch.foreach(r => sum += (if r < est.length && est(r) >= 0 then est(r) else Grain))
    math.max(0, math.min(math.min(helpers, batch.size - 1).toLong, sum / Grain - 1)).toInt

  private[LevelPool] update def learn(batch: Vector[Int], took: AtomicLongArray): Unit =
    val top = batch.max
    if top >= est.length then
      val old = est.length
      // Not `Arrays.copyOf`, `clone` nor `Array.fill`: in a separation-checked file they break
      // the arrays and enum `values` of files compiled after it (register S3-1). Assign the new
      // array to the field first, then fill it.
      val prev = est
      est = new Array[Long](math.max(top + 1, old * 2))
      var j = 0
      while j < est.length do
        est(j) = if j < old then prev(j) else -1L
        j += 1
    var i = 0
    while i < batch.size do
      val r = batch(i)
      val t = took.getPlain(i)
      est(r) = if est(r) < 0 then t else (3 * est(r) + t) / 4
      i += 1

  /** Spins for the next level, joins it, and repeats; returns to the pool (and parks) after
    * `spinNs` without one. `spinning` is lowered before the last look at `current`, and `wake`
    * reads `spinning` after it sets `current`: so a helper that `wake` counts sees the level. A
    * helper thread runs it: not an update method, so it only reads the pool.
    */
  private[LevelPool] def linger(done: Job): Unit =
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
      c match
        case job: Job if job ne seen =>
          job.work()
          seen = job
        case _ => go = false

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

  /** One level, shared by the calling thread and the helpers: reactions are claimed through
    * `next`; `left` counts the ones not yet finished. Each index of `out` and `took` is written by
    * the thread that claimed it, with plain writes, read after `left` reached 0. Not `Mutable`:
    * every thread changes it, through atomics (which capture checking does not track).
    */
  private final class Job(batch: Vector[Int], f: Int -> (Int, Buffer), spinNs: Long)
      extends ForkJoinPool.ManagedBlocker:
    val n: Int = batch.size
    private val out = AtomicReferenceArray[(Int, Buffer)](n)
    val took: AtomicLongArray = AtomicLongArray(n)
    private val next = AtomicInteger(0)
    private val left = AtomicInteger(n)
    private val failure = AtomicReference[Throwable](null)
    private val waiter = AtomicReference[Thread](null)
    val start: Long = System.nanoTime()

    def claim(): Int = next.getAndIncrement()
    def unclaimed: Int = n - next.get

    /** Runs claimed reaction `i`; returns the time it ended. */
    // A fatal error on a helper must still reach the calling thread, which would otherwise wait.
    def runClaimed(i: Int): Long =
      val t0 = System.nanoTime()
      try if failure.get == null then out.setPlain(i, f(batch(i)))
      catch case e: Throwable => failure.compareAndSet(null, e)
      val t1 = System.nanoTime()
      took.setPlain(i, t1 - t0)
      if left.decrementAndGet() == 0 then
        val w = waiter.get
        if w != null then LockSupport.unpark(w)
      t1

    /** A helper's share: claims and runs reactions until none is left. */
    def work(): Unit =
      var i = claim()
      while i < n do
        val _ = runClaimed(i)
        i = claim()

    /** Waits until helpers have finished the reactions they claimed. */
    def await(): Unit =
      val end = System.nanoTime() + spinNs
      while left.get != 0 && System.nanoTime() < end do Thread.onSpinWait()
      if left.get != 0 then
        waiter.set(Thread.currentThread())
        ForkJoinPool.managedBlock(this)

    def isReleasable: Boolean = left.get == 0
    def block(): Boolean =
      if left.get != 0 then LockSupport.park(this)
      left.get == 0

    def result(): Vector[(Int, Buffer)] =
      val e = failure.get
      if e != null then throw e
      Vector.tabulate(n)(out.getPlain)
