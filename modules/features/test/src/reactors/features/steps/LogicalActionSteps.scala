package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.features.{Steps, World}

import scala.collection.mutable

/** A main reactor with one logical action `a` of payload `Int`. Its reaction to `a` writes the
  * payload to `out`. Calls: at startup with `extras` (payload = index); at the first `ticks` events
  * of a timer with `period` (payload = event index); from the reaction to `a`, with
  * `echo = Some(d, n)`, once more with extra delay `d` until `n` events have run (payload + 1).
  */
final class LogicalProbe(
    minDelay: Duration,
    spacing: Option[Duration],
    policy: Policy,
    extras: Vector[Duration],
    tick: Option[(Duration, Int)],
    echo: Option[(Duration, Int)]
) extends Reactor:
  val a: Action[Int] = actionNamed[Int]("a", false, minDelay, spacing, policy, "Int")
  val out: Output[Int] = outputNamed[Int]("out", "Int")
  reaction(startup).effects(a)(extras.zipWithIndex.foreach((e, i) => a.schedule(i, e)))
  tick.foreach { (period, count) =>
    val t = timerNamed("tick", Duration.Zero, Some(period))
    val n = stateNamed[Int]("n", () => 0, false, "Int", "0")
    reaction(t).effects(a) {
      if n.get < count then a.schedule(n.get)
      n.update(_ + 1)
    }
  }
  reaction(a).effects(a, out) {
    out.set(a.get)
    echo.foreach((d, n) => if a.get + 1 < n then a.schedule(a.get + 1, d))
  }

/** LF `reaction(startup, a) -> a, out`: counts its runs and schedules `a` with delay 0 until it ran
  * `n` times.
  */
final class ZeroDelayLoop(n: Int) extends Reactor:
  val out: Output[Int] = outputNamed[Int]("out", "Int")
  val a: Action[Int] = actionNamed[Int]("a", false, Duration.Zero, None, Policy.Defer, "Int")
  val count: State[Int] = stateNamed[Int]("count", () => 0, false, "Int", "0")
  reaction(startup, a).effects(a, out) {
    count.update(_ + 1)
    out.set(count.get)
    if count.get < n then a.schedule(count.get)
  }

/** `logical action a(0, 0, "defer")` and `logical action b`. Startup schedules `a`; the reaction to
  * `a` writes the payload to `out` and, at its first event, schedules `b`; the reaction to `b`
  * schedules `b` again until it ran `hops` times, then `a` with payload 1. All delays are 0.
  */
final class DeferBehindProbe(hops: Int) extends Reactor:
  val a: Action[Int] =
    actionNamed[Int]("a", false, Duration.Zero, Some(Duration.Zero), Policy.Defer, "Int")
  val b: Action[Int] = actionNamed[Int]("b", false, Duration.Zero, None, Policy.Defer, "Int")
  val n: State[Int] = stateNamed[Int]("n", () => 0, false, "Int", "0")
  val out: Output[Int] = outputNamed[Int]("out", "Int")
  reaction(startup).effects(a)(a.schedule(0))
  reaction(a).effects(b, out) {
    out.set(a.get)
    if a.get == 0 then b.schedule(0)
  }
  reaction(b).effects(a, b) {
    n.update(_ + 1)
    if n.get < hops then b.schedule(0) else a.schedule(1)
  }

/** Port of LF `C/ActionIsPresent.lf`: `reaction(startup, a) -> a`. If `a` is absent it schedules
  * `a` with offset 1 ns; it writes `"absent at <tag>"` or `"present at <tag>"`.
  */
final class ActionPresenceProbe extends Reactor:
  val a: Action[Int] = actionNamed[Int]("a", false, Duration.Zero, None, Policy.Defer, "Int")
  val out: Output[String] = outputNamed[String]("out", "String")
  reaction(startup, a).effects(a, out) {
    if a.isPresent then out.set(s"present at $elapsedTag")
    else
      out.set(s"absent at $elapsedTag")
      a.schedule(0, Duration.nanos(1))
  }

/** A logical action with a `String` payload; the reaction to it writes what it reads. */
final class PayloadProbe(payload: String, extra: Duration) extends Reactor:
  val a: Action[String] =
    actionNamed[String]("a", false, Duration.Zero, None, Policy.Defer, "String")
  val out: Output[String] = outputNamed[String]("out", "String")
  reaction(startup).effects(a)(a.schedule(payload, extra))
  reaction(a).effects(out)(out.set(s"read ${a.get} at ${elapsedTag}"))

