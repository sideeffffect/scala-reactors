package reactors.zio

import reactors.*
import reactors.Engine.{Buffer, Next, Scheduler}
import _root_.zio.blocks.async.*
import _root_.zio.blocks.scope.{Resource, Unscoped}
import _root_.zio.blocks.streams.Stream

import java.util.concurrent.{Executors, ScheduledExecutorService, TimeUnit}
import scala.util.control.NonFatal

/** A run result is plain data: it may leave a `Scope` (`import reactors.zio.given`). */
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
  *
  * Body time: with `BodyTime.Real` (default) the run time of a body counts. With
  * `BodyTime.Virtual(cost)` the execution time of a body is a cost of the platform, given with the
  * run, not code in the body: the driver waits `cost(fqn, tag)` of physical time after the body,
  * and the body sees `physicalNow` = its start + the cost. This replaces LF `lf_sleep` in bodies.
  */
@caps.assumeSafe
object Runtime:

  /** Assembles and runs `main` until it stops. */
  def run(main: Reactor, cfg: RunConfig = RunConfig()): Async[RunResult] =
    run(main, cfg, BodyTime.Real)

  /** As `run`, with the execution time of the bodies given by `bodyTime`. */
  def run(main: Reactor, cfg: RunConfig, bodyTime: BodyTime): Async[RunResult] =
    Async.attempt(Assembly.of(main)).flatMap(run(_, cfg, bodyTime))

  def run(asm: Assembly, cfg: RunConfig): Async[RunResult] = run(asm, cfg, BodyTime.Real)

  // No `ensuring(cancel)`: `Async` is eager, so the finalizer would cancel the run at once, before
  // it ends. A finished run needs no cancel.
  def run(asm: Assembly, cfg: RunConfig, bodyTime: BodyTime): Async[RunResult] =
    launch(asm, cfg, bodyTime).join

  /** Starts a program in the background. The resource cancels it on release. */
  def start(main: Reactor, cfg: RunConfig): Resource[Running] = start(main, cfg, BodyTime.Real)

  def start(main: Reactor, cfg: RunConfig, bodyTime: BodyTime): Resource[Running] =
    Resource.acquireRelease(launch(Assembly.of(main), cfg, bodyTime))(_.cancel())

  /** As `start`; `watch` sees each port write when its level commits (console output of an
    * interactive program, outside the pure bodies). Not for programs with mutations: their port ids
    * change.
    */
  def start(main: Reactor, cfg: RunConfig, bodyTime: BodyTime, watch: Watch): Resource[Running] =
    Resource.acquireRelease {
      val asm = Assembly.of(main)
      if asm.hasMutations then throw ReactorError("a watch cannot follow a program with mutations")
      launch(Engine.program(asm, cfg, now(), platform(bodyTime)), Some(watch))
    }(_.cancel())

  /** Sees a port write of a running program: the tag relative to the start time, the port's fully
    * qualified name and the value. Runs on a driver thread: keep it short, do not block.
    */
  type Watch = (Tag, String, Any) => Unit

  def start(asm: Assembly, cfg: RunConfig): Resource[Running] = start(asm, cfg, BodyTime.Real)

  def start(asm: Assembly, cfg: RunConfig, bodyTime: BodyTime): Resource[Running] =
    Resource.acquireRelease(launch(asm, cfg, bodyTime))(_.cancel())

  /** Physical time: ns since the epoch. */
  private def now(): Long =
    val i = java.time.Instant.now()
    i.getEpochSecond * 1_000_000_000L + i.getNano

  /** Timer for physical waits; tasks only complete a `Completer`. */
  private lazy val timer: ScheduledExecutorService =
    Executors.newSingleThreadScheduledExecutor { r =>
      val t = Thread(r, "reactors-zio-timer")
      t.setDaemon(true)
      t
    }

  /** `submit` runs at once on the caller (it only enqueues and wakes); blocking work gets its own
    * worker through `Async.start`.
    */
  private def platform(body: BodyTime): Platform = new Platform:
    override def bodyTime: BodyTime = body
    def submit(f: Long => Unit): Unit = f(now())
    def submitBlocking(f: Long => Unit): Unit =
      val _ = Async.start(f(now()))

  private def launch(asm: Assembly, cfg: RunConfig, bodyTime: BodyTime): Running =
    launch(Engine.program(asm, cfg, now(), platform(bodyTime)))

  private def launch(prog: Engine.Program, watch: Option[Watch] = None): Running =
    // Start behind a pending value, so the loops run on the async pool, not on this thread.
    val seen = watch.map(w =>
      (t: Tag, p: Int, v: Any) => w(t.relativeTo(prog.startTime), prog.asm.portFqn(p), v)
    )
    val runs = prog.schedulers.map(s => Async.start(()).flatMap(_ => Driver(s, seen).loop).start)
    val all = Async
      .collectAll(runs)
      .map { rs =>
        prog.release()
        prog.merge(rs.toVector)
      }
      .start
    new Running:
      def schedule[T](a: Action[T], v: T, extra: Duration): Unit =
        prog.schedule(a, v, extra, now())
      def stop(): Unit = prog.stop()
      def join: Async[RunResult] = all
      def cancel(): Unit =
        all.cancel()
        runs.foreach(_.cancel())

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
  ): Async[RunResult] =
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
  ): Async[Vector[RunResult]] =
    Async.attempt(Assembly.of(main)).flatMap { asm =>
      val (rti, done) = startRti(asm, transport, startDelay)
      // Started: an `Async` that is not started resumes only while awaited, and `collectAll`
      // would wait on one federate that needs the others.
      val feds =
        asm.federates.indices.toVector.map(i => runFederate(asm, i, cfg, transport, bodyTime).start)
      Async.async {
        val rs = feds.map(f =>
          try Right(f.await)
          catch case NonFatal(e) => Left(e)
        )
        done.await
        rti.close()
        FederationFailed.collect(rs).fold(throw _, identity)
      }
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
  ): Async[RunResult] =
    val link = FederateLink(asm, index, transport)
    val started = new Completer[Long]
    link.onStart(_.fold(started.fail, started.succeed))
    Async.async {
      try
        val prog = Engine.federate(asm, cfg, platform(bodyTime), link)
        link.hello(now())
        prog.start(started.peek.await)
        val r = launch(prog).join.await
        link.close()
        r
      catch
        case NonFatal(e) =>
          link.fail()
          throw e
    }

  /** Runs the RTI of `asm` on `transport` while the resource is in use. The `Async` completes when
    * all federates have finished.
    */
  def rti(asm: Assembly, transport: Transport, startDelay: Duration): Resource[Async[Unit]] =
    Resource.acquireRelease(startRti(asm, transport, startDelay))(_._1.close()).map(_._2)

  /** Starts the RTI of `asm` on `transport`; the `Async` completes when all federates have
    * finished.
    */
  private[reactors] def startRti(
      asm: Assembly,
      transport: Transport,
      startDelay: Duration
  ): (Rti, Async[Unit]) =
    val finished = new Completer[Unit]
    val rti = Rti(asm, transport, startDelay, () => finished.succeed(()))
    (rti, finished.peek)

  /** The loop of one enclave, as described in [[Engine]]. Its `var`s are loop variables of one
    * fiber-free driver thread (zio-blocks `Async` has no `IO` loop combinators); nothing escapes.
    */
  private final class Driver(s: Scheduler, seen: Option[(Tag, Int, Any) => Unit] = None):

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
              if !early && s.begin(t, now()) then
                processTag(t, last).await
                if last then result = Some(s.finishRun(t))
      result.get
    }

    private def processTag(g: Tag, last: Boolean): Async[Unit] = Async.async {
      s.beginTag(g, now(), last)
      ready().await
      var batch = s.nextBatch()
      while batch.nonEmpty do
        val bufs = runBatch(batch).await
        s.commit(bufs, now())
        seen.foreach(f =>
          bufs.foreach((_, b) => if b.fault.isEmpty then b.ports.foreach(f(g, _, _)))
        )
        ready().await
        batch = s.nextBatch()
      s.endOfTag(g, now())
    }

    /** Waits until the links read by the next level are known (federates only). */
    private def ready(): Async[Unit] = Async.async {
      s.resetSignal()
      while !s.ready(now()) do
        awaitSignal().await
        s.resetSignal()
    }

    /** `workers > 1`: the level's helper threads ([[LevelPool]]). */
    private val pool = Option.when(s.workers > 1)(LevelPool(s.workers))

    /** On this thread, with helpers of [[pool]] when the level has enough work. Not `Async.start`
      * per group: it starts a new thread each time (3 per level of 10 with 4 workers).
      */
    private def runBatch(batch: Vector[Int]): Async[Vector[(Int, Buffer)]] =
      if s.realBodies then
        Async.attempt(pool match
          case Some(p) => p.run(batch, rid => s.runOne(rid, now()))
          case None    => batch.map(rid => s.runOne(rid, now())))
      else withCosts(batch)

    /** `BodyTime.Virtual`: each body takes its cost of physical time after it returns. One worker:
      * one body after the other, each after the cost of the one before. More: the level runs in
      * parallel and takes its longest cost.
      */
    private def withCosts(batch: Vector[Int]): Async[Vector[(Int, Buffer)]] = pool match
      case Some(p) =>
        Async
          .attempt(p.run(batch, rid => s.runOne(rid, now())))
          .flatMap(bs => sleep(bs.map(_._2.cost).maxOption.getOrElse(0L)).map(_ => bs))
      case None =>
        Async.async {
          batch.map { rid =>
            val b = s.runOne(rid, now())
            sleep(b._2.cost).await
            b
          }
        }

    /** Completes after `ns` of physical time. */
    private def sleep(ns: Long): Async[Unit] =
      if ns <= 0 then Async.succeed(())
      else
        val c = new Completer[Unit]
        val _ = timer.schedule((() => c.succeed(())): Runnable, ns, TimeUnit.NANOSECONDS)
        c.peek

    /** Waits until physical time reaches `t`. True if woken early by an external event. */
    private def waitUntil(t: Long): Async[Boolean] =
      val d = t - now()
      if s.fast || d <= 0 then Async.succeed(false)
      else
        val c = new Completer[Boolean]
        val wake = () => c.succeed(true)
        s.onWake(wake)
        val f = timer.schedule((() => c.succeed(false)): Runnable, d, TimeUnit.NANOSECONDS)
        c.peek.map { early =>
          s.cancelWake(wake)
          val _ = f.cancel(false)
          early
        }

    /** Completes after a wake since the last `resetSignal`. */
    private def awaitSignal(): Async[Unit] =
      val c = new Completer[Unit]
      s.onWake(() => c.succeed(()))
      c.peek

