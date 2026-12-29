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
  type S <: Rec { val n: Int; def withN(v: Int): S }
  def initial: S = Rec.of[S](n = 0)
  val a: Action[Int] = LogicalAction[Int](minDelay, spacing, policy)
  val out: Output[Int] = Output[Int]
  private val ticker: Option[(Timer, Int)] =
    tick.map((period, count) => Timer.named("tick", Duration.Zero, Some(period)) -> count)
  override def actions = Vector(a)
  override def outputs = Vector(out)
  override def timers = ticker.map(_._1).toVector
  override def reactions =
    val onStartup = Reaction[S](on = Vector(startup), effects = Vector(a))((s, _) =>
      (s, Effects.all(extras.zipWithIndex.map((e, i) => a.scheduled(i, e))))
    )
    val onTick = ticker.map { (t, count) =>
      Reaction[S](on = Vector(t), effects = Vector(a))((s, _) =>
        (s.withN(s.n + 1), Effects.when(s.n < count)(a.scheduled(s.n)))
      )
    }
    val onA = Reaction[S](on = Vector(a), effects = Vector(a, out)) { (s, v) =>
      val x = v.get(a)
      val again = echo.fold(Effects.none)((d, n) => Effects.when(x + 1 < n)(a.scheduled(x + 1, d)))
      (s, (out := x) ++ again)
    }
    (onStartup +: onTick.toVector) :+ onA

/** LF `reaction(startup, a) -> a, out`: counts its runs and schedules `a` with delay 0 until it ran
  * `n` times.
  */
final class ZeroDelayLoop(n: Int) extends Reactor:
  type S <: Rec { val count: Int; def withCount(v: Int): S }
  def initial: S = Rec.of[S](count = 0)
  val out: Output[Int] = Output[Int]
  val a: Action[Int] = LogicalAction[Int]()
  override def outputs = Vector(out)
  override def actions = Vector(a)
  override def reactions = Vector(
    Reaction[S](on = Vector(startup, a), effects = Vector(a, out)) { (s, _) =>
      val c = s.count + 1
      (s.withCount(c), (out := c) ++ Effects.when(c < n)(a.scheduled(c)))
    }
  )

/** `logical action a(0, 0, "defer")` and `logical action b`. Startup schedules `a`; the reaction to
  * `a` writes the payload to `out` and, at its first event, schedules `b`; the reaction to `b`
  * schedules `b` again until it ran `hops` times, then `a` with payload 1. All delays are 0.
  */
final class DeferBehindProbe(hops: Int) extends Reactor:
  type S <: Rec { val n: Int; def withN(v: Int): S }
  def initial: S = Rec.of[S](n = 0)
  val a: Action[Int] = LogicalAction[Int](minSpacing = Some(Duration.Zero))
  val b: Action[Int] = LogicalAction[Int]()
  val out: Output[Int] = Output[Int]
  override def actions = Vector(a, b)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(startup), effects = Vector(a))((s, _) => (s, a.scheduled(0))),
    Reaction[S](on = Vector(a), effects = Vector(b, out)) { (s, v) =>
      val x = v.get(a)
      (s, (out := x) ++ Effects.when(x == 0)(b.scheduled(0)))
    },
    Reaction[S](on = Vector(b), effects = Vector(a, b)) { (s, _) =>
      val n = s.n + 1
      (s.withN(n), if n < hops then b.scheduled(0) else a.scheduled(1))
    }
  )

/** Port of LF `C/ActionIsPresent.lf`: `reaction(startup, a) -> a`. If `a` is absent it schedules
  * `a` with offset 1 ns; it writes `"absent at <tag>"` or `"present at <tag>"`.
  */
final class ActionPresenceProbe extends Stateless:
  val a: Action[Int] = LogicalAction[Int]()
  val out: Output[String] = Output[String]
  override def actions = Vector(a)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(startup, a), effects = Vector(a, out)) { (s, v) =>
      if v.present(a) then (s, out := s"present at ${v.elapsedTag}")
      else (s, (out := s"absent at ${v.elapsedTag}") ++ a.scheduled(0, Duration.nanos(1)))
    }
  )

/** A logical action with a `String` payload; the reaction to it writes what it reads. */
final class PayloadProbe(payload: String, extra: Duration) extends Stateless:
  val a: Action[String] = LogicalAction[String]()
  val out: Output[String] = Output[String]
  override def actions = Vector(a)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(startup), effects = Vector(a))((s, _) =>
      (s, a.scheduled(payload, extra))
    ),
    Reaction[S](on = Vector(a), effects = Vector(out))((s, v) =>
      (s, out := s"read ${v.get(a)} at ${v.elapsedTag}")
    )
  )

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
