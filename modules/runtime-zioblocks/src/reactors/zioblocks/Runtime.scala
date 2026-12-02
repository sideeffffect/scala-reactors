package reactors.zioblocks

import reactors.*
import reactors.Engine.{Buffer, Next, Scheduler}
import zio.blocks.async.*
import zio.blocks.scope.{Resource, Unscoped}
import zio.blocks.streams.Stream

import java.util.concurrent.{Executors, ForkJoinPool, ScheduledExecutorService, TimeUnit}

/** A run result is plain data: it may leave a `Scope` (`import reactors.zioblocks.given`). */
given Unscoped[RunResult] = new Unscoped[RunResult] {}

/** A program that is running. */
trait Running:

  /** Schedules a physical action from outside the program. Thread-safe; does not block. */
  def schedule[T](a: Action[T], v: T, extra: Duration = Duration.Zero): Unit

  /** Feeds a stream of values into a physical action. */
  def feed[E, T](a: Action[T], values: Stream[E, T]): Async[Either[E, Unit]] =
    values.foreachAsync(v => Async.attempt(schedule(a, v)))

  /** Asks the program to stop at the next microstep. */
  def stop(): Unit

  /** The result, after every enclave has finished. */
  def join: Async[RunResult]

  /** Stops driving the program. Reactions already running finish; `join` never completes. */
  def cancel(): Unit

/** The reactor runtime on zio-blocks: one `Async` direct-style loop per enclave drives the shared
  * [[Engine]]. Waits are `Completer`s completed by a timer thread or a wake; nothing blocks a
  * thread while a program waits. Physical time is the system clock.
  */
object Runtime:

  /** Assembles and runs `main` until it stops. */
  def run(main: Reactor, cfg: RunConfig = RunConfig()): Async[RunResult] =
    Async.attempt(Assembly.of(main)).flatMap(run(_, cfg))

  // No `ensuring(cancel)`: cancelling a `Running` from its own completion leaves it unsettled.
  def run(asm: Assembly, cfg: RunConfig): Async[RunResult] = launch(asm, cfg).join

  /** Starts a program in the background. The resource cancels it on release. */
  def start(main: Reactor, cfg: RunConfig): Resource[Running] =
    Resource.acquireRelease(launch(Assembly.of(main), cfg))(_.cancel())

  def start(asm: Assembly, cfg: RunConfig): Resource[Running] =
    Resource.acquireRelease(launch(asm, cfg))(_.cancel())

  /** Physical time: ns since the epoch. */
  private def now(): Long =
    val i = java.time.Instant.now()
    i.getEpochSecond * 1_000_000_000L + i.getNano

  /** Timer for physical waits; tasks only complete a `Completer`. */
  private lazy val timer: ScheduledExecutorService =
    Executors.newSingleThreadScheduledExecutor { r =>
      val t = Thread(r, "reactors-zioblocks-timer")
      t.setDaemon(true)
      t
    }

  /** Completes a `Completer` in a new pool task. Called on a commonPool worker, `Completer.succeed`
    * runs the woken loop inline and nested (zio-blocks 0.0.56, `AsyncRunner.requestDrive`): one
    * enclave's wake then runs the next enclave on its stack, so a chain of enclaves runs on one
    * thread with a deep stack (1000 enclaves: no result in 390 s, 81 s with this hop).
    */
  private def later(complete: => Unit): Unit = ForkJoinPool.commonPool().execute(() => complete)

  /** `submit` runs at once on the caller (it only enqueues and wakes); blocking work gets its own
    * worker through `Async.start`.
    */
  private val platform: Platform = new Platform:
    def submit(f: Long => Unit): Unit = f(now())
    def submitBlocking(f: Long => Unit): Unit =
      val _ = Async.start(f(now()))

  private def launch(asm: Assembly, cfg: RunConfig): Running =
    val prog = Engine.program(asm, cfg, now(), platform)
    // Start behind a pending value, so the loops run on the async pool, not on this thread.
    val runs = prog.schedulers.map(s => Async.start(()).flatMap(_ => Driver(s).loop).start)
    val all = Async.collectAll(runs).map(rs => prog.merge(rs.toVector)).start
    new Running:
      def schedule[T](a: Action[T], v: T, extra: Duration): Unit =
        prog.schedule(a, v, extra, now())
      def stop(): Unit = prog.stop()
      def join: Async[RunResult] = all
      def cancel(): Unit =
        all.cancel()
        runs.foreach(_.cancel())

  /** The loop of one enclave, as described in [[Engine]]. */
  private final class Driver(s: Scheduler):

    def loop: Async[RunResult] = Async.async {
      var result: Option[RunResult] = None
      while result.isEmpty do
        s.resetSignal()
        val t0 = now()
        s.next(t0) match
          case Next.Await     => awaitSignal().await
          case Next.Finish(t) =>
            processTag(t, last = true).await
            result = Some(s.finishRun(t))
          case Next.Step(t, last) =>
            if !s.canProcess(t, t0) then awaitSignal().await
            else
              val early = waitUntil(t.time).await
              if !early && s.begin(t) then
                processTag(t, last).await
                if last then result = Some(s.finishRun(t))
      result.get
    }

    private def processTag(g: Tag, last: Boolean): Async[Unit] = Async.async {
      s.beginTag(g, now(), last)
      var batch = s.nextBatch()
      while batch.nonEmpty do
        val bufs = runBatch(batch).await
        s.commit(bufs, now())
        batch = s.nextBatch()
      s.endOfTag(g)
    }

    /** Sequential, or in at most `workers` groups on their own workers. */
    private def runBatch(batch: Vector[Int]): Async[Vector[(Int, Buffer)]] =
      if s.workers <= 1 || batch.size <= 1 then
        Async.attempt(batch.map(rid => s.runOne(rid, now())))
      else
        val size = (batch.size + s.workers - 1) / s.workers
        val groups = batch.grouped(size).toVector
        Async
          .collectAll(groups.map(g => Async.start(g.map(rid => s.runOne(rid, now())))))
          .map(_.flatten.toVector)

    /** Waits until physical time reaches `t`. True if woken early by an external event. */
    private def waitUntil(t: Long): Async[Boolean] =
      val d = t - now()
      if s.fast || d <= 0 then Async.succeed(false)
      else
        val c = new Completer[Boolean]
        val wake = () => later(c.succeed(true))
        s.onWake(wake)
        val f = timer.schedule((() => later(c.succeed(false))): Runnable, d, TimeUnit.NANOSECONDS)
        c.peek.map { early =>
          s.cancelWake(wake)
          val _ = f.cancel(false)
          early
        }

    /** Completes after a wake since the last `resetSignal`. */
    private def awaitSignal(): Async[Unit] =
      val c = new Completer[Unit]
      s.onWake(() => later(c.succeed(())))
      c.peek

/** Entry point used by generated `main` objects of the zio-blocks runtime. */
object LfMain:
  def run(main: Reactor, base: RunConfig, args: Array[String]): Unit =
    LfOptions.main(base, args)(cfg => Runtime.run(main, cfg).block)
