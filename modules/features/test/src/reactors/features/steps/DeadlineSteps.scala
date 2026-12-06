package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.RandomNetworks.{*, given}
import reactors.features.Steps

/** A reaction to a timer at `offset` that writes "on time" to `out`. `deadline`: its deadline and
  * kind ("handler": the handler writes "late"; "hint": no handler). `slow`: an earlier reaction to
  * the same timer that takes this long first: blocks on the real clock (`real`), or sleeps with LF
  * `lf_sleep` (`sleep`, exact under a virtual clock).
  */
final class DeadlineProbe(
    offset: Duration,
    deadline: Option[(Duration, String)],
    slow: Option[Duration],
    real: Boolean = true
) extends Reactor:
  val out: Output[String] = outputNamed[String]("out", "String")
  val t: Timer = timerNamed("t", offset, None)
  slow.foreach { d =>
    reaction(t).named("slow")(if real then Thread.sleep(d.toNanos / 1000000L) else sleep(d))
  }
  private val r = reaction(t).effects(out).named("r")(out.set("on time"))
  deadline.foreach {
    case (d, "handler") => r.deadline(d)(out.set("late"))
    case (d, "hint")    => r.deadlineHint(d)
    case (_, k)         => sys.error(s"unknown deadline kind $k")
  }

/** Reactor `a` has a reaction to the timer that sleeps `d` (level 0), with deadline hint
  * `slowHint`. Reactor `b` has a no-op reaction to the timer (level 0) and then one with a deadline
  * (level 1) that writes "on time" or, in its handler, "late" to `b.out`. Deadline priority runs
  * `b` first unless the hint is shorter than `deadline`.
  */
final class SameLevelProbe(d: Duration, deadline: Duration, slowHint: Option[Duration] = None)
    extends Reactor:
  final class A extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, None)
    private val slow = reaction(t).named("slow")(sleep(d))
    slowHint.foreach(h => slow.deadlineHint(h))
  final class B extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, None)
    val out: Output[String] = outputNamed[String]("out", "String")
    reaction(t).named("first")(())
    reaction(t).effects(out).named("r")(out.set("on time")).deadline(deadline)(out.set("late"))
  val a: A = childNamed("a", A())
  val b: B = childNamed("b", B())

/** LF test DeadlineZero.lf: a generator `timer t(0, 100 ms)` sends to a detector whose reaction has
  * `deadline(0)`. The body writes "on time", the handler "late".
  */
final class DeadlineZeroProbe extends Reactor:
  final class Generator extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, Some(100.ms))
    val pulse: Output[Int] = outputNamed[Int]("pulse", "Int")
    reaction(t).effects(pulse)(pulse.set(0))
  final class Detector extends Reactor:
    val trigger: Input[Int] = inputNamed[Int]("trigger", "Int")
    val out: Output[String] = outputNamed[String]("out", "String")
    reaction(trigger).effects(out)(out.set("on time")).deadline(Duration.Zero)(out.set("late"))
  val g: Generator = childNamed("g", Generator())
  val d: Detector = childNamed("d", Detector())
  connect(g.pulse, d.trigger)

/** LF test DeadlineUpdateDecrease.lf: a reaction to `timer t(0, 50 ms)` with `deadline(100 ms)`. At
  * its first run it updates its deadline to 50 ms, sleeps 60 ms and checks the deadline (the
  * handler runs inside the body); the handler sleeps 60 ms. At 50 ms the reaction starts 70 ms
  * late: only the updated deadline makes it miss. `shutdown` writes the log to `log`.
  */
final class DeadlineUpdateProbe extends Reactor:
  val out: Output[String] = outputNamed[String]("log", "String")
  val log: State[Vector[String]] =
    stateNamed[Vector[String]]("log", () => Vector.empty, false, "Vector[String]", "Vector.empty")
  val decreased: State[Boolean] =
    stateNamed[Boolean]("decreased", () => false, false, "Boolean", "false")
  val t: Timer = timerNamed("t", Duration.Zero, Some(50.ms))
  reaction(t)
    .named("r") {
      if !decreased.get then
        updateDeadline(50.ms)
        sleep(60.ms)
        val late = checkDeadline(true)
        log.update(_ :+ s"check $late")
        decreased.set(true)
      else log.update(_ :+ "body")
    }
    .deadline(100.ms) {
      log.update(_ :+ s"handler at ${elapsed.toNanos / 1000000L} ms")
      sleep(60.ms)
    }
  reaction(shutdown).effects(out)(out.set(log.get.mkString(", ")))

/** A startup reaction with an optional deadline whose body sleeps `d`, then calls LF
  * `lf_check_deadline(self, invoke)` and logs the result; the handler logs "handler". With `loop`,
  * LF test DeadlineAnytime.lf: the body sleeps `d` until the check is true; the handler schedules
  * `a`, whose reaction logs "42".
  */
