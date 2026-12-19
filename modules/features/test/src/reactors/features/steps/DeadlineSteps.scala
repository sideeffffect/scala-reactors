package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.RandomNetworks.{*, given}
import reactors.features.Steps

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

  Given("""before it, a reaction to the same timer sleeps {duration}""") { (d: Duration) =>
    dlSlow = Some(d)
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
    val asm = Assembly.of(mainReactor())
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
      val plain = family.runSync(net(spec), RunConfig(fast = true, timeout = Some(timeout)))
      val rt = family
        .runVirtual(net(spec, deadline = Some(d.ms)), RunConfig(timeout = Some(timeout)), seed)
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
      val plain = family.runSync(net(spec), cfg)
      val prio = family.runSync(net(spec, hints = hints), cfg)
      val asm = Assembly.of(net(spec, hints = hints))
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
      val p = DeadlineProbe(Duration.Zero, Some(d.ms -> "handler"), Some(lag.ms))
      val got = family.runVirtual(p, cfg, seed).result.valuesOf("main.out").map(_._2)
      val want = Vector(if lag > d then "late" else "on time")
      Prop(got == want) :| s"lag $lag ms, deadline $d ms, seed $seed: got $got"
    }
    PropertyCheck.run("DeadlineBoundary", prop, minSuccessfulTests = 100).orThrow
  }