object LogicalActionSteps:
  private val Event = """(\d+)@\((\d+ \w+), (\d+)\)""".r

  /** `"0@(100 ms, 0), 1@(100 ms, 1)"` as (tag, payload) pairs. */
  def events(s: String): Vector[(Tag, Int)] =
    if s.trim == "nothing" then Vector.empty
    else
      Event
        .findAllMatchIn(s)
        .map(m => Tag(Steps.duration(m.group(2)).toNanos, m.group(3).toLong) -> m.group(1).toInt)
        .toVector

  def policy(s: String): Policy =
    Policy.values.find(_.toString.equalsIgnoreCase(s)).getOrElse(sys.error(s"no policy $s"))

  /** Calls at tag (0, 0) on an action with min delay 0. */
  final case class Calls(spacing: Option[Long], policy: Policy, extrasMs: Vector[Long])

  val genCalls: Gen[Calls] =
    for
      s <- Gen.frequency(
        1 -> Gen.const(None),
        1 -> Gen.const(Some(0L)),
        4 -> Gen.choose(1L, 10L).map(Some(_))
      )
      p <- Gen.oneOf(Policy.values.toSeq)
      n <- Gen.choose(1, 8)
      es <- Gen.listOfN(n, Gen.choose(0L, 50L))
    yield Calls(s, p, es.toVector)

  /** Calls that once made the model disagree with the engine (a deferred event with min_spacing 0
    * went to (L.time, 0) instead of L + (0, 1)), and `update` against the event before L (case F; a
    * chain of removals). The property checks them first.
    */
  val edgeCalls: Vector[Calls] = Vector(
    Calls(Some(0L), Policy.Defer, Vector(0L, 0L)),
    Calls(Some(0L), Policy.Defer, Vector(0L, 0L, 0L)),
    Calls(Some(0L), Policy.Replace, Vector(0L, 0L)),
    Calls(Some(10L), Policy.Update, Vector(20L, 50L, 20L)),
    Calls(Some(0L), Policy.Update, Vector(0L, 0L, 0L))
  )

  /** The expected events: Lohstroh's thesis, Algorithm 2, plus `update` (removes a queued L, then
    * defers against the event before L). A deferred event moves to max(L + (s, 0), L + (0, 1)); a
    * tag at or before the current tag moves to its next microstep; without min_spacing and after
    * every policy, a collision piles up (next free microstep).
    */
  def model(c: Calls): Vector[(Tag, Int)] =
    val current = Tag(0, 0)
    val queue = mutable.TreeMap.empty[Tag, Int](using Ordering[Tag])
    var last: Option[Tag] = None
    var prior: Option[Tag] = None
    c.extrasMs.zipWithIndex.foreach { (e, i) =>
      var t: Option[Tag] = Some(current.delay(e.ms))
      for l <- last; s <- c.spacing do
        def tooClose(x: Tag) =
          val earliest = x.time + s * 1000000L
          earliest > t.get.time || (earliest == t.get.time && s == 0)
        def deferred(x: Tag) = Ordering[Tag].max(Tag(x.time + s * 1000000L, 0), x.nextMicrostep)
        if tooClose(l) then
          c.policy match
            case Policy.Defer   => t = Some(deferred(l))
            case Policy.Drop    => t = None
            case Policy.Replace =>
              if queue.contains(l) then
                queue(l) = i
                t = None
              else t = Some(deferred(l))
            case Policy.Update =>
              if queue.contains(l) then
                queue.remove(l)
                last = prior
                prior.filter(tooClose).foreach(p => t = Some(deferred(p)))
              else t = Some(deferred(l))
      t.foreach { t0 =>
        val settled = if Ordering[Tag].lteq(t0, current) then current.nextMicrostep else t0
        val t1 = Iterator.iterate(settled)(_.nextMicrostep).find(!queue.contains(_)).get
        prior = last
        last = Some(t1)
        queue(t1) = i
      }
    }
    queue.toVector

