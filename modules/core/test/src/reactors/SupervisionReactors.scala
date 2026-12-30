package reactors

import language.experimental.captureChecking
import language.experimental.safe

/** Reactors of [[SupervisionPrograms]] (capture-checked, safe mode). */
object SupervisionReactors:

  /** Counts the ticks of a 10 ms timer and outputs the count; throws at the logical times in
    * `failAt` (relative to the start), at microstep 0. A throw keeps the old state.
    */
  final class Worker(failAt: Set[Duration]) extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out) { (s, v) =>
        // Microstep 0 only: a restart at (t, 1) replays the tick at t.
        if failAt(v.elapsed) && v.tag.microstep == 0 then throw IllegalStateException("boom")
        (s.withN(s.n + 1), out := s.n + 1)
      }
    )

  /** Outputs the faults of `sup` on `log`. */
  private def logFaults[S](sup: Supervisor, log: Output[Vector[Fault]]): Reaction[S] =
    Reaction[S].on(sup.faults).effects(log)((s, v) => (s, log := v.get(sup.faults)))

  /** Three workers under one supervisor; `log` outputs the faults. */
  final class Team(strategy: Strategy, failA: Set[Duration], failB: Set[Duration])
      extends Stateless:
    val a: Child.One[Worker] = Child(new Worker(failA))
    val b: Child.One[Worker] = Child(new Worker(failB))
    val c: Child.One[Worker] = Child(new Worker(Set.empty))
    val sup: Supervisor = Supervisor(strategy, a, b, c)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def children = Vector(a, b, c)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(logFaults(sup, log))

  /** A team under an outer supervisor. */
  final class Nested(inner: Strategy, outer: Strategy, failA: Set[Duration]) extends Stateless:
    val team: Child.One[Team] = Child(Team(inner, failA, Set.empty))
    val sup: Supervisor = Supervisor(outer, team)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def children = Vector(team)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(logFaults(sup, log))

  /** Kicks a watchdog on each tick until `hangAt`, then stops kicking and outputting. With
    * `recordLag` (real time only), `lag` is the physical lag (ns) of each kick behind its tag, read
    * with `physicalNow` by a second reaction: a real-time start takes effect when the body returns,
    * so `physicalTime` (read before the body) would understate the lag.
    */
  final class Primary(hangAt: Duration, timeout: Duration, recordLag: Boolean) extends Stateless:
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val wd: Watchdog = Watchdog(timeout)
    val out: Output[Int] = Output[Int]
    val lag: Output[Long] = Output[Long]
    override def timers = Vector(t)
    override def watchdogs = Vector(wd)
    override def outputs = Vector(out, lag)
    override def reactions =
      Vector(
        Reaction[S].on(t).effects(out, wd) { (s, v) =>
          (s, Effects.when(v.elapsed < hangAt)(wd.started() ++ (out := 1)))
        }
      ) ++ Vector(
        Reaction[S].on(t).effects(lag) { (s, v) =>
          (s, Effects.when(v.elapsed < hangAt)(lag := v.physicalNow - v.tag.time))
        }
      ).filter(_ => recordLag)

  final class Backup extends Stateless:
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(Reaction[S].on(t).effects(out)((s, _) => (s, out := 2)))

  /** Forwards the primary in mode `normal`; a watchdog expiry switches to the backup. */
  final class Controller(hangAt: Duration, timeout: Duration = 25.ms, recordLag: Boolean = false)
      extends Stateless:
    val primary: Primary = Primary(hangAt, timeout, recordLag)
    val backup: Backup = Backup()
    val p: Child.One[Primary] = Child.named("p", primary)
    val b: Child.One[Backup] = Child.named("b", backup)
    val normal: Mode[Rec] = Mode[Rec](initial = true)
    val degraded: Mode[Rec] = Mode[Rec]()
    val sup: Supervisor = Supervisor(
      Strategy.oneForOne
        .watching(primary.wd)
        .on(FaultKind.WatchdogExpired, Directive.switch(degraded.reset)),
      p
    )
    val out: Output[Int] = Output[Int]
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def children = Vector[Child[?]](p, b)
    override def modes = Vector(normal, degraded)
    override def supervisors = Vector(sup)
    override def outputs = Vector(out, log)
    override def reactions = Vector(
      logFaults(sup, log),
      Reaction[S].on(primary.out).effects(out).inMode(normal) { (s, v) =>
        (s, out := v.get(primary.out))
      },
      Reaction[S].on(backup.out).effects(out).inMode(degraded) { (s, v) =>
        (s, out := v.get(backup.out))
      }
    )

  /** A watchdog whose handler writes state, then throws: the write is lost. */
  final class BadHandler extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val wd: Watchdog = Watchdog(5.ms).handler[S] { (s, _) =>
      val _ = s.withN(99)
      throw IllegalStateException("handler")
    }
    val out: Output[Int] = Output[Int]
    override def watchdogs = Vector(wd)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(wd)((s, _) => (s, wd.started())),
      Reaction[S].on(wd).effects(out)((s, _) => (s, out := s.n))
    )

  final class HandlerHost extends Stateless:
    val h: Child.One[BadHandler] = Child(BadHandler())
    val sup: Supervisor = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), h)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    val t: Timer = Timer(20.ms)
    override def children = Vector(h)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def timers = Vector(t)
    override def reactions = Vector(
      logFaults(sup, log),
      Reaction[S].on(t)((s, _) => (s, Effects.none))
    )

  /** A sender every 50 ms. Its reaction `send` is slow once, at 50 ms: under a virtual clock it
    * takes the cost [[Slow.cost]] gives it (a pure body cannot sleep).
    */
  final class Slow extends Stateless:
    val t: Timer = Timer(Duration.Zero, 50.ms)
    val out: Output[Int] = Output[Int]
    // Physical time (ns since start) at which `out` is sent: the end of the body.
    val sent: Output[Long] = Output[Long]
    override def timers = Vector(t)
    override def outputs = Vector(out, sent)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out, sent).named("send") { (s, v) =>
        (s, (sent := v.physicalNow - v.startTime) ++ (out := 1))
      }
    )

  object Slow:
    /** The body cost of the [[Slow]] child `main.s`: `block` at 50 ms, else nothing. */
    def cost(block: Duration): (String, Tag) => Duration =
      (f, t) => if f == "main.s.send" && t == Tag(50.ms.toNanos, 0) then block else Duration.Zero

  final class Receiver extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S]
        .on(in)
        .effects(out)
        .deadlineFault(10.ms)((s, _) => (s.withN(s.n + 1), out := s.n + 1))
    )

  /** A [[Slow]] sender and a receiver with a 10 ms `deadlineFault`, supervised (resume). */
  final class DeadlineHost extends Stateless:
    val slow: Slow = Slow()
    val receiver: Receiver = Receiver()
    val s: Child.One[Slow] = Child.named("s", slow)
    val r: Child.One[Receiver] = Child.named("r", receiver)
    val sup: Supervisor = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), r)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def children = Vector[Child[?]](s, r)
    override def connections = Vector(slow.out ~> receiver.in)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(logFaults(sup, log))

  final class TardySink extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out)((s, _) => (s.withN(s.n + 1), out := s.n + 1))
    )

  /** An enclave with its own 50 ms timer; its supervised child consumes the input. */
  final class TardyReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer(Duration.Zero, 50.ms)
    val sink: TardySink = TardySink()
    val k: Child.One[TardySink] = Child.named("k", sink)
    val sup: Supervisor = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), k)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    // Physical lag (ns) of the start of each tick behind its tag (real-time tests).
    val lag: Output[Long] = Output[Long]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def children = Vector(k)
    override def connections = Vector(in ~> sink.in)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log, lag)
    override def reactions = Vector(
      logFaults(sup, log),
      Reaction[S].on(t).effects(lag) { (s, v) =>
        (s, lag := v.physicalTime - v.tag.time)
      }
    )

  /** A [[Slow]] sender enclave; the receiver enclave may wait at most `maxwait`. */
  final class TardyHost(maxwait: Option[Duration]) extends Stateless:
    val slow: Slow = Slow()
    val receiver: TardyReceiver = TardyReceiver()
    val s: Child.One[Slow] = Child.named("s", slow, enclave = true)
    val r: Child.One[TardyReceiver] = Child.named("r", receiver, enclave = true, maxwait = maxwait)
    override def children = Vector[Child[?]](s, r)
    override def connections = Vector(slow.out ~> receiver.in)