final class CheckDeadlineProbe(
    deadline: Option[Duration],
    d: Duration,
    invoke: Boolean,
    loop: Boolean
) extends Reactor:
  val out: Output[String] = outputNamed[String]("log", "String")
  val log: State[Vector[String]] =
    stateNamed[Vector[String]]("log", () => Vector.empty, false, "Vector[String]", "Vector.empty")
  val a: Action[Int] = actionNamed[Int]("a", false, Duration.Zero, None, Policy.Defer, "Int")
  private val r = reaction(startup)
    .effects(a)
    .named("r") {
      if loop then while !checkDeadline(invoke) do sleep(d)
      else
        sleep(d)
        val late = checkDeadline(invoke)
        log.update(_ :+ s"check $late")
    }
  deadline.foreach { dl =>
    r.deadline(dl) {
      log.update(_ :+ "handler")
      a.schedule(42)
    }
  }
  reaction(a)(log.update(_ :+ a.get.toString))
  reaction(shutdown).effects(out)(out.set(log.get.mkString(", ")))

/** Reaction `a` of `src` sends to reaction `b` of `dst` (with an optional `after` delay). Each may
  * have a deadline hint.
  */
final class InferenceProbe(a: Option[Duration], b: Option[Duration], delay: Option[Duration])
    extends Reactor:
  final class Src extends Reactor:
    val out: Output[Int] = outputNamed[Int]("out", "Int")
    private val r = reaction(startup).effects(out).named("a")(out.set(1))
    a.foreach(d => r.deadlineHint(d))
  final class Dst extends Reactor:
    val in: Input[Int] = inputNamed[Int]("in", "Int")
    private val r = reaction(in).named("b")(())
    b.foreach(d => r.deadlineHint(d))
  val src: Src = childNamed("src", Src())
  val dst: Dst = childNamed("dst", Dst())
  delay match
    case Some(d) => connect(src.out, dst.in, d)
    case None    => connect(src.out, dst.in)

/** LF tests DeadlinePriority.lf (`inherited = false`) and DeadlineInherited.lf (`inherited`): `a`
  * (declared first) increments a counter shared by both reactors, as the C global `global_cnt`, at
  * each tag of `timer t(0, 100 ms)`. The reaction of `b`, with `deadline(100 sec)` unless
  * `deadline` is false, writes the counter it sees to `b.seen` and decrements it. With `inherited`,
  * `b` first has a reaction without a deadline (it inherits the deadline, level 0; the deadline
  * reaction is at level 1). `b` sees 0 only if it runs before `a`.
  */
final class DeadlinePriorityProbe(inherited: Boolean, deadline: Boolean = true) extends Reactor:
  private var globalCnt = 0
  final class NoDeadline extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, Some(100.ms))
    reaction(t).named("r")(globalCnt += 1)
  final class WithDeadline extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, Some(100.ms))
    val seen: Output[Int] = outputNamed[Int]("seen", "Int")
    if inherited then reaction(t).named("first")(())
    private val r = reaction(t).effects(seen).named("r") {
      seen.set(globalCnt)
      globalCnt -= 1
    }
    if deadline then r.deadline(100.sec)(())
  val a: NoDeadline = childNamed("a", NoDeadline())
  val b: WithDeadline = childNamed("b", WithDeadline())

/** LF test DeadlineWithAfterDelay.lf: `a` sends 1 every 100 ms `after 100 ms` to `b` and increments
  * the shared counter; `b` (`deadline(100 sec)`) decrements it and writes it to `b.seen`. The delay
  * stops inference: `a` has no inferred deadline, so at each tag from 100 ms `b` runs first and
  * sees 0.
  */
final class DeadlineAfterDelayProbe extends Reactor:
  private var globalCnt = 0
  final class Source extends Reactor:
    val out: Output[Int] = outputNamed[Int]("out", "Int")
    val t: Timer = timerNamed("t", Duration.Zero, Some(100.ms))
    reaction(t).effects(out).named("r") {
      out.set(1)
      globalCnt += 1
    }
  final class SinkWithDeadline extends Reactor:
    val in: Input[Int] = inputNamed[Int]("in", "Int")
    val seen: Output[Int] = outputNamed[Int]("seen", "Int")
    reaction(in)
      .effects(seen)
      .named("r") {
        globalCnt -= 1
        seen.set(globalCnt)
      }
      .deadline(100.sec)(())
  val a: Source = childNamed("a", Source())
  val b: SinkWithDeadline = childNamed("b", SinkWithDeadline())
  connect(a.out, b.in, 100.ms)

/** LF test DeadlineWithBanks.lf: a bank `rp` of 4 reactors, each with `timer t(0, 100 ms)` and a
  * reaction that sends to its own sink: `rp.out -> s1.in, s2.in, s3.in, s4.in`, with sink deadlines
  * 14, 12, 11 and 13 ms. Each member writes the shared counter it sees to `rp[i].seen` and
  * increments it; member 0 resets it. The members inherit the deadlines of their sinks, so they run
  * in the order 2, 1, 3, 0 and see 3, 1, 0, 2.
  */
