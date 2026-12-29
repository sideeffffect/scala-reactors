package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.features.{Outside, Steps}

import scala.collection.mutable

/** A main reactor with a physical action `a` (payload `Int`) and a logical action `l`. The reaction
  * to `a` writes the payload to `out`. With `atStartup = Some(v)`, a startup reaction `schedule`
  * schedules `a` with payload v (at the physical time when its body returns); with `second`, a
  * second startup reaction `rest` follows it (for a body cost after the call). Each run of the
  * reaction to `a` releases `handled` (a test device for a driver thread that must not outrun the
  * loop).
  */
final class PhysicalProbe(
    minDelay: Duration,
    spacing: Option[Duration],
    policy: Policy,
    atStartup: Option[Int],
    second: Boolean = false
) extends Stateless:
  val a: Action[Int] = Action.named[Int]("a", true, minDelay, spacing, policy, "Int")
  val l: Action[Int] = Action.named[Int]("l", false, Duration.Zero, None, Policy.Defer, "Int")
  val out = Output[Int]
  val handled: java.util.concurrent.Semaphore = java.util.concurrent.Semaphore(0)
  override def actions = Vector(a, l)
  override def outputs = Vector(out)
  override def reactions =
    atStartup.toVector.flatMap { v =>
      Vector(
        Reaction[S](on = Vector(startup), effects = Vector(a))((s, _) => (s, a.scheduled(v)))
          .named("schedule")
      ) ++ Vector(
        Reaction[S](on = Vector(startup))((s, _) => (s, Effects.none)).named("rest")
      ).filter(_ => second)
    } ++ Vector(
      Reaction[S](on = Vector(a), effects = Vector(out)) { (s, v) =>
        handled.release()
        (s, out := v.get(a))
      },
      Reaction[S](on = Vector(l))((s, _) => (s, Effects.none))
    )

object PhysicalActionSteps:

  /** Inputs without `Shrink`: shrinking leaves the generators' ranges. */
  final case class Feed(minDelayMs: Long, gapsMs: Vector[Long], seed: Long)

  val genFeed: Gen[Feed] =
    for
      md <- Gen.choose(0L, 5L)
      n <- Gen.choose(1, 10)
      gaps <- Gen.listOfN(n, Gen.frequency(1 -> Gen.const(0L), 3 -> Gen.choose(1L, 20L)))
      seed <- Gen.long
    yield Feed(md, gaps.toVector, seed)

  final case class PhysCalls(feed: Feed, spacingMs: Long, policy: Policy)

  val genPhysCalls: Gen[PhysCalls] =
    for
      f <- genFeed
      s <- Gen.choose(1L, 10L)
      p <- Gen.oneOf(Policy.values.toSeq)
    yield PhysCalls(f, s, p)

  /** The outside world of a feed: wait each gap, then schedule `a` with the call index. */
  def script(p: PhysicalProbe, gapsMs: Vector[Long]): Vector[Outside] =
    gapsMs.zipWithIndex.flatMap((g, i) => Vector(Outside.Sleep(g.ms), Outside.Schedule(p.a, i)))

  /** Expected events of a feed without min_spacing: call i at the sum of the gaps up to i, plus min
    * delay; the k-th call at one instant gets microstep k. The start tag (0, 0) has already run, so
    * time 0 starts at microstep 1.
    */
  def feedModel(f: Feed): Vector[(Tag, Int)] =
    val times = f.gapsMs.scanLeft(0L)(_ + _).tail.map(t => (t + f.minDelayMs) * 1000000L)
    times.zipWithIndex.map((t, i) =>
      Tag(t, times.take(i).count(_ == t) + (if t == 0 then 1L else 0L)) -> i
    )

  /** Expected events with min_spacing, from the `lf_schedule_trigger` rules. `None` when the result
    * depends on a race: `replace`/`update` ask whether the previous event is still queued, and an
    * event due at the instant of the call may or may not have run yet.
    */
  def spacedModel(c: PhysCalls): Option[Vector[(Tag, Int)]] =
    val ms = 1000000L
    val calls = c.feed.gapsMs.scanLeft(0L)(_ + _).tail.map(_ * ms)
    val queue = mutable.TreeMap.empty[Tag, Int](using Ordering[Tag])
    var last: Option[Tag] = None
    var prior: Option[Tag] = None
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
            // Remove a queued L, then defer against the event before it (006).
            case Policy.Update =>
              if queued then
                queue.remove(l)
                last = prior
                prior
                  .filter(p => p.time + c.spacingMs * ms > t.get.time)
                  .foreach(p => t = Some(Tag(p.time + c.spacingMs * ms, 0)))
              else t = Some(Tag(earliest, 0))
      }
      t.foreach { t0 =>
        val t1 = if t0 == Tag(0, 0) then Tag(0, 1) else t0
        val t2 = Iterator.iterate(t1)(_.nextMicrostep).find(!queue.contains(_)).get
        prior = last
        last = Some(t2)
        queue(t2) = i
      }
    }
    Option.when(!racy)(queue.toVector)

