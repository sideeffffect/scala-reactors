package reactors.zio

import reactors.*
import reactors.Engine.{Buffer, Next, Scheduler}
import _root_.zio.blocks.async.*
import _root_.zio.blocks.scope.{Resource, Unscoped}
import _root_.zio.blocks.streams.Stream

import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicLong, AtomicReference}
import java.util.concurrent.locks.LockSupport

/** A run result is plain data: it may leave a `Scope` (`import reactors.zio.given`). */
given Unscoped[RunResult] = new Unscoped[RunResult] {}
given Unscoped[RtiEnd] = new Unscoped[RtiEnd] {}

/** A program that is running. */
trait Running:

  /** Schedules a physical action from outside the program. Thread-safe; does not block. */
  def schedule[T](a: Action[T], v: T, extra: Duration = Duration.Zero): Unit

  /** Feeds a stream of values into a physical action. Blocks until the stream ends. */
  def feed[E, T](a: Action[T], values: Stream[E, T]): Either[E, Unit] =
    values.foreach(schedule(a, _))

  /** Asks the program to stop at the next microstep. */
  def stop(): Unit

  /** The end of the program, which already runs: completes when every enclave has finished. Fails
    * as the program failed, or with [[RunCancelled]] if the resource was released before the end.
    */
  def join: Async[RunResult]

/** The reactor runtime on zio-blocks: one blocking loop per enclave, on its own thread, drives the
  * shared [[Engine]]. Methods that run something to its end are direct style: they block and return
  * plain results. Only the end (or the start) of something that already runs in the background is
  * an `Async`; the `Resource` owns it and is the only way to cancel it. Physical time is the system
  * clock.
  *
  * Body time: with `BodyTime.Real` (default) the run time of a body counts. With
  * `BodyTime.Virtual(cost)` the execution time of a body is a cost of the platform, given with the
  * run, not code in the body: the driver waits `cost(fqn, tag)` of physical time after the body,
  * and the body sees `physicalNow` = its start + the cost. This replaces LF `lf_sleep` in bodies.
  */
