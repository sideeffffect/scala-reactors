package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

// Reactors of features/009-deadlines (capture-checked, safe mode).

/** A reaction to a timer at `offset` that writes "on time" to `out`. `deadline`: its deadline and
  * kind ("handler": the handler writes "late"; "hint": no handler). `slow`: an earlier reaction to
  * the same timer, `main.slow`, that takes this long first: its virtual cost
  * ([[DeadlineProbe.cost]], exact under a virtual clock).
  */
final class DeadlineProbe(
    offset: Duration,
    deadline: Option[(Duration, String)],
    slow: Boolean
) extends Stateless:
  val out: Output[String] = Output[String]
  val t: Timer = Timer.named("t", offset, None)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions =
    val slowR = Option.when(slow)(Reaction[S].on(t)((s, _) => (s, Effects.none)).named("slow"))
    val r = Reaction[S].on(t).effects(out).named("r")
    val withDeadline = deadline match
      case None                 => r((s, _) => (s, out := "on time"))
      case Some((d, "handler")) =>
        r.deadline(d)((s, _) => (s, out := "late"))((s, _) => (s, out := "on time"))
      case Some((d, "hint")) => r.deadlineHint(d)((s, _) => (s, out := "on time"))
      case Some((_, k))      => throw IllegalArgumentException(s"unknown deadline kind $k")
    slowR.toVector :+ withDeadline

object DeadlineProbe:
  /** The virtual cost of `main.slow`. */
  def cost(slow: Option[Duration]): (String, Tag) -> Duration =
    (f, _) => slow.filter(_ => f == "main.slow").getOrElse(Duration.Zero)

/** Body costs of the probes under a virtual clock ([[BodyTime.Virtual]]): the virtual time the
  * reaction with fully qualified name `fqn` takes at the relative tag `at`.
  */
object DeadlineCosts:
  /** `d` for the reaction `fqn` at the relative tag `at`, else nothing. */
  def at(fqn: String, at: Tag, d: Duration): (String, Tag) -> Duration =
    (f, t) => if f == fqn && t == at then d else Duration.Zero

  /** `d` for the reaction `fqn` at every tag, else nothing. */
  def always(fqn: String, d: Duration): (String, Tag) -> Duration =
    (f, _) => if f == fqn then d else Duration.Zero

/** Reactor `a` has a reaction `slow` to the timer that takes `d` (level 0, its virtual cost
  * [[SameLevelProbe.cost]]), with deadline hint `slowHint`. Reactor `b` has a no-op reaction to the
  * timer (level 0) and then one with a deadline (level 1) that writes "on time" or, in its handler,
  * "late" to `b.out`. Deadline priority runs `b` first unless the hint is shorter than `deadline`.
  */
final class SameLevelProbe(deadline: Duration, slowHint: Option[Duration] = None) extends Stateless:
  final class A extends Stateless:
    val t: Timer = Timer.named("t", Duration.Zero, None)
    override def timers = Vector(t)
    override def reactions =
      val slow = Reaction[S].on(t)((s, _) => (s, Effects.none)).named("slow")
      Vector(slowHint.fold(slow)(slow.deadlineHint))
  final class B extends Stateless:
    val t: Timer = Timer.named("t", Duration.Zero, None)
    val out: Output[String] = Output[String]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t)((s, _) => (s, Effects.none)).named("first"),
      Reaction[S].on(t).effects(out).named("r").deadline(deadline)((s, _) => (s, out := "late")) {
        (s, _) => (s, out := "on time")
      }
    )
  val aR: A = A()
  val a: Child.One[A] = Child(aR)
  val bR: B = B()
  val b: Child.One[B] = Child(bR)
  override def children = Vector(a, b)

object SameLevelProbe:
  /** `a.slow` takes `d`. */
  def cost(d: Duration): (String, Tag) => Duration = DeadlineCosts.always("main.a.slow", d)

/** LF test DeadlineZero.lf: a generator `timer t(0, 100 ms)` sends to a detector whose reaction has
  * `deadline(0)`. The body writes "on time", the handler "late".
  */
