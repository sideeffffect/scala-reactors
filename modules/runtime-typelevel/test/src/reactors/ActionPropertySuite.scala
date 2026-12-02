package reactors

import reactors.typelevel.Runtime

import cats.effect.IO
import cats.effect.testkit.TestControl
import cats.syntax.all.*
import munit.{CatsEffectSuite, ScalaCheckEffectSuite}
import org.scalacheck.Gen
import org.scalacheck.effect.PropF

import scala.concurrent.duration.FiniteDuration

/** Properties of actions: physical actions fed from outside under a virtual clock, and the
  * `min_spacing` policies of logical actions.
  */
class ActionPropertySuite extends CatsEffectSuite with ScalaCheckEffectSuite:

  override def scalaCheckTestParameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(200)

  /** Inputs without `Shrink`: shrinking an `Int` leaves its generator's range. */
  private final case class Feed(minDelayMs: Long, gapsMs: Vector[Long])

  private val genFeed: Gen[Feed] =
    for
      md <- Gen.choose(0L, 5L)
      n <- Gen.choose(1, 10)
      gaps <- Gen.listOfN(n, Gen.frequency(1 -> Gen.const(0L), 3 -> Gen.choose(1L, 20L)))
    yield Feed(md, gaps.toVector)

  private final class Phys(minDelay: Duration) extends Reactor:
    val a: Action[Int] = actionNamed[Int]("a", true, minDelay, None, Policy.Defer, "Int")
    val out: Output[Int] = outputNamed[Int]("out", "Int")
    reaction(a).effects(out)(out.set(a.get))

  test("physical action: tag = physical time of the call + min delay; same instant piles up"):
    PropF.forAllF(genFeed) { feed =>
      val p = Phys(feed.minDelayMs.ms)
      val cfg = RunConfig(keepalive = true, timeout = Some(1.sec))
      val prog = Runtime.start(p, cfg).use { run =>
        feed.gapsMs.zipWithIndex.traverse_ { (g, i) =>
          IO.sleep(FiniteDuration(g, "ms")) *> run.schedule(p.a, i)
        } *> run.join
      }
      // Expected: event i at time sum(gaps up to i) + min delay; the k-th call at one instant
      // gets microstep k. The start tag (0, 0) has already run, so time 0 starts at microstep 1.
      val times = feed.gapsMs.scanLeft(0L)(_ + _).tail.map(t => (t + feed.minDelayMs) * 1000000L)
      val exp = times.zipWithIndex.map((t, i) =>
        Tag(t, times.take(i).count(_ == t) + (if t == 0 then 1L else 0L)) -> i
      )
      TestControl.executeEmbed(prog).map { r =>
        assertEquals(r.valuesOf("main.out"), exp, feed.toString)
        assertEquals(r.finalTag, Tag(1000000000L, 0))
      }
    }

  private final class SpacedPhys(minDelay: Duration, spacing: Duration, policy: Policy)
      extends Reactor:
    val a: Action[Int] = actionNamed[Int]("a", true, minDelay, Some(spacing), policy, "Int")
    val out: Output[Int] = outputNamed[Int]("out", "Int")
    reaction(a).effects(out)(out.set(a.get))

  private final case class PhysCalls(feed: Feed, spacingMs: Long, policy: Policy)

  private val genPhysCalls: Gen[PhysCalls] =
    for
      f <- genFeed
      s <- Gen.choose(1L, 10L)
      p <- Gen.oneOf(Policy.values.toSeq)
    yield PhysCalls(f, s, p)

  /** Expected events for physical calls, from the `lf_schedule_trigger` rules. `None` when the
    * result depends on a race: `replace`/`update` ask whether the previous event is still queued,
    * and an event due at the instant of the call may or may not have run yet.
    */
  private def physModel(c: PhysCalls): Option[Vector[(Tag, Int)]] =
    val ms = 1000000L
    val calls = c.feed.gapsMs.scanLeft(0L)(_ + _).tail.map(_ * ms)
    val queue = scala.collection.mutable.TreeMap.empty[Tag, Int](using Ordering[Tag])
    var last: Option[Tag] = None
    var racy = false
    calls.zipWithIndex.foreach { (now, i) =>
      var t: Option[Tag] = Some(Tag(now + c.feed.minDelayMs * ms, 0))
      last.foreach { l =>
        val earliest = l.time + c.spacingMs * ms
        val queued = l.time > now
        if earliest > t.get.time then
          if l.time == now && (c.policy == Policy.Replace || c.policy == Policy.Update) then
            racy = true
          c.policy match
            case Policy.Defer   => t = Some(Tag(earliest, 0))
            case Policy.Drop    => t = None
            case Policy.Replace =>
              if queued then
                queue(l) = i
                t = None
              else t = Some(Tag(earliest, 0))
            case Policy.Update => if queued then queue.remove(l)
      }
      t.foreach { t0 =>
        // The start tag (0, 0) has already run; a tag that has run moves to the next free one.
        val t1 = if t0 == Tag(0, 0) then Tag(0, 1) else t0
        val t2 = Iterator.iterate(t1)(_.nextMicrostep).find(!queue.contains(_)).get
        last = Some(t2)
        queue(t2) = i
      }
    }
    Option.when(!racy)(queue.toVector)

  test("physical action with min spacing follows the lf_schedule_trigger rules"):
    PropF.forAllF(genPhysCalls) { c =>
      val p = SpacedPhys(c.feed.minDelayMs.ms, c.spacingMs.ms, c.policy)
      val cfg = RunConfig(keepalive = true, timeout = Some(1.sec))
      val prog = Runtime.start(p, cfg).use { run =>
        c.feed.gapsMs.zipWithIndex.traverse_ { (g, i) =>
          IO.sleep(FiniteDuration(g, "ms")) *> run.schedule(p.a, i)
        } *> run.join
      }
      physModel(c) match
        case None      => IO.unit
        case Some(exp) =>
          TestControl
            .executeEmbed(prog)
            .map(r => assertEquals(r.valuesOf("main.out"), exp, c.toString))
    }

  /** Calls `schedule(i, extras(i))` for every `i` at startup. */
  private final class Spaced(spacing: Duration, policy: Policy, extras: Vector[Long])
      extends Reactor:
    val a: Action[Int] = actionNamed[Int]("a", false, Duration.Zero, Some(spacing), policy, "Int")
    val out: Output[Int] = outputNamed[Int]("out", "Int")
    reaction(startup).effects(a)(extras.zipWithIndex.foreach((e, i) => a.schedule(i, e.ms)))
    reaction(a).effects(out)(out.set(a.get))

  private final case class Calls(spacingMs: Long, policy: Policy, extrasMs: Vector[Long])

  private val genCalls: Gen[Calls] =
    for
      s <- Gen.frequency(1 -> Gen.const(0L), 3 -> Gen.choose(1L, 10L))
      p <- Gen.oneOf(Policy.values.toSeq)
      n <- Gen.choose(1, 8)
      es <- Gen.listOfN(n, Gen.choose(0L, 50L))
    yield Calls(s, p, es.toVector)

  /** Expected events for calls made at tag (0, 0) on an action with min delay 0: Lohstroh's thesis,
    * Algorithm 2 (wiki: Action Collision Semantics), plus `update`. A spacing of 0 still forbids
    * the tag of the last event. Collisions pile up, as without min spacing.
    */
  private def model(c: Calls): Vector[(Tag, Int)] =
    val current = Tag(0, 0)
    val queue = scala.collection.mutable.TreeMap.empty[Tag, Int](using Ordering[Tag])
    var last: Option[Tag] = None
    c.extrasMs.zipWithIndex.foreach { (e, i) =>
      var t: Option[Tag] = Some(current.delay(e.ms))
      last.foreach { l =>
        val earliest = l.time + c.spacingMs * 1000000L
        if earliest > t.get.time || (earliest == t.get.time && c.spacingMs == 0) then
          c.policy match
            case Policy.Defer   => t = Some(Tag(earliest, 0))
            case Policy.Drop    => t = None
            case Policy.Replace =>
              if queue.contains(l) then
                queue(l) = i
                t = None
              else t = Some(Tag(earliest, 0))
            case Policy.Update => queue.remove(l)
      }
      t.foreach { t0 =>
        val t1 = Iterator.iterate(t0)(_.nextMicrostep).find(!queue.contains(_)).get
        last = Some(t1)
        queue(t1) = i
      }
    }
    queue.toVector

  test("min spacing policies follow the lf_schedule_trigger rules"):
    PropF.forAllF(genCalls) { c =>
      val fast = RunConfig(fast = true, timeout = Some(1.sec))
      Runtime.run(Spaced(c.spacingMs.ms, c.policy, c.extrasMs), fast).map { r =>
        val got = r.valuesOf("main.out").map((t, v) => t -> v.asInstanceOf[Int])
        assertEquals(got, model(c), c.toString)
        if c.policy == Policy.Defer then assertEquals(got.size, c.extrasMs.size)
      }
    }

  /** The cases of the cross-runtime experiment (wiki: Action Collision Semantics). Two calls of one
    * action that compute the same tag must not lose an event under `defer`.
    */
  test("same-tag collisions follow the thesis algorithm"):
    val c2 = Vector(100L, 100L)
    val z2 = Vector(0L, 0L)
    val ms = 1000000L
    val zero = Duration.Zero
    val cases = List(
      (zero, Policy.Defer, c2, Vector(Tag(100 * ms, 0) -> 0, Tag(100 * ms, 1) -> 1)),
      (zero, Policy.Drop, c2, Vector(Tag(100 * ms, 0) -> 0)),
      (zero, Policy.Replace, c2, Vector(Tag(100 * ms, 0) -> 1)),
      (10.ms, Policy.Defer, c2, Vector(Tag(100 * ms, 0) -> 0, Tag(110 * ms, 0) -> 1)),
      (zero, Policy.Defer, z2, Vector(Tag(0, 1) -> 0, Tag(0, 2) -> 1)),
      (
        10.ms,
        Policy.Update,
        Vector(20L, 50L, 20L),
        Vector(Tag(20 * ms, 0) -> 0, Tag(20 * ms, 1) -> 2)
      )
    )
    val fast = RunConfig(fast = true, timeout = Some(1.sec))
    cases.traverse_ { (s, p, es, exp) =>
      Runtime.run(Spaced(s, p, es), fast).map { r =>
        val got = r.valuesOf("main.out").map((t, v) => t -> v.asInstanceOf[Int])
        assertEquals(got, exp, s"$s $p $es")
      }
    }