/** Steps of `features/006-logical-actions`. */
trait LogicalActionSteps extends World:
  import LogicalActionSteps.*

  private var minDelay = Duration.Zero
  private var spacing = Option.empty[Duration]
  private var policy: Policy = Policy.Defer
  private var extras = Vector.empty[Duration]
  private var tick = Option.empty[(Duration, Int)]
  private var echo = Option.empty[(Duration, Int)]

  private def useProbe(): Unit =
    val p = (minDelay, spacing, policy, extras, tick, echo)
    program = Some(() => LogicalProbe(p._1, p._2, p._3, p._4, p._5, p._6))

  Given("""a logical action with min delay {duration}""") { (d: Duration) =>
    minDelay = d
    useProbe()
  }

  Given(
    """a logical action with min delay {duration}, min spacing {duration} and policy {word}"""
  ) { (d: Duration, s: Duration, p: String) =>
    minDelay = d
    spacing = Some(s)
    policy = LogicalActionSteps.policy(p)
    useProbe()
  }

  Given("""at startup a reaction schedules the logical action with extra delays {durations}""") {
    (ds: Vector[Duration]) =>
      extras = ds
      useProbe()
  }

  Given(
    """at startup a reaction schedules the logical action with an extra delay of minus {duration}"""
  ) { (d: Duration) =>
    extras = Vector(Duration.Zero - d)
    useProbe()
  }

  Given(
    """a timer with period {duration} schedules the logical action at its first {int} events"""
  ) { (p: Duration, n: Int) =>
    tick = Some(p -> n)
    useProbe()
  }

  Given(
    """each event of the logical action schedules it again with extra delay {duration}, until {int} events ran"""
  ) { (d: Duration, n: Int) =>
    echo = Some(d -> n)
    useProbe()
  }

  Given(
    """a reaction to startup and to a logical action that schedules the action with delay 0 until it ran {int} times"""
  ) { (n: Int) =>
    program = Some(() => ZeroDelayLoop(n))
  }

  Given(
    """at startup a reaction schedules a logical action with payload {string} and extra delay {duration}"""
  ) { (v: String, d: Duration) =>
    program = Some(() => PayloadProbe(v, d))
  }

  Given(
    """a logical action with min spacing 0 ms and policy defer that another action schedules again after {int} microsteps"""
  ) { (hops: Int) =>
    program = Some(() => DeferBehindProbe(hops))
  }

  Given(
    """a reaction to startup and to a logical action that schedules the action 1 ns later if it is absent"""
  ) { () =>
    program = Some(() => ActionPresenceProbe())
  }

  Then("""the reaction to startup and to the action logs {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.out").map(_._2).mkString("; "), s, "presence of the action")
  }

  Then("""^the logical action delivers (.+)$""") { (s: String) =>
    Steps.equal(run.valuesOf("main.out"), events(s), "payload@tag of the logical action")
  }

  Then("""the looping reaction runs at time 0 with the microsteps {string}""") { (ms: String) =>
    val tags = run.valuesOf("main.out").map(_._1)
    Steps.equal(tags, ms.split(", ").toVector.map(m => Tag(0, m.toLong)), "tags of the loop")
  }

  Then("""the reaction to the logical action reads {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.out").map(_._2), Vector(s), "what the reaction read")
  }

  Then("""for any min spacing, policy and extra delays, the events follow the thesis algorithm""") {
    () =>
      val fast = RunConfig(fast = true, timeout = Some(1.sec))
      def check(c: Calls): Prop =
        val probe = LogicalProbe(
          Duration.Zero,
          c.spacing.map(_.ms),
          c.policy,
          c.extrasMs.map(_.ms),
          None,
          None
        )
        val got =
          family.runSync(probe, fast).valuesOf("main.out").map((t, v) => t -> v.asInstanceOf[Int])
        val tags = got.map(_._1)
        val spaced = c.spacing.forall(s =>
          tags
            .zip(tags.drop(1))
            .forall((a, b) =>
              if s == 0 then Ordering[Tag].lt(a, b) else b.time - a.time >= s * 1000000L
            )
        )
        val kept = !(c.spacing.isEmpty || c.policy == Policy.Defer) || got.size == c.extrasMs.size
        Prop(got == model(c)) :| s"model: $c got $got" &&
        Prop(tags.distinct == tags) :| "OneEventPerTag" && Prop(kept) :| "NoEventLost" &&
        Prop(spaced) :| "SpacingHolds"
      val edges = Prop.all(edgeCalls.map(check)*)
      PropertyCheck.run("LogicalActionEdges", edges, minSuccessfulTests = 1).orThrow
      PropertyCheck
        .run("LogicalActionSchedule", Prop.forAll(genCalls)(check), minSuccessfulTests = 200)
        .orThrow
  }
