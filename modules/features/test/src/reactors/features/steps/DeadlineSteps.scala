package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.RandomNetworks.{*, given}
import reactors.features.{Family, Steps}

/** Body costs of the probes under a virtual clock ([[BodyTime.Virtual]]): the virtual time the
  * reaction with fully qualified name `fqn` takes at the relative tag `at`.
  */
object DeadlineCosts:
  /** `d` for the reaction `fqn` at the relative tag `at`, else nothing. */
  def at(fqn: String, at: Tag, d: Duration): (String, Tag) => Duration =
    (f, t) => if f == fqn && t == at then d else Duration.Zero

  /** `d` for the reaction `fqn` at every tag, else nothing. */
  def always(fqn: String, d: Duration): (String, Tag) => Duration =
    (f, _) => if f == fqn then d else Duration.Zero

/** A reaction to a timer at `offset` that writes "on time" to `out`. `deadline`: its deadline and
  * kind ("handler": the handler writes "late"; "hint": no handler). `slow`: an earlier reaction to
  * the same timer, `main.slow`, that takes this long first: blocks on the real clock (`real`, a
  * test device), or takes it as its virtual cost ([[DeadlineProbe.cost]], exact under a virtual
  * clock).
  */
final class DeadlineProbe(
    offset: Duration,
    deadline: Option[(Duration, String)],
    slow: Option[Duration],
    real: Boolean = true
) extends Stateless:
  val out: Output[String] = Output[String]
  val t: Timer = Timer.named("t", offset, None)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions =
    val slowR = slow.map { d =>
      Reaction[S](on = Vector(t)) { (s, _) =>
        if real then Thread.sleep(d.toNanos / 1000000L)
        (s, Effects.none)
      }.named("slow")
    }
    val r = Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s, out := "on time"))
      .named("r")
    val withDeadline = deadline match
      case None                 => r
      case Some((d, "handler")) => r.deadline(d)((s, _) => (s, out := "late"))
      case Some((d, "hint"))    => r.deadlineHint(d)
      case Some((_, k))         => sys.error(s"unknown deadline kind $k")
    slowR.toVector :+ withDeadline

object DeadlineProbe:
  /** The virtual cost of `main.slow`. */
  def cost(slow: Option[Duration]): (String, Tag) => Duration =
    slow.fold(Family.noCost)(DeadlineCosts.always("main.slow", _))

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
      val slow = Reaction[S](on = Vector(t))((s, _) => (s, Effects.none)).named("slow")
      Vector(slowHint.fold(slow)(slow.deadlineHint))
  final class B extends Stateless:
    val t: Timer = Timer.named("t", Duration.Zero, None)
    val out: Output[String] = Output[String]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(t))((s, _) => (s, Effects.none)).named("first"),
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s, out := "on time"))
        .named("r")
        .deadline(deadline)((s, _) => (s, out := "late"))
    )
  val a = Child(A())
  val b = Child(B())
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
      Reaction[S](on = Vector(t), effects = Vector(pulse))((s, _) => (s, pulse := 0))
    )
  final class Detector extends Stateless:
    val trigger: Input[Int] = Input[Int]
    val out: Output[String] = Output[String]
    override def inputs = Vector(trigger)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(trigger), effects = Vector(out))((s, _) => (s, out := "on time"))
        .deadline(Duration.Zero)((s, _) => (s, out := "late"))
    )
  val g = Child(Generator())
  val d = Child(Detector())
  override def children = Vector(g, d)
  override def connections = Vector(g(_.pulse) ~> d(_.trigger))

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
  private def handler(s: S, v: View): (S, Effects) =
    (s.withLog(s.log :+ s"handler at ${v.elapsed.toNanos / 1000000L} ms"), Effects.none)
  override def reactions = Vector(
    Reaction[S](on = Vector(t)) { (s, v) =>
      if !s.decreased then
        val updated = 50.ms
        val late = v.physicalNow - v.tag.time > updated.toNanos
        val (s1, _) = if late then handler(s, v) else (s, Effects.none)
        (s1.withLog(s1.log :+ s"check $late").withDecreased(true), Effects.updateDeadline(updated))
      else (s.withLog(s.log :+ "body"), Effects.none)
    }.named("r").deadline(100.ms)((s, v) => handler(s, v)),
    Reaction[S](on = Vector(t))((s, _) => (s, Effects.none)).named("rest"),
    Reaction[S](on = Vector(shutdown), effects = Vector(out))((s, _) =>
      (s, out := s.log.mkString(", "))
    )
  )

