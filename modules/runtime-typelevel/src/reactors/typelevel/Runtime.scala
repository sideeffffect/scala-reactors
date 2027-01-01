package reactors.typelevel

import cats.effect.{IO, Outcome, Resource}
import cats.effect.std.Dispatcher
import cats.syntax.all.*
import reactors.*
import reactors.Engine.{Buffer, Next, Scheduler}

import java.util.concurrent.{LinkedBlockingQueue, ThreadFactory, ThreadPoolExecutor, TimeUnit}
import java.util.concurrent.atomic.AtomicLong
import scala.concurrent.{ExecutionContext, Promise}
import scala.concurrent.duration.FiniteDuration

/** A program that is running. */
trait Running:

  /** Schedules a physical action from outside the program. */
  def schedule[T](a: Action[T], v: T, extra: Duration = Duration.Zero): IO[Unit]

  /** Feeds a stream of values into a physical action. */
  def feed[T](a: Action[T], values: fs2.Stream[IO, T]): IO[Unit] =
    values.evalMap(schedule(a, _)).compile.drain

  /** Asks the program to stop at the next microstep. */
  def stop: IO[Unit]

  /** Waits until the program has ended. Fails as the program failed, or with [[RunCancelled]] if
    * the resource was released before the end.
    */
  def join: IO[RunResult]

/** The reactor runtime on cats-effect: one fiber per enclave drives the shared [[Engine]]. Physical
  * time is `IO.realTime`, so `TestControl` runs programs in virtual time.
  */