/** Steps of `features/007-physical-actions`. */
trait PhysicalActionSteps extends VirtualClockSteps:
  import PhysicalActionSteps.*

  private var physMinDelay = Duration.Zero
  private var physSpacing = Option.empty[Duration]
  private var physPolicy: Policy = Policy.Defer
  private var physAtStartup = Option.empty[Int]
  private var physSecond = false
  private var stopBefore = Option.empty[Duration]

  private def usePhysical(): Unit =
    val p = (physMinDelay, physSpacing, physPolicy, physAtStartup, physSecond)
    program = Some(() => PhysicalProbe(p._1, p._2, p._3, p._4, p._5))

  private def probe(r: Reactor): PhysicalProbe = r.asInstanceOf[PhysicalProbe]

  Given("""a physical action with min delay {duration}""") { (d: Duration) =>
    physMinDelay = d
    usePhysical()
  }

  Given(
    """a physical action with min delay {duration}, min spacing {duration} and policy {word}"""
  ) { (d: Duration, s: Duration, p: String) =>
    physMinDelay = d
    physSpacing = Some(s)
    physPolicy = LogicalActionSteps.policy(p)
    usePhysical()
  }

  Given("""a startup reaction schedules the physical action with payload {int}""") { (v: Int) =>
    physAtStartup = Some(v)
    usePhysical()
  }

  Given(
    """a startup reaction takes {duration} and schedules the physical action with payload {int}, and a second startup reaction takes {duration}"""
  ) { (before: Duration, v: Int, after: Duration) =>
    physAtStartup = Some(v)
    physSecond = true
    bodyCost = (fqn, t) =>
      if t != Tag(0, 0) then Duration.Zero
      else if fqn == "main.schedule" then before
      else if fqn == "main.rest" then after
      else Duration.Zero
    usePhysical()
  }

  Given("""the outside world waits {duration}""") { (d: Duration) =>
    outside :+= (_ => Outside.Sleep(d))
  }

  Given("""the outside world schedules the physical action with payload {int}""") { (v: Int) =>
    outside :+= (r => Outside.Schedule(probe(r).a, v))
  }

  Given("""the outside world schedules the logical action with payload {int}""") { (v: Int) =>
    outside :+= (r => Outside.Schedule(probe(r).l, v))
  }

  Given("""the outside world requests stop""") { () =>
    outside :+= (_ => Outside.Stop)
  }

  When(
    """the program runs in real time with keepalive and timeout {duration}, while another thread schedules the physical action with payloads {string} {duration} apart, each after the last was handled, and then requests stop"""
  ) { (timeout: Duration, payloads: String, gap: Duration) =>
    val main = probe(program.getOrElse(sys.error("no program"))())
    stopBefore = Some(timeout)
    try
      result = Some(
        family.startSync(main, RunConfig(keepalive = true, timeout = Some(timeout))) {
          (schedule, stop) =>
            // An outside stop ends one microstep after the loop's current tag: wait until the loop
            // handled each payload, else a loop lagging more than the gaps drops them.
            payloads.split(", ").foreach { v =>
              Thread.sleep(gap.toNanos / 1000000L)
              schedule(main.a.asInstanceOf[Action[Any]], v.toInt)
              val _ = main.handled.tryAcquire(5, java.util.concurrent.TimeUnit.SECONDS)
            }
            stop()
        }
      )
    catch case e: Exception => failure = Some(e)
  }

  Then("""^the physical action delivers (.+)$""") { (s: String) =>
    Steps.equal(run.valuesOf("main.out"), LogicalActionSteps.events(s), "payload@tag")
  }

  Then("""the reaction to the physical action reads the payloads {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.out").map(_._2), s.split(", ").toVector.map(_.toInt), "payloads")
  }

  Then("""the run ends before the timeout""") { () =>
    val t = stopBefore.getOrElse(sys.error("no timeout"))
    Steps.check(run.finalTag.time < t.toNanos, s"final tag ${run.finalTag} is not before $t")
  }

  Then("""the call fails with {string}""") { (msg: String) =>
    val e = failure.getOrElse(throw AssertionError("the run did not fail"))
    Steps.check(
      Iterator
        .iterate[Throwable](e)(_.getCause)
        .takeWhile(_ != null)
        .exists(x => Option(x.getMessage).exists(_.contains(msg))),
      s"error without '$msg': $e"
    )
  }

  Then(
    """for any min delay and gaps between calls, under a virtual clock and any scheduler seed, each event is at the call time + min delay, and calls at one instant pile up in call order"""
  ) { () =>
    val cfg = RunConfig(keepalive = true, timeout = Some(1.sec))
    val prop = Prop.forAll(genFeed) { f =>
      val p = PhysicalProbe(f.minDelayMs.ms, None, Policy.Defer, None)
      val r = family.runVirtual(p, cfg, f.seed, script(p, f.gapsMs)).result
      val got = r.valuesOf("main.out")
      Prop(got == feedModel(f)) :| s"$f: got $got" &&
      Prop(r.finalTag == Tag(1000000000L, 0)) :| s"final tag ${r.finalTag}"
    }
    PropertyCheck.run("PhysicalTags", prop, minSuccessfulTests = 200).orThrow
  }

  Then(
    """for any min spacing, policy and gaps between calls, under a virtual clock, the events follow the lf_schedule_trigger rules"""
  ) { () =>
    val cfg = RunConfig(keepalive = true, timeout = Some(1.sec))
    val prop = Prop.forAll(genPhysCalls) { c =>
      spacedModel(c) match
        case None      => Prop.passed
        case Some(exp) =>
          val p = PhysicalProbe(c.feed.minDelayMs.ms, Some(c.spacingMs.ms), c.policy, None)
          val got = family.runVirtual(p, cfg, c.feed.seed, script(p, c.feed.gapsMs)).result
          Prop(got.valuesOf("main.out") == exp) :| s"$c: got ${got.valuesOf("main.out")}"
    }
    PropertyCheck.run("PhysicalSpacing", prop, minSuccessfulTests = 200).orThrow
  }