object DeadlineUpdateProbe:
  /** `r` works 60 ms before its check at tag 0; the handler it invokes takes 60 ms more (`rest`).
    */
  val cost: (String, Tag) => Duration = (f, t) =>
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
  private def handler(s: S): (S, Effects) = (s.withLog(s.log :+ "handler"), a.scheduled(42))
  override def reactions =
    val r = Reaction[S](on = Vector(startup), effects = Vector(a)) { (s, v) =>
      val late = v.deadlineMissed
      if loop then if late then handler(s) else (s, Effects.none)
      else
        val (s1, es) = if late && invoke then handler(s) else (s, Effects.none)
        (s1.withLog(s1.log :+ s"check $late"), es)
    }.named("r")
    Vector(
      deadline.fold(r)(dl => r.deadline(dl)((s, _) => handler(s))),
      Reaction[S](on = Vector(a))((s, v) => (s.withLog(s.log :+ v.get(a).toString), Effects.none)),
      Reaction[S](on = Vector(shutdown), effects = Vector(out))((s, _) =>
        (s, out := s.log.mkString(", "))
      )
    )

object CheckDeadlineProbe:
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
      val r = Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 1))
        .named("a")
      Vector(a.fold(r)(r.deadlineHint))
  final class Dst extends Stateless:
    val in: Input[Int] = Input[Int]
    override def inputs = Vector(in)
    override def reactions =
      val r = Reaction[S](on = Vector(in))((s, _) => (s, Effects.none)).named("b")
      Vector(b.fold(r)(r.deadlineHint))
  val src = Child(Src())
  val dst = Child(Dst())
  override def children = Vector(src, dst)
  override def connections =
    val c = src(_.out) ~> dst(_.in)
    Vector(delay.fold(c)(c.after))

/** A counter shared by the reactors of one probe, as the C global `global_cnt` of the LF tests: a
  * test probe of the order in which independent reactions run, which no state of the model can show
  * (the spec: "side effects outside the model show it").
  */
final class SharedCounter:
  private val n = java.util.concurrent.atomic.AtomicInteger(0)
  def get: Int = n.get
  def set(v: Int): Unit = n.set(v)
  def add(d: Int): Unit = { val _ = n.addAndGet(d) }

/** LF tests DeadlinePriority.lf (`inherited = false`) and DeadlineInherited.lf (`inherited`): `a`
  * (declared first) increments a counter shared by both reactors, as the C global `global_cnt`, at
  * each tag of `timer t(0, 100 ms)`. The reaction of `b`, with `deadline(100 sec)` unless
  * `deadline` is false, writes the counter it sees to `b.seen` and decrements it. With `inherited`,
  * `b` first has a reaction without a deadline (it inherits the deadline, level 0; the deadline
  * reaction is at level 1). `b` sees 0 only if it runs before `a`.
  */
final class DeadlinePriorityProbe(inherited: Boolean, deadline: Boolean = true) extends Stateless:
  private val globalCnt = SharedCounter()
  final class NoDeadline extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t)) { (s, _) =>
        globalCnt.add(1)
        (s, Effects.none)
      }.named("r")
    )
  final class WithDeadline extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    val seen: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(seen)
    override def reactions =
      val first = Option.when(inherited)(
        Reaction[S](on = Vector(t))((s, _) => (s, Effects.none)).named("first")
      )
      val r = Reaction[S](on = Vector(t), effects = Vector(seen)) { (s, _) =>
        val c = globalCnt.get
        globalCnt.add(-1)
        (s, seen := c)
      }.named("r")
      first.toVector :+ (if deadline then r.deadline(100.sec)((s, _) => (s, Effects.none)) else r)
  val a = Child(NoDeadline())
  val b = Child(WithDeadline())
  override def children = Vector(a, b)

