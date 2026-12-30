package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.RandomNetworks.{*, given}
import reactors.features.Steps

/* Stays on the old API, without capture checking: a bank parent (S2-11 in
 * `wiki/scala/capture-checking-compiler-issues.md`). */
/** LF test DeadlineWithBanks.lf: a bank `rp` of 4 reactors, each with `timer t(0, 100 ms)` and a
  * reaction that sends to its own sink: `rp.out -> s1.in, s2.in, s3.in, s4.in`, with sink deadlines
  * 14, 12, 11 and 13 ms. The members inherit the deadlines of their sinks, so they run in the order
  * 2, 1, 3, 0 (the LF test shows it with a C global counter; here the trace shows it).
  */
final class DeadlineBanksProbe extends Stateless:
  final class Member(idx: Int) extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s, out := idx)).named("r")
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

/** Steps of `features/009-deadlines`. */
trait DeadlineSteps extends VirtualClockSteps:

  private var dlOffset = Duration.Zero
  private var dl = Option.empty[(Duration, String)]
  private var dlSlow = Option.empty[Duration]
  private var infA = Option.empty[Duration]
  private var infB = Option.empty[Duration]
  private var infDelay = Option.empty[Duration]

  private def useDeadline(): Unit =
    val p = (dlOffset, dl, dlSlow.nonEmpty)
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

  Given("""before it, a reaction to the same timer takes {duration}""") { (d: Duration) =>
    dlSlow = Some(d)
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

  /** Per tag at which they ran, the reactions of `names` (relative to `main`) in trace order. With
    * one worker the trace lists the reactions of a tag in the order they ran.
    */
  private def runOrder(names: Vector[String]): Vector[Vector[String]] =
    val fqns = names.map("main." + _)
    run.trace
      .filter(e => fqns.contains(e.reaction))
      .groupBy(_.tag)
      .toVector
      .sortBy(_._1)
      .map((_, es) => es.map(_.reaction.stripPrefix("main.")))
      .filter(_.size == names.size)

  Then("""at each of the {int} tags, {string} runs before {string}""") {
    (k: Int, first: String, second: String) =>
      Steps.equal(runOrder(Vector(first, second)), Vector.fill(k)(Vector(first, second)), "order")
  }

  Then("""at the one tag, {string} runs before {string}""") { (first: String, second: String) =>
    Steps.equal(runOrder(Vector(first, second)), Vector(Vector(first, second)), "order")
  }

  Then("""at each of the {int} tags, the bank members run in the order {string}""") {
    (k: Int, order: String) =>
      val names = order.split(", ").toVector.map(i => s"rp[$i].r")
      Steps.equal(runOrder(names.sorted), Vector.fill(k)(names), "order of rp[0..3].r")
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
      val p = DeadlineProbe(Duration.Zero, Some(d.ms -> "handler"), slow = true)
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
