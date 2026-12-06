package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.RandomNetworks.{*, given}
import reactors.features.Steps

/** A reaction to a timer at `offset` that writes "on time" to `out`. `deadline`: its deadline and
  * kind ("handler": the handler writes "late"; "hint": no handler). `slow`: an earlier reaction to
  * the same timer that sleeps this long on the real clock first.
  */
final class DeadlineProbe(
    offset: Duration,
    deadline: Option[(Duration, String)],
    slow: Option[Duration]
) extends Reactor:
  val out: Output[String] = outputNamed[String]("out", "String")
  val t: Timer = timerNamed("t", offset, None)
  slow.foreach(d => reaction(t).named("slow")(Thread.sleep(d.toNanos / 1000000L)))
  private val r = reaction(t).effects(out).named("r")(out.set("on time"))
  deadline.foreach {
    case (d, "handler") => r.deadline(d)(out.set("late"))
    case (d, "hint")    => r.deadlineHint(d)
    case (_, k)         => sys.error(s"unknown deadline kind $k")
  }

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
  private var infA = Option.empty[Duration]
  private var infB = Option.empty[Duration]
  private var infDelay = Option.empty[Duration]

  private def useDeadline(): Unit =
    val p = (dlOffset, dl, dlSlow)
    program = Some(() => DeadlineProbe(p._1, p._2, p._3))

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

  Then("""the reaction with the deadline writes {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.out").map(_._2), Vector(s), "what the reaction wrote")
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
    val prop = Prop.forAll(genNet(maxNodes = 5), Gen.choose(0L, 5L), Gen.long) { (spec, d, seed) =>
      val plain = family.runSync(RNet(spec), RunConfig(fast = true, timeout = Some(timeout)))
      val rt = family
        .runVirtual(RNet(spec, deadline = Some(d.ms)), RunConfig(timeout = Some(timeout)), seed)
        .result
      Prop(!rt.trace.exists(_.writes.exists(_._2 == RNode.Late))) :| s"a handler ran: $spec" &&
      Prop(rt.trace == plain.trace) :| s"trace with deadline $d ms, seed $seed: $spec"
    }
    PropertyCheck.run("NeverLateWithoutLag", prop, minSuccessfulTests = 150).orThrow
  }