@caps.assumeSafe
object Runtime:

  /** Assembles and runs `main` until it stops. */
  def run(main: Reactor, cfg: RunConfig = RunConfig()): RunResult =
    run(main, cfg, BodyTime.Real)

  /** As `run`, with the execution time of the bodies given by `bodyTime`. */
  def run(main: Reactor, cfg: RunConfig, bodyTime: BodyTime): RunResult =
    run(Assembly.of(main), cfg, bodyTime)

  def run(asm: Assembly, cfg: RunConfig): RunResult = run(asm, cfg, BodyTime.Real)

  def run(asm: Assembly, cfg: RunConfig, bodyTime: BodyTime): RunResult =
    finish(launch(asm, cfg, bodyTime))

  /** Waits for `r`; cancels it if the waiting thread is interrupted. */
  private def finish(r: Launched): RunResult =
    try r.join.block
    finally r.close()

  /** Starts a program in the background. The resource cancels it on release and waits until its
    * threads have ended: a reaction that runs then finishes first.
    */
  def start(main: Reactor, cfg: RunConfig): Resource[Running] = start(main, cfg, BodyTime.Real)

  def start(main: Reactor, cfg: RunConfig, bodyTime: BodyTime): Resource[Running] =
    Resource.acquireRelease(launch(Assembly.of(main), cfg, bodyTime))(_.close())

  /** As `start`; `watch` sees each port write when its level commits (console output of an
    * interactive program, outside the pure bodies). Not for programs with mutations: their port ids
    * change.
    */
  def start(main: Reactor, cfg: RunConfig, bodyTime: BodyTime, watch: Watch): Resource[Running] =
    Resource.acquireRelease {
      val asm = Assembly.of(main)
      if asm.hasMutations then throw ReactorError("a watch cannot follow a program with mutations")
      Launched(Engine.program(asm, cfg, now(), platform(bodyTime)), Some(watch))
    }(_.close())

  /** Sees a port write of a running program: the tag relative to the start time, the port's fully
    * qualified name and the value. Runs on a driver thread: keep it short, do not block.
    */
  type Watch = (Tag, String, Any) => Unit

  def start(asm: Assembly, cfg: RunConfig): Resource[Running] = start(asm, cfg, BodyTime.Real)

  def start(asm: Assembly, cfg: RunConfig, bodyTime: BodyTime): Resource[Running] =
    Resource.acquireRelease(launch(asm, cfg, bodyTime))(_.close())

  /** Physical time: ns since the epoch. */
  private def now(): Long =
    val i = java.time.Instant.now()
    i.getEpochSecond * 1_000_000_000L + i.getNano

  /** `submit` runs at once on the caller (it only enqueues and wakes); blocking work gets its own
    * thread.
    */
  private def platform(body: BodyTime): Platform = new Platform:
    override def bodyTime: BodyTime = body
    def submit(f: Long => Unit): Unit = f(now())
    def submitBlocking(f: Long => Unit): Unit =
      val _ = daemon("reactor-blocking", () => f(now()))

  private def launch(asm: Assembly, cfg: RunConfig, bodyTime: BodyTime): Launched =
    Launched(Engine.program(asm, cfg, now(), platform(bodyTime)), None)

  /** A started program: one thread per enclave. */
  private final class Launched(prog: Engine.Program, watch: Option[Watch]) extends Running:
    private val seen = watch.map(w =>
      (t: Tag, p: Int, v: Any) => w(t.relativeTo(prog.startTime), prog.asm.portFqn(p), v)
    )
    private val drivers = prog.schedulers.map(Driver(_, seen))
    private val failure = AtomicReference[Option[Throwable]](None)
    private val results = drivers.map(_ => AtomicReference[Option[RunResult]](None))
    private val running = AtomicInteger(drivers.size)
    private val end = new Completer[RunResult]
    private val threads =
      drivers.zip(results).map((d, r) => daemon("reactor-enclave", () => drive(d, r)))

    private def cancelAll(e: Throwable): Unit =
      val _ = failure.compareAndSet(None, Some(e))
      drivers.foreach(_.cancel())

    // Every `Throwable`, also a fatal one: `join` must not wait for a thread that is gone. The
    // last driver releases the program, however it ends: its sources must stop.
    private def drive(d: Driver, result: AtomicReference[Option[RunResult]]): Unit =
      try result.set(Some(d.loop()))
      catch case e: Throwable => cancelAll(e)
      finally if running.decrementAndGet() == 0 then finished()

    private def finished(): Unit =
      try
        prog.release()
        failure.get match
          case Some(e) => end.fail(e)
          case None    => end.succeed(prog.merge(results.flatMap(_.get)))
      catch case e: Throwable => end.fail(e)

    def schedule[T](a: Action[T], v: T, extra: Duration): Unit =
      prog.schedule(a, v, extra, now())
    def stop(): Unit = prog.stop()
    def join: Async[RunResult] = end.peek

    /** The program has ended with a result. */
    def succeeded: Boolean = running.get == 0 && failure.get.isEmpty

    /** Cancels the program unless it has ended, then waits for its threads (not for the caller's
      * own). A run that has ended keeps its result.
      */
    def close(): Unit =
      if running.get > 0 then cancelAll(RunCancelled())
      threads.filter(_ ne Thread.currentThread()).foreach(_.join())

  /** A platform thread, as on the Typelevel side: a body may block or compute long, and on JDK 21 a
    * virtual thread would then hold a carrier thread (`synchronized` in the engine pins it).
    */
  private def daemon(name: String, body: Runnable): Thread =
    val t = Thread(body, s"$name-${threadIds.incrementAndGet()}")
    t.setDaemon(true)
    t.start()
    t

  // Counter for unique thread names only.
  private val threadIds = AtomicLong()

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
  ): RunResult =
    val rs = federationResults(main, cfg, transport, startDelay, bodyTime)
    Engine.checkUnhandled(Engine.merge(rs.map(_.startTime).min, rs))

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
  ): Vector[RunResult] =
    val asm = Assembly.of(main)
    val (rti, end) = startRti(asm, transport, startDelay)
    try
      val rs = inParallel(
        asm.federates.indices.toVector
          .map(i => () => runFederate(asm, i, cfg, transport, bodyTime))
      )
      val _ = end.block
      FederationFailed.collect(rs).fold(throw _, identity)
    finally rti.close()

  /** Runs each task on its own thread (they mostly wait) and blocks until all have ended. If the
    * caller is interrupted, it interrupts them and waits for their cleanup.
    */
  private[reactors] def inParallel[A](tasks: Vector[() => A]): Vector[Either[Throwable, A]] =
    val runs = tasks.map { task =>
      val out = new Completer[Either[Throwable, A]]
      val t = Thread.ofVirtual().start { () =>
        out.succeed(
          try Right(task())
          catch case e: Throwable => Left(e)
        )
      }
      (t, out)
    }
    try runs.map(_._2.peek.block)
    finally
      runs.foreach(_._1.interrupt())
      runs.foreach(_._1.join())

  /** Runs federate `index` of `asm` in this process. It joins `transport`, builds its program, says
    * hello to the RTI, waits for the start time, then runs until the federation stops.
    */
  def runFederate(
      asm: Assembly,
      index: Int,
      cfg: RunConfig,
      transport: Transport,
      bodyTime: BodyTime = BodyTime.Real
  ): RunResult =
    val f = StartedFederate(asm, index, cfg, transport, bodyTime)
    try f.running.block.join.block
    finally f.close()

  /** As [[runFederate]], in the background: the program can be driven from outside. The `Async`
    * completes when the RTI has sent the start time; it fails if the RTI fails before. The RTI
    * needs every federate for that: in one process, start them all before you wait. The resource
    * cancels the federate on release; if it has not ended by then, the RTI counts it as failed.
    */
  def startFederate(
      asm: Assembly,
      index: Int,
      cfg: RunConfig,
      transport: Transport,
      bodyTime: BodyTime = BodyTime.Real
  ): Resource[Async[Running]] =
    Resource
      .acquireRelease(StartedFederate(asm, index, cfg, transport, bodyTime))(_.close())
      .map(_.running)

  /** A federate that has said hello; its own thread waits for the start time, then launches it. */
  private final class StartedFederate(
      asm: Assembly,
      index: Int,
      cfg: RunConfig,
      transport: Transport,
      bodyTime: BodyTime
  ):
    private val link = FederateLink(asm, index, transport)
    private val startTime = new Completer[Long]
    private val started = new Completer[Running]
    private val launched = AtomicReference[Option[Launched]](None)
    link.onStart(_.fold(startTime.fail, startTime.succeed))
    private val prog =
      try
        val p = Engine.federate(asm, cfg, platform(bodyTime), link)
        link.hello(now())
        p
      catch
        // Also fatal errors: the other federates must not wait for this one.
        case e: Throwable =>
          link.fail()
          throw e
    private val starter = Thread.ofVirtual().start { () =>
      try
        prog.start(startTime.peek.block)
        val l = Launched(prog, None)
        launched.set(Some(l))
        started.succeed(l)
      catch case e: Throwable => started.fail(e)
    }

    def running: Async[Running] = started.peek

    /** Cancels the federate unless it has ended, waits for its threads, then leaves the federation:
      * as failed if it has no result.
      */
    def close(): Unit =
      startTime.fail(RunCancelled())
      try
        starter.join()
        launched.get.fold(prog.release())(_.close())
      finally if launched.get.exists(_.succeeded) then link.close() else link.fail()

  /** Runs the RTI of `asm` on `transport` while the resource is in use. The `Async` completes at
    * its end: every federate has finished, or the resource was released before.
    */
  def rti(asm: Assembly, transport: Transport, startDelay: Duration): Resource[Async[RtiEnd]] =
    Resource.acquireRelease(startRti(asm, transport, startDelay))(_._1.close()).map(_._2)

  private def startRti(
      asm: Assembly,
      transport: Transport,
      startDelay: Duration
  ): (Rti, Async[RtiEnd]) =
    val end = new Completer[RtiEnd]
    (Rti(asm, transport, startDelay, end.succeed(_)), end.peek)

  /** The loop of one enclave, as described in [[Engine]]. One thread runs it; only [[cancel]] and
    * wakes come from others. Its `var`s are loop variables; nothing escapes.
    */
  private final class Driver(s: Scheduler, seen: Option[(Tag, Int, Any) => Unit]):

    private val cancelled = AtomicBoolean(false)
    private val thread = AtomicReference[Option[Thread]](None)

    /** Ends the loop at its next wait or turn. No interrupt: a running body finishes. */
    def cancel(): Unit =
      cancelled.set(true)
      thread.get.foreach(LockSupport.unpark)

    private def checkCancelled(): Unit =
      if cancelled.get then throw RunCancelled()

    def loop(): RunResult =
      thread.set(Some(Thread.currentThread()))
      var result: Option[RunResult] = None
      while result.isEmpty do
        checkCancelled()
        s.resetSignal()
        val t0 = now()
        s.next(t0) match
          case Next.Await     => awaitSignal()
          case Next.Finish(t) =>
            processTag(t, last = true)
            result = Some(s.finishRun(t))
          case Next.Step(t, last) =>
            if !s.canProcess(t, t0) then awaitSignal()
            else if !waitUntil(t.time) && s.begin(t, now()) then
              processTag(t, last)
              if last then result = Some(s.finishRun(t))
      result.get

    private def processTag(g: Tag, last: Boolean): Unit =
      s.beginTag(g, now(), last)
      ready()
      var batch = s.nextBatch()
      while batch.nonEmpty do
        val bufs = runBatch(batch)
        s.commit(bufs, now())
        seen.foreach(f =>
          bufs.foreach((_, b) => if b.fault.isEmpty then b.ports.foreach(f(g, _, _)))
        )
        ready()
        batch = s.nextBatch()
      s.endOfTag(g, now())

    /** Waits until the links read by the next level are known (federates only). */
    private def ready(): Unit =
      s.resetSignal()
      while !s.ready(now()) do
        awaitSignal()
        s.resetSignal()

    /** `workers > 1`: the level's helper threads ([[LevelPool]]). */
    private val pool = Option.when(s.workers > 1)(LevelPool(s.workers))

    /** On this thread, with helpers of [[pool]] when the level has enough work. With
      * `BodyTime.Virtual` each body takes its cost of physical time after it returns. One worker:
      * one body after the other, each after the cost of the one before. More: the level runs in
      * parallel and takes its longest cost.
      */
    private def runBatch(batch: Vector[Int]): Vector[(Int, Buffer)] =
      pool match
        case Some(p) =>
          val bs = p.run(batch, rid => s.runOne(rid, now()))
          if !s.realBodies then sleep(bs.map(_._2.cost).maxOption.getOrElse(0L))
          bs
        case None if s.realBodies => batch.map(rid => s.runOne(rid, now()))
        case None                 =>
          batch.map { rid =>
            val b = s.runOne(rid, now())
            sleep(b._2.cost)
            b
          }

    /** Parks until `done` or until `left` (ns) is used up; fails when cancelled. */
    private def park(done: => Boolean, left: () => Long): Unit =
      var l = left()
      while !done && l > 0 do
        checkCancelled()
        LockSupport.parkNanos(this, l)
        // A body may have interrupted this thread: `parkNanos` would then return at once.
        val _ = Thread.interrupted()
        l = left()

    /** Takes `ns` of physical time. */
    private def sleep(ns: Long): Unit =
      val end = System.nanoTime() + ns
      park(false, () => end - System.nanoTime())

    /** Waits until physical time reaches `t`. True if woken early by an external event. */
    private def waitUntil(t: Long): Boolean =
      !s.fast && t > now() && awaitWake(() => t - now())

    /** Returns after a wake since the last `resetSignal`. */
    private def awaitSignal(): Unit =
      val _ = awaitWake(() => Long.MaxValue)

    /** Waits for a wake, at most `left` ns. True if there was one. */
    private def awaitWake(left: () => Long): Boolean =
      // One flag per wait: a late wake of an earlier wait must not end this one.
      val woken = AtomicBoolean(false)
      val me = Thread.currentThread()
      val wake = () =>
        woken.set(true)
        LockSupport.unpark(me)
      s.onWake(wake)
      park(woken.get, left)
      s.cancelWake(wake)
      woken.get