final class DeadlineZeroProbe extends Stateless:
  final class Generator extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    val pulse: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(pulse)
    override def reactions = Vector(
      Reaction[S].on(t).effects(pulse)((s, _) => (s, pulse := 0))
    )
  final class Detector extends Stateless:
    val trigger: Input[Int] = Input[Int]
    val out: Output[String] = Output[String]
    override def inputs = Vector(trigger)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(trigger).effects(out).deadline(Duration.Zero)((s, _) => (s, out := "late")) {
        (s, _) => (s, out := "on time")
      }
    )
  val gR: Generator = Generator()
  val g: Child.One[Generator] = Child(gR)
  val dR: Detector = Detector()
  val d: Child.One[Detector] = Child(dR)
  override def children = Vector(g, d)
  override def connections = Vector(gR.pulse ~> dR.trigger)

/** Log state of the deadline probes. */
type LogShape[S] = Rec { val log: Vector[String]; def withLog(v: Vector[String]): S }

/** LF test DeadlineUpdateDecrease.lf: a reaction `r` to `timer t(0, 50 ms)` with `deadline(100
  * ms)`. At its first run it updates its deadline to 50 ms and, after 60 ms of work, checks it
  * against the new deadline (a pure body: the update applies when the body returns, so the body
  * compares with the value it sets); on a miss it invokes the handler inside the body. The handler
  * logs and takes 60 ms (LF: `lf_sleep`); a pure body has no time after its check, so these 60 ms
  * are the cost of a second reaction `rest` at tag 0 ([[DeadlineUpdateProbe.cost]]). At 50 ms the
  * reaction starts 70 ms late: only the updated deadline makes it miss. `shutdown` writes the log
  * to `log`.
  */
final class DeadlineUpdateProbe extends Reactor:
  type S <: Rec {
    val log: Vector[String]; def withLog(v: Vector[String]): S
    val decreased: Boolean; def withDecreased(v: Boolean): S
  }
  def initial: S = Rec.of[S](log = Vector.empty[String], decreased = false)
  val out: Output[String] = Output.named[String]("log", "String")
  val t: Timer = Timer(Duration.Zero, 50.ms)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).named("r").deadline(100.ms)((s, v) =>
      (DeadlineUpdateProbe.handler(s, v), Effects.none)
    ) { (s, v) =>
      if !s.decreased then
        val updated = 50.ms
        val late = v.physicalNow - v.tag.time > updated.toNanos
        val s1 = if late then DeadlineUpdateProbe.handler(s, v) else s
        (s1.withLog(s1.log :+ s"check $late").withDecreased(true), Effects.updateDeadline(updated))
      else (s.withLog(s.log :+ "body"), Effects.none)
    },
    Reaction[S].on(t)((s, _) => (s, Effects.none)).named("rest"),
    Reaction[S].on(shutdown).effects(out)((s, _) =>
      (s, out := s.log.mkString(", "))
    )
  )

object DeadlineUpdateProbe:
  private def handler[S <: LogShape[S]](s: S, v: View): S =
    s.withLog(s.log :+ s"handler at ${v.elapsed.toNanos / 1000000L} ms")

  /** `r` works 60 ms before its check at tag 0; the handler it invokes takes 60 ms more (`rest`).
    */
  val cost: (String, Tag) -> Duration = (f, t) =>
    if t == Tag(0, 0) && (f == "main.r" || f == "main.rest") then 60.ms else Duration.Zero

/** A startup reaction `r` with an optional deadline that takes some time (its virtual cost
  * [[CheckDeadlineProbe.cost]]), then checks LF `lf_check_deadline(self, invoke)`
  * (`v.deadlineMissed`; with `invoke` a miss calls the handler from the body) and logs the result;
  * the handler logs "handler" and schedules `a`, whose reaction logs its payload. With `loop`, LF
  * test DeadlineAnytime.lf: the body checks every `d` until the check is true, so it takes the
  * first multiple of `d` past the deadline (the cost), and the check invokes the handler.
  */