/** LF test DeadlineWithAfterDelay.lf: `a` sends 1 every 100 ms `after 100 ms` to `b` and increments
  * the shared counter; `b` (`deadline(100 sec)`) decrements it and writes it to `b.seen`. The delay
  * stops inference: `a` has no inferred deadline, so at each tag from 100 ms `b` runs first and
  * sees 0.
  */
final class DeadlineAfterDelayProbe extends Stateless:
  private val globalCnt = SharedCounter()
  final class Source extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 100.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out)) { (s, _) =>
        globalCnt.add(1)
        (s, out := 1)
      }.named("r")
    )
  final class SinkWithDeadline extends Stateless:
    val in: Input[Int] = Input[Int]
    val seen: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(seen)) { (s, _) =>
        globalCnt.add(-1)
        (s, seen := globalCnt.get)
      }.named("r").deadline(100.sec)((s, _) => (s, Effects.none))
    )
  val a = Child(new Source())
  val b = Child(SinkWithDeadline())
  override def children = Vector(a, b)
  override def connections = Vector((a(_.out) ~> b(_.in)).after(100.ms))

/** LF test DeadlineWithBanks.lf: a bank `rp` of 4 reactors, each with `timer t(0, 100 ms)` and a
  * reaction that sends to its own sink: `rp.out -> s1.in, s2.in, s3.in, s4.in`, with sink deadlines
  * 14, 12, 11 and 13 ms. Each member writes the shared counter it sees to `rp[i].seen` and
  * increments it; member 0 resets it. The members inherit the deadlines of their sinks, so they run
  * in the order 2, 1, 3, 0 and see 3, 1, 0, 2.
  */
final class DeadlineBanksProbe extends Stateless:
  private val globalCnt = SharedCounter()
  final class Member(idx: Int) extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    val out: Output[Int] = Output[Int]
    val seen: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out, seen)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out, seen)) { (s, _) =>
        val c = globalCnt.get
        globalCnt.set(if idx == 0 then 0 else c + 1)
        (s, (seen := c) ++ (out := idx))
      }.named("r")
    )
  final class Sink(dead: Duration) extends Stateless:
    val in: Input[Int] = Input[Int]
    override def inputs = Vector(in)
    override def reactions = Vector(
      Reaction[S](on = Vector(in))((s, _) => (s, Effects.none))
        .named("r")
        .deadline(dead)((s, _) => (s, Effects.none))
    )
  val rp: Bank[Member] = Bank(4)(Member(_))
  val sinks: Vector[Child.One[Sink]] =
    Vector(14, 12, 11, 13).zipWithIndex.map((d, i) => Child.named(s"s${i + 1}", new Sink(d.ms)))
  override def children = rp +: sinks
  override def connections = Vector(Connection(Vector(rp.ports(_.out)), sinks.map(_(_.in))))

/** Equal deadlines: `a` (declared first) has a reaction to the timer without a deadline (level 0)
  * and then one with a deadline of 10 ms (level 1) that writes the shared counter it sees to
  * `a.seen`; `b` has one reaction with a deadline of 10 ms (level 0) that increments it. All three
  * have the inferred deadline 10 ms, so the level decides: `a`'s second reaction sees 1.
  */
final class EqualDeadlineProbe extends Stateless:
  private val globalCnt = SharedCounter()
  final class A extends Stateless:
    val t: Timer = Timer.named("t", Duration.Zero, None)
    val seen: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S](on = Vector(t))((s, _) => (s, Effects.none)).named("first"),
      Reaction[S](on = Vector(t), effects = Vector(seen))((s, _) => (s, seen := globalCnt.get))
        .named("r")
        .deadline(10.ms)((s, _) => (s, Effects.none))
    )
  final class B extends Stateless:
    val t: Timer = Timer.named("t", Duration.Zero, None)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t)) { (s, _) =>
        globalCnt.add(1)
        (s, Effects.none)
      }.named("r").deadline(10.ms)((s, _) => (s, Effects.none))
    )
  val a = Child(A())
  val b = Child(B())
  override def children = Vector(a, b)

