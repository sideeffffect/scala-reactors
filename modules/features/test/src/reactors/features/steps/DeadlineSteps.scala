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

/** Reactor `a` has a reaction to the timer that sleeps `d` (level 0). Reactor `b` has a no-op
  * reaction to the timer (level 0) and then one with a deadline (level 1) that writes "on time" or,
  * in its handler, "late" to `b.out`.
  */
final class SameLevelProbe(d: Duration, deadline: Duration) extends Reactor:
  final class A extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, None)
    reaction(t).named("slow")(sleep(d))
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
