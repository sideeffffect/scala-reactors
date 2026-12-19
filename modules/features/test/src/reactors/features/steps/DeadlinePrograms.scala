package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

/** A reaction to a timer at `offset` that writes "on time" to `out`. `deadline`: its deadline and
  * kind ("handler": the handler writes "late"; "hint": no handler). `slow`: an earlier reaction to
  * the same timer that sleeps this long first (LF `lf_sleep`: real time on a real clock, exact
  * under a virtual clock).
  */
final class DeadlineProbe(
    offset: Duration,
    deadline: Option[(Duration, String)],
    slow: Option[Duration]
) extends Reactor:
  val out: Output[String]^ = outputNamed[String]("out", "String")
  val t: Timer^ = timerNamed("t", offset, None)
  if slow.isDefined then
    val d = slow.get
    reaction(t).named("slow").withPhysicalTime(sleep(d))
  private val r = reaction(t).effects(out).named("r")(out.set("on time"))
  deadline match
    case Some((d, "handler")) =>
      r.deadline(d)(out.set("late"))
      ()
    case Some((d, "hint")) =>
      r.deadlineHint(d)
      ()
    case Some((_, k)) => sys.error(s"unknown deadline kind $k")
    case None         => ()

/** Reactor `a` has a reaction to the timer that sleeps `d` (level 0), with deadline hint
  * `slowHint`. Reactor `b` has a no-op reaction to the timer (level 0) and then one with a deadline
  * (level 1) that writes "on time" or, in its handler, "late" to `b.out`. Deadline priority runs
  * `b` first unless the hint is shorter than `deadline`.
  */
final class SameLevelProbe(d: Duration, deadline: Duration, slowHint: Option[Duration] = None)
    extends Reactor:
  final class A extends Reactor:
    val t: Timer^ = timerNamed("t", Duration.Zero, None)
    private val slow = reaction(t).named("slow").withPhysicalTime(sleep(d))
    if slowHint.isDefined then
      slow.deadlineHint(slowHint.get)
      ()
  final class B extends Reactor:
    val t: Timer^ = timerNamed("t", Duration.Zero, None)
    val out: Output[String]^ = outputNamed[String]("out", "String")
    reaction(t).named("first")(())
    reaction(t).effects(out).named("r")(out.set("on time")).deadline(deadline)(out.set("late"))
  val a: A^ = childNamed("a", A())
  val b: B^ = childNamed("b", B())

/** LF test DeadlineZero.lf: a generator `timer t(0, 100 ms)` sends to a detector whose reaction has
  * `deadline(0)`. The body writes "on time", the handler "late".
  */
final class DeadlineZeroProbe extends Reactor:
  final class Generator extends Reactor:
    val t: Timer^ = timerNamed("t", Duration.Zero, Some(100.ms))
    val pulse: Output[Int]^ = outputNamed[Int]("pulse", "Int")
    reaction(t).effects(pulse)(pulse.set(0))
  final class Detector extends Reactor:
    val trigger: Input[Int]^ = inputNamed[Int]("trigger", "Int")
    val out: Output[String]^ = outputNamed[String]("out", "String")
    reaction(trigger).effects(out)(out.set("on time")).deadline(Duration.Zero)(out.set("late"))
  val g: Generator^ = childNamed("g", Generator())
  val d: Detector^ = childNamed("d", Detector())
  connect(g.pulse, d.trigger)

/** LF test DeadlineUpdateDecrease.lf: a reaction to `timer t(0, 50 ms)` with `deadline(100 ms)`. At
  * its first run it updates its deadline to 50 ms, sleeps 60 ms and checks the deadline (the
  * handler runs inside the body); the handler sleeps 60 ms. At 50 ms the reaction starts 70 ms
  * late: only the updated deadline makes it miss. `shutdown` writes the log to `log`.
  */
final class DeadlineUpdateProbe extends Reactor:
  val out: Output[String]^ = outputNamed[String]("log", "String")
  private val log =
    stateNamed[Vector[String]]("log", () => Vector.empty, false, "Vector[String]", "Vector.empty")
  private val decreased = stateNamed[Boolean]("decreased", () => false, false, "Boolean", "false")
  val t: Timer^ = timerNamed("t", Duration.Zero, Some(50.ms))
  reaction(t)
    .named("r")
    .writes(log, decreased)
    .withPhysicalTime {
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
  reaction(shutdown).effects(out).reads(log)(out.set(log.get.mkString(", ")))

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
  val out: Output[String]^ = outputNamed[String]("log", "String")
  private val log =
    stateNamed[Vector[String]]("log", () => Vector.empty, false, "Vector[String]", "Vector.empty")
  val a: LogicalAction[Int]^ = logicalActionNamed[Int]("a", Duration.Zero, None, Policy.Defer, "Int")
  private val r = reaction(startup)
    .effects(a)
    .named("r")
    .writes(log)
    .withPhysicalTime {
      if loop then while !checkDeadline(invoke) do sleep(d)
      else
        sleep(d)
        val late = checkDeadline(invoke)
        log.update(_ :+ s"check $late")
    }
  if deadline.isDefined then
    r.deadline(deadline.get) {
      log.update(_ :+ "handler")
      a.schedule(42)
    }
    ()
  reaction(a).writes(log)(log.update(_ :+ a.get.toString))
  reaction(shutdown).effects(out).reads(log)(out.set(log.get.mkString(", ")))

/** Reaction `a` of `src` sends to reaction `b` of `dst` (with an optional `after` delay). Each may
  * have a deadline hint.
  */
final class InferenceProbe(a: Option[Duration], b: Option[Duration], delay: Option[Duration])
    extends Reactor:
  final class Src extends Reactor:
    val out: Output[Int]^ = outputNamed[Int]("out", "Int")
    private val r = reaction(startup).effects(out).named("a")(out.set(1))
    if a.isDefined then
      r.deadlineHint(a.get)
      ()
  final class Dst extends Reactor:
    val in: Input[Int]^ = inputNamed[Int]("in", "Int")
    private val r = reaction(in).named("b")(())
    if b.isDefined then
      r.deadlineHint(b.get)
      ()
  val src: Src^ = childNamed("src", Src())
  val dst: Dst^ = childNamed("dst", Dst())
  delay match
    case Some(d) => connect(src.out, dst.in, d)
    case None    => connect(src.out, dst.in)