/** Steps of `features/009-deadlines`. */
trait DeadlineSteps extends VirtualClockSteps:

  private var dlOffset = Duration.Zero
  private var dl = Option.empty[(Duration, String)]
  private var dlSlow = Option.empty[Duration]
  private var dlReal = true
  private var infA = Option.empty[Duration]
  private var infB = Option.empty[Duration]
  private var infDelay = Option.empty[Duration]

  private def useDeadline(): Unit =
    val p = (dlOffset, dl, dlSlow, dlReal)
    program = Some(() => DeadlineProbe(p._1, p._2, p._3, p._4))

  private def useInference(): Unit =
    val p = (infA, infB, infDelay)
    program = Some(() => InferenceProbe(p._1, p._2, p._3))

  Given("""a reaction to a timer at {duration} with a deadline of {duration} and a handler""") {
    (o: Duration, d: Duration) =>
      dlOffset = o
      dl = Some(d -> "handler")
      useDeadline()
  }

  Given("""a reaction to a timer at {duration} with a deadline of {duration} and no handler""") {
    (o: Duration, d: Duration) =>
      dlOffset = o
      dl = Some(d -> "hint")
      useDeadline()
  }

  Given("""a reaction to a timer at {duration} without a deadline""") { (o: Duration) =>
    dlOffset = o
    useDeadline()
  }

  Given("""before it, a reaction to the same timer blocks for {duration} of real time""") {
    (d: Duration) =>
      dlSlow = Some(d)
      useDeadline()
  }

  Given("""before it, a reaction to the same timer takes {duration}""") { (d: Duration) =>
    dlSlow = Some(d)
    dlReal = false
    bodyCost = DeadlineProbe.cost(dlSlow)
    useDeadline()
  }

  Given(
    """a reactor whose reaction to a timer at 0 ms takes {duration}, and another reactor whose second reaction to that timer has a deadline of {duration} and a handler"""
  ) { (d: Duration, dl: Duration) =>
    bodyCost = SameLevelProbe.cost(d)
    program = Some(() => SameLevelProbe(dl))
  }

  Given(
    """a reactor whose reaction to a timer at 0 ms takes {duration} with a deadline of {duration} and no handler, and another reactor whose second reaction to that timer has a deadline of {duration} and a handler"""
  ) { (d: Duration, hint: Duration, dl: Duration) =>
    bodyCost = SameLevelProbe.cost(d)
    program = Some(() => SameLevelProbe(dl, Some(hint)))
  }

  Given(
    """the DeadlinePriority program: a reaction with a deadline and an independent one without"""
  ) { () =>
    program = Some(() => DeadlinePriorityProbe(inherited = false))
  }

  Given(
    """the DeadlinePriority program without the deadline: two independent reactions without deadlines"""
  ) { () =>
    program = Some(() => DeadlinePriorityProbe(inherited = false, deadline = false))
  }

  Given(
    """the DeadlineInherited program: the deadline reaction is at level 1, after a reaction of its reactor without a deadline"""
  ) { () =>
    program = Some(() => DeadlinePriorityProbe(inherited = true))
  }

  Given(
    """the DeadlineWithAfterDelay program: a source sends after 100 ms to a reaction with a deadline"""
  ) { () =>
    program = Some(() => DeadlineAfterDelayProbe())
  }

  Given(
    """the DeadlineWithBanks program: a bank of 4 reactors sends to sinks with deadlines 14, 12, 11 and 13 ms"""
  ) { () =>
    program = Some(() => DeadlineBanksProbe())
  }

  Given(
    """a reactor declared first whose reaction with a deadline of 10 ms is at level 1, and another whose reaction with a deadline of 10 ms is at level 0"""
  ) { () =>
    program = Some(() => EqualDeadlineProbe())
  }

  Then("""{string} sees the shared counter {int} at each of the {int} tags""") {
    (port: String, n: Int, k: Int) =>
      Steps.equal(
        run.valuesOf(s"main.$port").map(_._2),
        Vector.fill(k)(n),
        s"counter seen by $port"
      )
  }

  Then("""{string} sees the shared counter {int} once""") { (port: String, n: Int) =>
    Steps.equal(run.valuesOf(s"main.$port").map(_._2), Vector(n), s"counter seen by $port")
  }

  Then("""the bank members see the shared counter {string} at each of the {int} tags""") {
    (seen: String, k: Int) =>
      val want = seen.split(", ").toVector.map(_.toInt)
      val got = (0 until 4).map(i => run.valuesOf(s"main.rp[$i].seen").map(_._2)).toVector
      Steps.equal(got, want.map(Vector.fill(k)(_)), "counter seen by rp[0..3]")
  }

  Given("""the DeadlineZero program: a generator every 100 ms feeds a reaction with deadline 0""") {
    () => program = Some(() => DeadlineZeroProbe())
  }

  Given(
    """the DeadlineUpdateDecrease program: a reaction to a timer every 50 ms with deadline 100 ms updates it to 50 ms"""
  ) { () =>
    bodyCost = DeadlineUpdateProbe.cost
    program = Some(() => DeadlineUpdateProbe())
  }

  Given(
    """a startup reaction with a deadline of {duration} and a handler takes {duration}, then checks its deadline {word} the handler"""
  ) { (dl: Duration, d: Duration, how: String) =>
    bodyCost = CheckDeadlineProbe.cost(Some(dl), d, loop = false)
    program = Some(() => CheckDeadlineProbe(Some(dl), how == "invoking", loop = false))
  }

  Given("""a startup reaction without a deadline takes {duration}, then checks its deadline""") {
    (d: Duration) =>
      bodyCost = CheckDeadlineProbe.cost(None, d, loop = false)
      program = Some(() => CheckDeadlineProbe(None, true, loop = false))
  }

  Given(
    """the DeadlineAnytime program: a startup reaction with a deadline of {duration} checks it every {duration} until lf_check_deadline invokes the handler, which schedules an action"""
  ) { (dl: Duration, d: Duration) =>
    bodyCost = CheckDeadlineProbe.cost(Some(dl), d, loop = true)
    program = Some(() => CheckDeadlineProbe(Some(dl), true, loop = true))
  }

  Then("""the reaction with the deadline writes {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.out").map(_._2), Vector(s), "what the reaction wrote")
  }

  Then("""the reaction with the deadline in the other reactor writes {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.b.out").map(_._2), Vector(s), "what the reaction wrote")
  }

  Then("""the detector writes {string} at each of the {int} pulses""") { (s: String, n: Int) =>
    Steps.equal(run.valuesOf("main.d.out").map(_._2), Vector.fill(n)(s), "what the detector wrote")
  }

  Then("""the deadline log is {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.log").map(_._2), Vector(s), "deadline log")
  }

  Given("""a reaction "a" whose output triggers a reaction "b" with a deadline of {duration}""") {
    (d: Duration) =>
      infB = Some(d)
      useInference()
  }

  Given("""reaction "a" has a deadline of {duration}""") { (d: Duration) =>
    infA = Some(d)
    useInference()
  }

  Given("""the connection from "a" to "b" has a logical delay of {duration}""") { (d: Duration) =>
    infDelay = Some(d)
    useInference()
  }

  private def inferred(name: String): Option[Duration] =
    val asm = Assembly.of(program.getOrElse(sys.error("no program"))())
    asm.reactions
      .find(_.reaction.label.contains(name))
      .getOrElse(sys.error(s"no reaction $name"))
      .inferredDeadline

  Then("""the inferred deadline of reaction {string} is {duration}""") { (n: String, d: Duration) =>
    Steps.equal(inferred(n), Some(d), s"inferred deadline of $n")
  }

  Then("""reaction {string} has no inferred deadline""") { (n: String) =>
    Steps.equal(inferred(n), None, s"inferred deadline of $n")
  }

  Then(
    """for any network with deadlines on every reaction, under a virtual clock in real time, no handler runs and the trace is that of the network without deadlines"""
  ) { () =>
    val timeout = 40.ms
    val prop = Prop.forAll(genNet(maxNodes = 5), Gen.choose(1L, 5L), Gen.long) { (spec, d, seed) =>
      val plain = family.runSync(RNet(spec), RunConfig(fast = true, timeout = Some(timeout)))
      val rt = family
        .runVirtual(RNet(spec, deadline = Some(d.ms)), RunConfig(timeout = Some(timeout)), seed)
        .result
      Prop(!rt.trace.exists(_.writes.exists(_._2 == RNode.Late))) :| s"a handler ran: $spec" &&
      Prop(rt.trace == plain.trace) :| s"trace with deadline $d ms, seed $seed: $spec"
    }
    PropertyCheck.run("NeverLateWithoutLag", prop, minSuccessfulTests = 150).orThrow
  }

  Then(
    """for any network with deadline hints on random reactions, in fast mode, every reaction writes the same values at each tag as without hints, and no reaction has a higher priority than a reaction it depends on"""
  ) { () =>
    val cfg = RunConfig(fast = true, timeout = Some(40.ms))
    val prop = Prop.forAll(genNet(maxNodes = 6), Gen.long) { (spec, seed) =>
      val rnd = scala.util.Random(seed)
      val hints = (for
        j <- spec.nodes.indices
        r <- spec.nodes(j).reactions.indices
        if rnd.nextInt(3) == 0
      yield (j, r) -> (1 + rnd.nextInt(5)).ms).toMap
      def byTag(r: RunResult) =
        r.trace.groupBy(_.tag).view.mapValues(_.map(e => e.reaction -> e.writes).toSet).toMap
      val plain = family.runSync(RNet(spec), cfg)
      val prio = family.runSync(RNet(spec, hints = hints), cfg)
      val asm = Assembly.of(RNet(spec, hints = hints))
      val rid = asm.reactions.map(ri => (ri.reaction: AnyRef) -> ri.rid).toMap
      def key(i: Int) =
        val ri = asm.reactions(i)
        (ri.inferredDeadline.fold(Long.MaxValue)(_.toNanos), ri.level)
      val edges = asm.dag.succ.toVector.flatMap((a, bs) => bs.map(a -> _))
      val inverted = Assembly.contract(_ => true, edges).toVector.flatMap { (u, ds) =>
        ds.toVector.map(d => (rid(u), rid(d))).filterNot { (u, d) =>
          key(u)._1 <= key(d)._1 && key(u)._2 < key(d)._2
        }
      }
      Prop(inverted.isEmpty) :| s"priority against precedence $inverted: $spec, hints $hints" &&
      Prop(byTag(prio) == byTag(plain)) :| s"values changed by hints $hints: $spec"
    }
    PropertyCheck.run("PriorityKeepsPrecedence", prop, minSuccessfulTests = 150).orThrow
  }

  Then(
    """for any lag made by the cost of an earlier reaction, under a virtual clock, the handler runs exactly when the lag is larger than the deadline"""
  ) { () =>
    val cfg = RunConfig(timeout = Some(100.ms))
    val gen = for
      lag <- Gen.choose(0L, 12L)
      d <- Gen.choose(1L, 10L)
      seed <- Gen.long
    yield (lag, d, seed)
    val prop = Prop.forAll(gen) { (lag, d, seed) =>
      val p = DeadlineProbe(Duration.Zero, Some(d.ms -> "handler"), Some(lag.ms), real = false)
      val got = family
        .runVirtual(p, cfg, seed, cost = DeadlineProbe.cost(Some(lag.ms)))
        .result
        .valuesOf("main.out")
        .map(_._2)
      val want = Vector(if lag > d then "late" else "on time")
      Prop(got == want) :| s"lag $lag ms, deadline $d ms, seed $seed: got $got"
    }
    PropertyCheck.run("DeadlineBoundary", prop, minSuccessfulTests = 100).orThrow
  }