final class DeadlineBanksProbe extends Reactor:
  private var globalCnt = 0
  final class Member(idx: Int) extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, Some(100.ms))
    val out: Output[Int] = outputNamed[Int]("out", "Int")
    val seen: Output[Int] = outputNamed[Int]("seen", "Int")
    reaction(t).effects(out, seen).named("r") {
      seen.set(globalCnt)
      out.set(idx)
      globalCnt += 1
      if idx == 0 then globalCnt = 0
    }
  final class Sink(dead: Duration) extends Reactor:
    val in: Input[Int] = inputNamed[Int]("in", "Int")
    reaction(in).named("r")(()).deadline(dead)(())
  val rp: Bank[Member] = bankNamed("rp", 4)(Member(_))
  val sinks: Vector[Sink] =
    Vector(14, 12, 11, 13).zipWithIndex.map((d, i) => childNamed(s"s${i + 1}", new Sink(d.ms)))
  connectAll(Vector(rp.ports(_.out)), sinks.map(_.in), iterated = false, None, physical = false)

/** Equal deadlines: `a` (declared first) has a reaction to the timer without a deadline (level 0)
  * and then one with a deadline of 10 ms (level 1) that writes the shared counter it sees to
  * `a.seen`; `b` has one reaction with a deadline of 10 ms (level 0) that increments it. All three
  * have the inferred deadline 10 ms, so the level decides: `a`'s second reaction sees 1.
  */
final class EqualDeadlineProbe extends Reactor:
  private var globalCnt = 0
  final class A extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, None)
    val seen: Output[Int] = outputNamed[Int]("seen", "Int")
    reaction(t).named("first")(())
    reaction(t).effects(seen).named("r")(seen.set(globalCnt)).deadline(10.ms)(())
  final class B extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, None)
    reaction(t).named("r")(globalCnt += 1).deadline(10.ms)(())
  val a: A = childNamed("a", A())
  val b: B = childNamed("b", B())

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

  Given("""before it, a reaction to the same timer sleeps {duration}""") { (d: Duration) =>
    dlSlow = Some(d)
    dlReal = false
    useDeadline()
  }

  Given(
    """a reactor whose reaction to a timer at 0 ms sleeps {duration}, and another reactor whose second reaction to that timer has a deadline of {duration} and a handler"""
  ) { (d: Duration, dl: Duration) =>
    program = Some(() => SameLevelProbe(d, dl))
  }

  Given(
    """a reactor whose reaction to a timer at 0 ms sleeps {duration} with a deadline of {duration} and no handler, and another reactor whose second reaction to that timer has a deadline of {duration} and a handler"""
  ) { (d: Duration, hint: Duration, dl: Duration) =>
    program = Some(() => SameLevelProbe(d, dl, Some(hint)))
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
    program = Some(() => DeadlineUpdateProbe())
  }

  Given(
    """a startup reaction with a deadline of {duration} and a handler sleeps {duration} and checks its deadline {word} the handler"""
  ) { (dl: Duration, d: Duration, how: String) =>
    program = Some(() => CheckDeadlineProbe(Some(dl), d, how == "invoking", loop = false))
  }

  Given("""a startup reaction without a deadline sleeps {duration} and checks its deadline""") {
    (d: Duration) => program = Some(() => CheckDeadlineProbe(None, d, true, loop = false))
  }

  Given(
    """the DeadlineAnytime program: a startup reaction with a deadline of {duration} sleeps {duration} until lf_check_deadline invokes the handler, which schedules an action"""
  ) { (dl: Duration, d: Duration) =>
    program = Some(() => CheckDeadlineProbe(Some(dl), d, true, loop = true))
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
    """for any lag made by an earlier reaction that sleeps, under a virtual clock, the handler runs exactly when the lag is larger than the deadline"""
  ) { () =>
    val cfg = RunConfig(timeout = Some(100.ms))
    val gen = for
      lag <- Gen.choose(0L, 12L)
      d <- Gen.choose(1L, 10L)
      seed <- Gen.long
    yield (lag, d, seed)
    val prop = Prop.forAll(gen) { (lag, d, seed) =>
      val p = DeadlineProbe(Duration.Zero, Some(d.ms -> "handler"), Some(lag.ms), real = false)
      val got = family.runVirtual(p, cfg, seed).result.valuesOf("main.out").map(_._2)
      val want = Vector(if lag > d then "late" else "on time")
      Prop(got == want) :| s"lag $lag ms, deadline $d ms, seed $seed: got $got"
    }
    PropertyCheck.run("DeadlineBoundary", prop, minSuccessfulTests = 100).orThrow
  }