final class CheckDeadlineProbe(deadline: Option[Duration], invoke: Boolean, loop: Boolean)
    extends Reactor:
  type S <: LogShape[S]
  def initial: S = Rec.of[S](log = Vector.empty[String])
  val out: Output[String] = Output.named[String]("log", "String")
  val a: Action[Int] = LogicalAction[Int]()
  override def outputs = Vector(out)
  override def actions = Vector(a)
  override def reactions =
    import CheckDeadlineProbe.handler
    val b = Reaction[S].on(startup).effects(a).named("r")
    val r = deadline.fold(b)(dl => b.deadline(dl)((s, _) => handler(s, a))) { (s, v) =>
      val late = v.deadlineMissed
      if loop then if late then handler(s, a) else (s, Effects.none)
      else
        val (s1, es) = if late && invoke then handler(s, a) else (s, Effects.none)
        (s1.withLog(s1.log :+ s"check $late"), es)
    }
    Vector(
      r,
      Reaction[S].on(a)((s, v) => (s.withLog(s.log :+ v.get(a).toString), Effects.none)),
      Reaction[S].on(shutdown).effects(out)((s, _) =>
        (s, out := s.log.mkString(", "))
      )
    )

object CheckDeadlineProbe:
  private def handler[S <: LogShape[S]](s: S, a: Action[Int]^): (S, Effects^{a}) =
    (s.withLog(s.log :+ "handler"), a.scheduled(42))

  /** `r` takes `d`; with `loop`, until its check passes: the first multiple of `d` past the
    * deadline.
    */
  def cost(deadline: Option[Duration], d: Duration, loop: Boolean): (String, Tag) => Duration =
    val total = (deadline, loop) match
      case (Some(dl), true) => Duration.nanos((dl.toNanos / d.toNanos + 1) * d.toNanos)
      case _                => d
    DeadlineCosts.at("main.r", Tag(0, 0), total)

/** Reaction `a` of `src` sends to reaction `b` of `dst` (with an optional `after` delay). Each may
  * have a deadline hint.
  */
final class InferenceProbe(a: Option[Duration], b: Option[Duration], delay: Option[Duration])
    extends Stateless:
  final class Src extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions =
      val r = Reaction[S].on(startup).effects(out)((s, _) => (s, out := 1))
        .named("a")
      Vector(a.fold(r)(r.deadlineHint))
  final class Dst extends Stateless:
    val in: Input[Int] = Input[Int]
    override def inputs = Vector(in)
    override def reactions =
      val r = Reaction[S].on(in)((s, _) => (s, Effects.none)).named("b")
      Vector(b.fold(r)(r.deadlineHint))
  val srcR: Src = Src()
  val src: Child.One[Src] = Child(srcR)
  val dstR: Dst = Dst()
  val dst: Child.One[Dst] = Child(dstR)
  override def children = Vector(src, dst)
  override def connections =
    val c = srcR.out ~> dstR.in
    Vector(delay.fold(c)(c.after))

/** LF tests DeadlinePriority.lf (`inherited = false`) and DeadlineInherited.lf (`inherited`): `a`
  * (declared first) and `b` react to `timer t(0, 100 ms)`. The reaction of `b` has
  * `deadline(100 sec)` unless `deadline` is false. With `inherited`, `b` first has a reaction
  * without a deadline (it inherits the deadline, level 0; the deadline reaction is at level 1). The
  * LF tests show the order with a C global counter; here the trace shows it: with one worker it
  * lists the reactions of a tag in the order they ran.
  */
final class DeadlinePriorityProbe(inherited: Boolean, deadline: Boolean = true) extends Stateless:
  final class NoDeadline extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t)((s, _) => (s, Effects.none)).named("r")
    )
  final class WithDeadline extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    override def timers = Vector(t)
    override def reactions =
      val first = Option.when(inherited)(
        Reaction[S].on(t)((s, _) => (s, Effects.none)).named("first")
      )
      val named = Reaction[S].on(t).named("r")
      val r = if deadline then named.deadline(100.sec)((s, _) => (s, Effects.none)) else named
      first.toVector :+ r((s, _) => (s, Effects.none))
  val aR: NoDeadline = NoDeadline()
  val a: Child.One[NoDeadline] = Child(aR)
  val bR: WithDeadline = WithDeadline()
  val b: Child.One[WithDeadline] = Child(bR)
  override def children = Vector(a, b)

