package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*
import reactors.SupervisionReactors.*

/** Reactors of `features/013-supervision` that `SupervisionPrograms` does not have (capture-checked, safe mode). */
object SupervisionStepReactors:

  /** Outputs the faults of `sup` on `log`. */
  private def logFaults[S](sup: Supervisor, log: Output[Vector[Fault]]): Reaction[S] =
    Reaction[S].on(sup.faults).effects(log) { (s, v) =>
      (s, log := v.get(sup.faults))
    }

  private def idle[S](t: TriggerRef^): Reaction[S] =
    Reaction[S].on(t)((s, _) => (s, Effects.none))

  /** A counting worker without a supervisor. */
  final class Lone(failAt: Set[Duration]) extends Stateless:
    val a: Child.One[SupervisionReactors.Worker] = Child(SupervisionReactors.Worker(failAt))
    override def children = Vector(a)

  /** Primary and backup as in `Controller`, with or without a supervisor that watches the primary's
    * watchdog. The primary hangs at 30 ms; its watchdog expires at 45 ms. On the expiry the
    * supervisor switches to the backup, or with `switch = false` resumes the primary.
    */
  final class WatchdogHost(supervised: Boolean, watched: Boolean, switch: Boolean = true)
      extends Stateless:
    val pR: Primary = Primary(30.ms, 25.ms, recordLag = false)
    val p: Child.One[Primary] = Child(pR)
    val bR: Backup = Backup()
    val b: Child.One[Backup] = Child(bR)
    val normal: Mode[Rec] = Mode[Rec](initial = true)
    val degraded: Mode[Rec] = Mode[Rec]()
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    private val sup: Vector[Supervisor^{}] = Elements.tabulate(if supervised then 1 else 0) { _ =>
      val directive = if switch then Directive.switch(degraded.reset) else Directive.Resume
      val base = Strategy.oneForOne.on(FaultKind.WatchdogExpired, directive)
      Supervisor.named("sup", p.members, if watched then base.watching(pR.wd) else base)
    }
    val out: Output[Int] = Output[Int]
    override def children = Vector(p, b)
    override def modes = Vector(normal, degraded)
    override def supervisors = sup
    override def outputs = Vector(log, out)
    override def reactions = sup.map(logFaults[S](_, log)) ++ Vector(
      Reaction[S].on(pR.out).effects(out).inMode(normal) { (s, v) =>
        (s, out := v.get(pR.out))
      },
      Reaction[S].on(bR.out).effects(out).inMode(degraded) { (s, v) =>
        (s, out := v.get(bR.out))
      }
    )

  /** A receiver with a plain 10 ms deadline: on a miss its handler outputs -1. */
  final class PlainReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S]
        .on(in)
        .effects(out)
        .deadline(10.ms)((s, _) => (s, out := -1))((s, v) => (s, out := v.get(in)))
    )

  /** `DeadlineHost` with a plain deadline; the receiver is supervised (resume). */
  final class PlainDeadlineHost extends Stateless:
    val sR: Slow = Slow()
    val s: Child.One[Slow] = Child(sR)
    val rR: PlainReceiver = PlainReceiver()
    val r: Child.One[PlainReceiver] = Child(rR)
    val sup: Supervisor = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), r)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def children = Vector(s, r)
    override def connections = Vector(sR.out ~> rR.in)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(logFaults[S](sup, log))

  /** `TardyReceiver` without a supervisor. */
  final class BareReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer(Duration.Zero, 50.ms)
    val kR: TardySink = TardySink()
    val k: Child.One[TardySink] = Child(kR)
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def children = Vector(k)
    override def connections = Vector(in ~> kR.in)
    override def reactions = Vector(idle[S](t))

  /** `TardyHost` whose receiver has no supervisor. */
  final class BareTardyHost(maxwait: Duration) extends Stateless:
    val sR: Slow = Slow()
    val s: Child.One[Slow] = Child(sR, enclave = true)
    val rR: BareReceiver = BareReceiver()
    val r: Child.One[BareReceiver] = Child(rR, enclave = true, maxwait = Some(maxwait))
    override def children = Vector(s, r)
    override def connections = Vector(sR.out ~> rR.in)

  /** Sends one message, at 50 ms, from the reaction `send` (its cost: [[Slow.cost]]). `sent` is the
    * physical time (ns since start) at which the message leaves: the end of the body.
    */
  final class OnceSender extends Stateless:
    val t: Timer = Timer(50.ms)
    val out: Output[Int] = Output[Int]
    val sent: Output[Long] = Output[Long]
    override def timers = Vector(t)
    override def outputs = Vector(out, sent)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out, sent) { (s, v) =>
        (s, (sent := v.physicalNow - v.startTime) ++ (out := 1))
      }.named("send")
    )

  /** `TardyReceiver` that records physical times (ns since start): `began` when it begins 50 ms,
    * `ended` in its shutdown reaction, at its last tag.
    */
  final class MarkedReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer(Duration.Zero, 50.ms)
    val kR: TardySink = TardySink()
    val k: Child.One[TardySink] = Child(kR)
    val sup: Supervisor = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), k)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    val began: Output[Long] = Output[Long]
    val ended: Output[Long] = Output[Long]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def children = Vector(k)
    override def connections = Vector(in ~> kR.in)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log, began, ended)
    override def reactions = Vector(
      logFaults[S](sup, log),
      Reaction[S].on(t).effects(began) { (s, v) =>
        (s, Effects.when(v.elapsed == 50.ms)(began := v.physicalTime - v.startTime))
      },
      Reaction[S].on(shutdown).effects(ended) { (s, v) =>
        (s, ended := v.physicalTime - v.startTime)
      }
    )

  /** A sender enclave with one message (50 ms) and a receiver enclave with `maxwait`. The cost of
    * `main.s.send` ([[Slow.cost]], waited on the real clock) fixes when the message leaves: after
    * the receiver began 50 ms (late) or after its last tag (dropped), with a wide margin. Not under
    * the virtual clock: it does not see the maxwait wake (`Engine.watchdogTimer`).
    */
  final class OnceHost(maxwait: Duration) extends Stateless:
    val sR: OnceSender = OnceSender()
    val s: Child.One[OnceSender] = Child(sR, enclave = true)
    val rR: MarkedReceiver = MarkedReceiver()
    val r: Child.One[MarkedReceiver] = Child(rR, enclave = true, maxwait = Some(maxwait))
    override def children = Vector(s, r)
    override def connections = Vector(sR.out ~> rR.in)

  /** Supervises `a` twice and a grandchild. */
  final class Bad extends Stateless:
    val a: Child.One[SupervisionReactors.Worker] = Child(SupervisionReactors.Worker(Set.empty))
    val xR: Team = Team(Strategy.oneForOne, Set.empty, Set.empty)
    val x: Child.One[Team] = Child(xR)
    val s1: Supervisor = Supervisor(a)
    val s2: Supervisor = Supervisor(a, xR.a)
    override def children = Vector(a, x)
    override def supervisors = Vector(s1, s2)