private[typelevel] trait RuntimeOps:

  /** Assembles and runs `main` until it stops. */
  def run(main: Reactor, cfg: RunConfig = RunConfig()): IO[RunResult] =
    IO(Assembly.of(main)).flatMap(run(_, cfg))

  def run(asm: Assembly, cfg: RunConfig): IO[RunResult] = start(asm, cfg).use(_.join)

  /** Starts a program in the background. The resource cancels it on release. */
  def start(main: Reactor, cfg: RunConfig): Resource[IO, Running] =
    Resource.eval(IO(Assembly.of(main))).flatMap(start(_, cfg))

  def start(asm: Assembly, cfg: RunConfig): Resource[IO, Running] =
    start(asm, cfg, BodyTime.Real)

  /** As [[start]]. `BodyTime.Virtual` under `TestControl`: synchronous body code takes no virtual
    * time; the virtual cost of a body becomes an `IO.sleep` after it. On the real clock (LF
    * `@wcet`, [[LfMain]]) that sleep is real.
    */
  private[reactors] def start(
      main: Reactor,
      cfg: RunConfig,
      bodyTime: BodyTime
  ): Resource[IO, Running] =
    Resource.eval(IO(Assembly.of(main))).flatMap(start(_, cfg, bodyTime))

  /** As `start`; `watch` sees each port write when its level commits (console output of an
    * interactive program, or a test driver that follows the run, outside the pure bodies). Not for
    * programs with mutations: their port ids change.
    */
  def start(
      main: Reactor,
      cfg: RunConfig,
      bodyTime: BodyTime,
      watch: Watch
  ): Resource[IO, Running] =
    Resource.eval(IO(Assembly.of(main))).flatMap { asm =>
      if asm.hasMutations then
        Resource.raiseError[IO, Running, Throwable](
          ReactorError("a watch cannot follow a program with mutations")
        )
      else start(asm, cfg, bodyTime, Some(watch))
    }

  /** Sees a port write of a running program: the tag relative to the start time, the port's fully
    * qualified name and the value. Runs on a driver thread: keep it short, do not block.
    */
  type Watch = (Tag, String, Any) => Unit

  private def start(
      asm: Assembly,
      cfg: RunConfig,
      bodyTime: BodyTime,
      watch: Option[Watch] = None
  ): Resource[IO, Running] =
    for
      dispatcher <- Dispatcher.parallel[IO](await = false)
      startTime <- Resource.eval(now)
      prog <- Resource.eval(
        IO(Engine.program(asm, cfg, startTime, platform(dispatcher, bodyTime)))
      )
      running <- launch(prog, watch)
    yield running

  private def launch(prog: Engine.Program, watch: Option[Watch]): Resource[IO, Running] =
    releasing(prog) >> drive(prog, watch).background.map(running(prog, _))

  /** Stops the program's sources at the end, after its fibers. */
  private def releasing(prog: Engine.Program): Resource[IO, Unit] =
    Resource.make(IO.unit)(_ => IO(prog.release()))

  private def drive(prog: Engine.Program, watch: Option[Watch]): IO[RunResult] =
    val seen = watch.map(w =>
      (t: Tag, p: Int, v: Any) => w(t.relativeTo(prog.startTime), prog.asm.portFqn(p), v)
    )
    prog.schedulers.parTraverse(s => onOwnThreads(s)(Driver(s, seen).loop)).map(prog.merge)

  private def running(
      prog: Engine.Program,
      end: IO[Outcome[IO, Throwable, RunResult]]
  ): Running =
    new Running:
      def schedule[T](a: Action[T], v: T, extra: Duration): IO[Unit] =
        now.flatMap(t => IO(prog.schedule(a, v, extra, t)))
      def stop: IO[Unit] = IO(prog.stop())
      def join: IO[RunResult] = end.flatMap(_.embed(IO.raiseError(RunCancelled())))

  // Federation

  /** Runs every federate of `main` and its RTI in this JVM, connected by `transport` (default: in
    * memory, no latency). The result merges the traces of all federates.
    */
  def runFederation(
      main: Federation,
      cfg: RunConfig = RunConfig(),
      transport: Transport = Transport.inMemory(),
      startDelay: Duration = Duration.Zero,
      bodyTime: BodyTime = BodyTime.Real
  ): IO[RunResult] =
    federationResults(main, cfg, transport, startDelay, bodyTime).map(rs =>
      Engine.checkUnhandled(Engine.merge(rs.map(_.startTime).min, rs))
    )

  /** As [[runFederation]], one result per federate. A fault without a supervisor in a federate
    * stops the federation and is in [[RunResult.unhandled]] (`runFederation` fails then). A
    * federate that fails does not stop the others: the run fails with [[FederationFailed]] after
    * all have ended, with the others' results.
    */
  def federationResults(
      main: Federation,
      cfg: RunConfig = RunConfig(),
      transport: Transport = Transport.inMemory(),
      startDelay: Duration = Duration.Zero,
      bodyTime: BodyTime = BodyTime.Real
  ): IO[Vector[RunResult]] =
    IO(Assembly.of(main)).flatMap { asm =>
      rti(asm, transport, startDelay)
        .use { done =>
          asm.federates.indices.toVector
            .parTraverse(i => runFederate(asm, i, cfg, transport, bodyTime).attempt) <* done
        }
        .flatMap(rs => IO.fromEither(FederationFailed.collect(rs)))
    }

  /** Runs federate `index` of `asm` in this process. It joins `transport`, builds its program, says
    * hello to the RTI, waits for the start time, then runs until the federation stops.
    */
  def runFederate(
      asm: Assembly,
      index: Int,
      cfg: RunConfig,
      transport: Transport,
      bodyTime: BodyTime = BodyTime.Real
  ): IO[RunResult] =
    startFederate(asm, index, cfg, transport, bodyTime).use(_.flatMap(_.join))

  /** As [[runFederate]], in the background: the program can be driven from outside. The inner `IO`
    * waits until the RTI has sent the start time; it fails if the RTI fails before. The RTI needs
    * every federate for that: in one process, start them all before you wait. The resource cancels
    * the federate on release; if it has not ended by then, the RTI counts it as failed.
    */
  def startFederate(
      asm: Assembly,
      index: Int,
      cfg: RunConfig,
      transport: Transport,
      bodyTime: BodyTime = BodyTime.Real
  ): Resource[IO, IO[Running]] =
    for
      dispatcher <- Dispatcher.parallel[IO](await = false)
      ended <- Resource.eval(IO.ref(false))
      link <- Resource.make(IO(FederateLink(asm, index, transport)))(l =>
        ended.get.flatMap(ok => IO(if ok then l.close() else l.fail()))
      )
      prog <- Resource.eval(IO(Engine.federate(asm, cfg, platform(dispatcher, bodyTime), link)))
      _ <- releasing(prog)
      _ <- Resource.eval(now.flatMap(t => IO(link.hello(t))))
      started <- Resource.eval(IO.deferred[Either[Throwable, Unit]])
      // `async` with a finalizer: the wait for the RTI can be cancelled.
      start = IO
        .async[Long](cb => IO(link.onStart(cb)).as(Some(IO.unit)))
        .flatMap(t => IO(prog.start(t)))
        .guaranteeCase {
          case Outcome.Succeeded(_) => started.complete(Right(())).void
          case Outcome.Errored(e)   => started.complete(Left(e)).void
          case Outcome.Canceled()   => started.complete(Left(RunCancelled())).void
        }
      end <- (start *> drive(prog, None) <* ended.set(true)).background
      // Released first: also a fiber cancelled before its first step ends the wait.
      _ <- Resource.onFinalize(started.complete(Left(RunCancelled())).void)
    yield started.get.rethrow.as(running(prog, end))

  /** Starts the RTI of `asm` on `transport`. The inner `IO` waits for its end: every federate has
    * finished, or the resource was released before.
    */
  def rti(asm: Assembly, transport: Transport, startDelay: Duration): Resource[IO, IO[RtiEnd]] =
    // A `Promise`, not a `Deferred` through a `Dispatcher`: the release reports the end too, and a
    // dispatcher that closes at that moment can drop it. The wait can be cancelled.
    Resource
      .make(IO {
        val ended = Promise[RtiEnd]()
        (Rti(asm, transport, startDelay, e => ended.success(e): Unit), ended.future)
      })((r, _) => IO(r.close()))
      .map((_, ended) =>
        IO.async(cb =>
          IO(ended.onComplete(r => cb(r.toEither))(using ExecutionContext.parasitic))
            .as(Some(IO.unit))
        )
      )

  private val now: IO[Long] = IO.realTime.map(_.toNanos)

  /** Runs an enclave's loop on its own thread when bodies take real time, as reactor-c runs
    * reactions on its worker threads; the other `workers - 1` are the helpers of the driver's
    * [[LevelPool]]. A pure body may still compute long; on a compute worker it would hold the
    * fibers queued there (a federate missed a stop grant for its peer's 500 ms busy body). Unlike
    * `IO.blocking` per body, this costs no thread hand-off per reaction. `BodyTime.Virtual`
    * (`TestControl`) stays on the compute pool.
    */
  private def onOwnThreads[A](s: Scheduler)(io: IO[A]): IO[A] =
    if !s.realBodies then io
    else IO(ownThreads(1)).flatMap(e => io.evalOn(ExecutionContext.fromExecutor(e)))

  /** `n` threads that end after 1 s idle. No `shutdown`: a fiber may still resume on the pool after
    * the loop (a run that fails, then cancels), and a shut-down pool would drop it.
    */
  private def ownThreads(n: Int): ThreadPoolExecutor =
    val e = ThreadPoolExecutor(n, n, 1, TimeUnit.SECONDS, LinkedBlockingQueue(), enclaveThreads)
    e.allowCoreThreadTimeOut(true)
    e

  private val enclaveThreads: ThreadFactory = r =>
    val t = Thread(r, s"reactor-enclave-${threadIds.incrementAndGet()}")
    t.setDaemon(true)
    t

  // Counter for unique thread names only; threads of several runs may start at once.
  private val threadIds = AtomicLong()

  /** Background work through the run's `Dispatcher`. After the run it is released; work submitted
    * then (a late callback of a foreign thread) is dropped.
    */
  private def platform(d: Dispatcher[IO], body: BodyTime): Platform = new Platform:
    override def bodyTime: BodyTime = body
    private def fire(io: IO[Unit]): Unit =
      try d.unsafeRunAndForget(io)
      catch case _: IllegalStateException => ()
    def submit(f: Long => Unit): Unit = fire(now.flatMap(t => IO(f(t))))
    def submitBlocking(f: Long => Unit): Unit = fire(now.flatMap(t => IO.blocking(f(t))))
    // `IO.sleep`: under `TestControl` a maxwait wake follows the virtual clock.
    override def wakeAfter(ns: Long)(f: () => Unit): Unit =
      fire(IO.sleep(FiniteDuration(ns, TimeUnit.NANOSECONDS)) *> IO(f()))

  /** The loop of one enclave, as described in [[Engine]]. */
  private final class Driver(s: Scheduler, seen: Option[(Tag, Int, Any) => Unit]):

    def loop: IO[RunResult] =
      IO(s.resetSignal()) *> now.flatMap(t => IO(s.next(t)).map(t -> _)).flatMap {
        case (_, Next.Await)         => awaitSignal *> loop
        case (_, Next.Finish(t))     => finish(t)
        case (n, Next.Step(t, last)) =>
          IO(s.canProcess(t, n)).flatMap { ok =>
            if !ok then awaitSignal *> loop
            else
              waitUntil(t.time).flatMap { early =>
                now.flatMap(n2 => IO(!early && s.begin(t, n2))).flatMap { go =>
                  if !go then loop
                  else if last then finish(t)
                  else processTag(t, last = false) *> loop
                }
              }
          }
      }

    private def finish(t: Tag): IO[RunResult] = processTag(t, last = true) *> IO(s.finishRun(t))

    private def processTag(g: Tag, last: Boolean): IO[Unit] =
      now.flatMap(t => IO(s.beginTag(g, t, last))) *> runLevels(g) *> now.flatMap(t =>
        IO(s.endOfTag(g, t))
      )

    /** Waits until the links read by the next level are known (federates only). */
    private def ready: IO[Unit] =
      IO(s.resetSignal()) *> now.flatMap(t => IO(s.ready(t))).flatMap { ok =>
        if ok then IO.unit else awaitSignal *> ready
      }

    /** Runs one reaction, then waits the virtual cost of its body (`BodyTime.Virtual`). A body in
      * real time runs on the enclave's own threads ([[onOwnThreads]]), so it may compute long.
      */
    private def runOne(rid: Int): IO[(Int, Buffer)] =
      now.flatMap(t => IO(s.runOne(rid, t))).flatTap { (_, b) =>
        IO.sleep(FiniteDuration(b.cost, TimeUnit.NANOSECONDS)).whenA(b.cost > 0)
      }

    /** Real time: a level is one step on this thread, with helpers if `workers > 1`. */
    private val pool = Option.when(s.realBodies)(LevelPool(s.workers))

    /** A level in real time runs on [[pool]] (it blocks this own thread while helpers finish).
      * `BodyTime.Virtual` keeps one fiber per reaction: bodies with a virtual cost overlap in
      * virtual time.
      */
    private def runLevels(g: Tag): IO[Unit] = ready *> IO(s.nextBatch()).flatMap { batch =>
      if batch.isEmpty then IO.unit
      else
        val exec = pool match
          case Some(p) => IO(p.run(batch, rid => s.runOne(rid, Engine.wallNanos())))
          case None    =>
            if s.workers > 1 && batch.size > 1 then IO.parTraverseN(s.workers)(batch)(runOne)
            else batch.traverse(runOne)
        exec.flatMap(bufs => now.flatMap(t => IO(s.commit(bufs, t))) *> IO(watched(g, bufs))) *>
          runLevels(g)
    }

    private def watched(g: Tag, bufs: Vector[(Int, Buffer)]): Unit =
      seen.foreach(f => bufs.foreach((_, b) => if b.fault.isEmpty then b.ports.foreach(f(g, _, _))))

    /** Waits until physical time reaches `t`. True if woken early by an external event. */
    private def waitUntil(t: Long): IO[Boolean] =
      if s.fast then IO.pure(false)
      else
        now.flatMap { n =>
          val d = t - n
          if d <= 0 then IO.pure(false)
          else
            IO.race(IO.sleep(FiniteDuration(d, TimeUnit.NANOSECONDS)), awaitSignal).map(_.isRight)
        }

    /** Completes after a wake since the last `resetSignal`. */
    private def awaitSignal: IO[Unit] = IO.async[Unit] { cb =>
      IO {
        val f = () => cb(Right(()))
        s.onWake(f)
        Some(IO(s.cancelWake(f)))
      }
    }