/** Entry point used by generated `main` objects of the zio runtime. */
@caps.assumeSafe
object LfMain:
  def run(main: Reactor, base: RunConfig, args: Array[String]): Unit =
    run(main, base, args, BodyTime.Real)

  /** As `run`; `bodyTime` gives the execution time of the bodies (LF `@wcet`). */
  def run(main: Reactor, base: RunConfig, args: Array[String], bodyTime: BodyTime): Unit =
    LfOptions.main(base, args)(cfg => Runtime.run(main, cfg, bodyTime).block)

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
    import LfOptions.FederationRole
    LfOptions.mainFederation(base, args) { (role, cfg) =>
      role match
        case FederationRole.All => Some(Runtime.runFederation(main, cfg, bodyTime = bodyTime).block)
        case FederationRole.Rti =>
          val asm = Assembly.of(main)
          TcpTransport.resource(Transport.addresses(asm), Set(Transport.Rti)).use { t =>
            val (rti, done) = Runtime.startRti(asm, t, startDelay)
            done.block
            rti.close()
          }
          None
        case FederationRole.Federate(w) =>
          val asm = Assembly.of(main)
          val i = LfOptions.federateIndex(asm, w).fold(m => throw ReactorError(m), identity)
          Some(
            TcpTransport
              .resource(Transport.addresses(asm), Set(i))
              .use(t => Engine.checkUnhandled(Runtime.runFederate(asm, i, cfg, t, bodyTime).block))
          )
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