/** Entry point used by generated `main` objects of the zio runtime. */
@caps.assumeSafe
object LfMain:
  def run(main: Reactor, base: RunConfig, args: Array[String]): Unit =
    run(main, base, args, BodyTime.Real)

  /** As `run`; `bodyTime` gives the execution time of the bodies (LF `@wcet`). */
  def run(main: Reactor, base: RunConfig, args: Array[String], bodyTime: BodyTime): Unit =
    LfOptions.main(base, args)(cfg => Runtime.run(main, cfg, bodyTime))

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
        case FederationRole.All => Some(Runtime.runFederation(main, cfg, bodyTime = bodyTime))
        case FederationRole.Rti =>
          val asm = Assembly.of(main)
          TcpTransport.resource(Transport.addresses(asm), Set(Transport.Rti)).use { t =>
            Runtime.rti(asm, t, startDelay).use(end => RtiEnd.check(end.block))
          }
          None
        case FederationRole.Federate(w) =>
          val asm = Assembly.of(main)
          val i = LfOptions.federateIndex(asm, w).fold(m => throw ReactorError(m), identity)
          Some(
            TcpTransport
              .resource(Transport.addresses(asm), Set(i))
              .use(t => Engine.checkUnhandled(Runtime.runFederate(asm, i, cfg, t, bodyTime)))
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