/** Entry point used by generated `main` objects of the Typelevel runtime. */
private[typelevel] trait LfMainOps:
  def run(main: Reactor, base: RunConfig, args: Array[String]): Unit =
    run(main, base, args, BodyTime.Real)

  /** As `run`; `bodyTime` gives the execution time of the bodies (LF `@wcet`): the driver waits the
    * cost of each body after it, in real time.
    */
  def run(main: Reactor, base: RunConfig, args: Array[String], bodyTime: BodyTime): Unit =
    import cats.effect.unsafe.implicits.global
    LfOptions.main(base, args)(cfg =>
      Runtime.start(main, cfg, bodyTime).use(_.join).unsafeRunSync()
    )

  /** Generated `main` of a main reactor with parameters that the command line can set. */
  def run(
      params: Vector[LfOptions.Param],
      make: LfOptions.Overrides => Reactor,
      base: RunConfig,
      args: Array[String]
  ): Unit =
    run(params, make, base, args, _ => BodyTime.Real)

  /** As `run`; `bodyTime` of the program gives the execution time of its bodies (LF `@wcet`). */
  def run(
      params: Vector[LfOptions.Param],
      make: LfOptions.Overrides => Reactor,
      base: RunConfig,
      args: Array[String],
      bodyTime: Reactor => BodyTime
  ): Unit =
    LfOptions.withParams(params, args) { (o, rest) =>
      val main = make(o)
      run(main, base, rest, bodyTime(main))
    }

  /** Generated `main` of a `federated reactor`: all in this process (in memory), or with `--rti` /
    * `--federate <i|name>` one node over TCP at the addresses of `at` (see [[TcpTransport]]).
    */
  def runFederation(main: Federation, base: RunConfig, args: Array[String]): Unit =
    runFederation(main, base, args, BodyTime.Real)

  /** As `runFederation`; `bodyTime` gives the execution time of the bodies (LF `@wcet`). */
  def runFederation(
      main: Federation,
      base: RunConfig,
      args: Array[String],
      bodyTime: BodyTime
  ): Unit =
    import cats.effect.unsafe.implicits.global
    import LfOptions.FederationRole
    LfOptions.mainFederation(base, args) { (role, cfg) =>
      role match
        case FederationRole.All =>
          Some(Runtime.runFederation(main, cfg, bodyTime = bodyTime).unsafeRunSync())
        case FederationRole.Rti =>
          val asm = Assembly.of(main)
          TcpTransport
            .resource(Transport.addresses(asm), Set(Transport.Rti))
            .use(t => Runtime.rti(asm, t, LfMain.startDelay).use(_.map(RtiEnd.check)))
            .unsafeRunSync()
          None
        case FederationRole.Federate(w) =>
          val asm = Assembly.of(main)
          val i = LfOptions.federateIndex(asm, w).fold(m => throw ReactorError(m), identity)
          val run = TcpTransport
            .resource(Transport.addresses(asm), Set(i))
            .use(t => Runtime.runFederate(asm, i, cfg, t, bodyTime))
          Some(Engine.checkUnhandled(run.unsafeRunSync()))
    }

  /** Generated `main` of a federated reactor with parameters that the command line can set. */
  def runFederation(
      params: Vector[LfOptions.Param],
      make: LfOptions.Overrides => Federation,
      base: RunConfig,
      args: Array[String]
  ): Unit =
    runFederation(params, make, base, args, _ => BodyTime.Real)

  /** As `runFederation`; `bodyTime` of the program gives the execution time of its bodies. */
  def runFederation(
      params: Vector[LfOptions.Param],
      make: LfOptions.Overrides => Federation,
      base: RunConfig,
      args: Array[String],
      bodyTime: Federation => BodyTime
  ): Unit =
    LfOptions.withParams(params, args) { (o, rest) =>
      val main = make(o)
      runFederation(main, base, rest, bodyTime(main))
    }

  /** Start time = last federate's clock + this, as LF (about 1 s): room for clock skew. */
  val startDelay: Duration = 1.sec