/** LF test DeadlineWithAfterDelay.lf: `a` sends 1 every 100 ms `after 100 ms` to `b` (`deadline(100
  * sec)`). The delay stops inference: `a` has no inferred deadline, so at each tag from 100 ms
  * `b.r` runs before `a.r`.
  */
final class DeadlineAfterDelayProbe extends Stateless:
  final class Source extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 100.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s, out := 1)).named("r")
    )
  final class SinkWithDeadline extends Stateless:
    val in: Input[Int] = Input[Int]
    override def inputs = Vector(in)
    override def reactions = Vector(
      Reaction[S]
        .on(in)
        .named("r")
        .deadline(100.sec)((s, _) => (s, Effects.none))
        .apply((s, _) => (s, Effects.none))
    )
  val aR: Source = new Source()
  val a: Child.One[Source] = Child(aR)
  val bR: SinkWithDeadline = SinkWithDeadline()
  val b: Child.One[SinkWithDeadline] = Child(bR)
  override def children = Vector(a, b)
  override def connections = Vector((aR.out ~> bR.in).after(100.ms))

/** Equal deadlines: `a` (declared first) has a reaction to the timer without a deadline (level 0)
  * and then one with a deadline of 10 ms (level 1); `b` has one reaction with a deadline of 10 ms
  * (level 0). All three have the inferred deadline 10 ms, so the level decides: `b.r` runs before
  * `a.r`.
  */
final class EqualDeadlineProbe extends Stateless:
  final class A extends Stateless:
    val t: Timer = Timer.named("t", Duration.Zero, None)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t)((s, _) => (s, Effects.none)).named("first"),
      Reaction[S]
        .on(t)
        .named("r")
        .deadline(10.ms)((s, _) => (s, Effects.none))
        .apply((s, _) => (s, Effects.none))
    )
  final class B extends Stateless:
    val t: Timer = Timer.named("t", Duration.Zero, None)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S]
        .on(t)
        .named("r")
        .deadline(10.ms)((s, _) => (s, Effects.none))
        .apply((s, _) => (s, Effects.none))
    )
  val aR: A = A()
  val a: Child.One[A] = Child(aR)
  val bR: B = B()
  val b: Child.One[B] = Child(bR)
  override def children = Vector(a, b)

/** LF test DeadlineWithBanks.lf: a bank `rp` of 4 reactors, each with `timer t(0, 100 ms)` and a
  * reaction that sends to its own sink: `rp.out -> s1.in, s2.in, s3.in, s4.in`, with sink deadlines
  * 14, 12, 11 and 13 ms. The members inherit the deadlines of their sinks, so they run in the order
  * 2, 1, 3, 0 (the LF test shows it with a C global counter; here the trace shows it).
  */
final class DeadlineBanksProbe extends Stateless:
  val rp: Bank[DeadlineBanksProbe.Member] = Bank(4)(DeadlineBanksProbe.Member(_))
  private val sinkR: Vector[DeadlineBanksProbe.Sink^{}] =
    Elements.map(Vector(14, 12, 11, 13))(d => DeadlineBanksProbe.Sink(d.ms))
  val sinks: Vector[Child[?]] =
    Elements.map(sinkR.zipWithIndex)((r, i) => Child.named(s"s${i + 1}", r): Child[?])
  override def children = rp +: sinks
  private val sinkIns: Vector[Input[Int]^{}] = Elements.map(sinkR)(r => r.in)
  override def connections = Vector(Connection.of(rp.ports(_.out))(sinkIns*))

object DeadlineBanksProbe:
  final class Member(idx: Int) extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out).named("r")((s, _) => (s, out := idx))
    )
  final class Sink(dead: Duration) extends Stateless:
    val in: Input[Int] = Input[Int]
    override def inputs = Vector(in)
    override def reactions = Vector(
      Reaction[S].on(in).named("r").deadline(dead)((s, _) => (s, Effects.none))((s, _) =>
        (s, Effects.none)
      )
    )
