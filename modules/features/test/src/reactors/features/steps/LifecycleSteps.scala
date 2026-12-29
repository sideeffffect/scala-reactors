package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.RandomNetworks.{*, given}
import reactors.features.{Steps, VirtualRun}

import java.util.Base64

/** A main reactor with reactions named `startup`, `tick` (to an optional timer) and `shutdown`. The
  * shutdown reaction writes `bye <tag>` to `out`. With `stopAt`, the reaction to the timer requests
  * stop at its first event at or after that time.
  */
final class LifecycleProbe(timer: Option[(Duration, Option[Duration])], stopAt: Option[Duration])
    extends Stateless:
  val out: Output[String] = Output[String]
  private val t: Option[Timer] = timer.map((offset, period) => Timer.named("t", offset, period))
  override def outputs = Vector(out)
  override def timers = t.toVector
  override def reactions =
    val onStartup =
      Reaction[S](on = Vector(startup))((s, _) => (s, Effects.none)).named("startup")
    val onTick = t.map { t =>
      Reaction[S](on = Vector(t)) { (s, v) =>
        (s, Effects.when(stopAt.exists(at => v.elapsedTag.time >= at.toNanos))(Effects.stop))
      }.named("tick")
    }
    val onShutdown = Reaction[S](on = Vector(shutdown), effects = Vector(out)) { (s, v) =>
      (s, out := s"bye ${v.elapsedTag}")
    }.named("shutdown")
    (onStartup +: onTick.toVector) :+ onShutdown

/** LF `lib/LoopedActionSender.lf`: `reaction(startup, act) -> act, out` sends a counter, then
  * schedules `act` with delay 0, or after `breakAfter` messages with `breakInterval`.
  */
final class LoopedActionSender(breakAfter: Int, breakInterval: Duration) extends Reactor:
  type S <: Rec { val sent: Int; def withSent(v: Int): S }
  def initial: S = Rec.of[S](sent = 0)
  val out: Output[Int] = Output[Int]
  val act: Action[Int] = LogicalAction[Int]()
  override def outputs = Vector(out)
  override def actions = Vector(act)
  override def reactions = Vector(
    Reaction[S](on = Vector(startup, act), effects = Vector(act, out)) { (s, _) =>
      val sent = s.sent + 1
      if sent < breakAfter then (s.withSent(sent), (out := s.sent) ++ act.scheduled(0))
      else (s.withSent(0), (out := s.sent) ++ act.scheduled(0, breakInterval))
    }
  )

/** LF test `TimeoutZero.lf`: a looped sender (10 messages per microstep burst, break 1 ms) to a
  * consumer, with timeout 0. The consumer writes what it receives to `seen` and 1 to `bye` at
  * shutdown.
  */
final class TimeoutZeroProbe extends Stateless:
  final class Consumer extends Stateless:
    val in: Input[Int] = Input[Int]
    val seen: Output[Int] = Output[Int]
    val bye: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(seen, bye)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(seen))((s, v) => (s, seen := v.get(in))),
      Reaction[S](on = Vector(shutdown), effects = Vector(bye))((s, _) => (s, bye := 1))
    )
  val c = Child(Consumer())
  val s = Child(LoopedActionSender(10, 1.ms))
  override def children = Vector(c, s)
  override def connections = Vector(s(_.out) ~> c(_.in))

/** LF test `StopZero.lf`: a sender with `timer t(0, 1 us)` and `logical action act` sends 42,
  * schedules `act` and requests stop at (0, 0); the receiver requests stop too when 42 arrives at
  * (0, 0). The reaction to `act` writes 1 to `acted`; each shutdown reaction writes 1 to `bye`.
  */
final class StopZeroProbe extends Stateless:
  final class Sender extends Stateless:
    val out: Output[Int] = Output[Int]
    val acted: Output[Int] = Output[Int]
    val bye: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 1.us)
    val act: Action[Int] = LogicalAction[Int]()
    override def outputs = Vector(out, acted, bye)
    override def timers = Vector(t)
    override def actions = Vector(act)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out, act)) { (s, v) =>
        (
          s,
          (out := 42) ++ act.scheduled(0) ++ Effects.when(v.elapsedTag == Tag(0, 0))(Effects.stop)
        )
      },
      Reaction[S](on = Vector(act), effects = Vector(acted))((s, _) => (s, acted := 1)),
      Reaction[S](on = Vector(shutdown), effects = Vector(bye))((s, _) => (s, bye := 1))
    )
  final class Receiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val bye: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(bye)
    override def reactions = Vector(
      Reaction[S](on = Vector(in))((s, v) =>
        (s, Effects.when(v.elapsedTag == Tag(0, 0))(Effects.stop))
      ),
      Reaction[S](on = Vector(shutdown), effects = Vector(bye))((s, _) => (s, bye := 1))
    )
  val s = Child(Sender())
  val r = Child(Receiver())
  override def children = Vector(s, r)
  override def connections = Vector(s(_.out) ~> r(_.in))

object LifecycleSteps:

  /** A timer schedule, a stop time and a timeout (always set, so every run ends). */
  final case class Life(
      offsetMs: Long,
      periodMs: Option[Long],
      stopAtMs: Option[Long],
      timeoutMs: Long
  )

  val genLife: Gen[Life] =
    for
      o <- Gen.choose(0L, 40L)
      p <- Gen.option(Gen.choose(1L, 20L))
      s <- Gen.option(Gen.choose(0L, 60L))
      t <- Gen.choose(0L, 60L)
    yield Life(o, p, s, t)

  /** The final tag by the rules TimeoutSetsFinalTag, StopRequested and Starvation (the earliest).
    */
  def finalTag(l: Life): Tag =
    val ms = 1000000L
    val events = l.periodMs match
      case Some(p) => Iterator.iterate(l.offsetMs)(_ + p).takeWhile(_ <= l.timeoutMs).toVector
      case None    => Vector(l.offsetMs).filter(_ <= l.timeoutMs)
    val stop = l.stopAtMs.flatMap(s => events.find(_ >= s))
    // No timer event after the timeout is queued (also not the first one), so the queue empties
    // after the last event, or after startup at (0, 0).
    val starved = Some(events.lastOption.getOrElse(0L))
    val timeout = Tag(l.timeoutMs * ms, 0)
    (stop.toList ++ starved.toList).map(e => Tag(e * ms, 1)).foldLeft(timeout)(Ordering[Tag].min)

  /** Scheduler settings for `TestControl` or the virtual clock; no `Shrink`. */
  final case class Sched(workers: Int, seed: Long)

  val genSched: Gen[Sched] =
    for
      w <- Gen.oneOf(1, 2, 4)
      l <- Gen.long
    yield Sched(w, l)

  /** Kept for a failing case: the `TestControl` seed of `seed`. */
  def testControlSeed(seed: Long): String = Base64.getEncoder.encodeToString(seed.toString.getBytes)

/** Steps of `features/008-startup-shutdown-stop`. */
trait LifecycleSteps extends VirtualClockSteps:
  import LifecycleSteps.*

  private var lifeTimer = Option.empty[(Duration, Option[Duration])]
  private var lifeStopAt = Option.empty[Duration]
  private var fastRun = Option.empty[RunResult]

  private def useLifecycle(): Unit =
    val p = (lifeTimer, lifeStopAt)
    program = Some(() => LifecycleProbe(p._1, p._2))

  Given("""a program with a startup reaction and a shutdown reaction""") { () =>
    useLifecycle()
  }

  Given("""the program has a timer with offset {duration} and period {duration}""") {
    (o: Duration, p: Duration) =>
      lifeTimer = Some(o -> Some(p))
      useLifecycle()
  }

  Given("""the program has a one-shot timer at {duration}""") { (o: Duration) =>
    lifeTimer = Some(o -> None)
    useLifecycle()
  }

  Given("""the timer reaction requests stop at its first event at or after {duration}""") {
    (d: Duration) =>
      lifeStopAt = Some(d)
      useLifecycle()
  }

  Given("""the pipeline program: a counter every second, a doubler and a sink""") { () =>
    program = Some(() => Pipeline(None))
  }

  Given("""the pipeline program with a 5 ms delay between the counter and the doubler""") { () =>
    program = Some(() => Pipeline(Some(5.ms)))
  }

  Given("""the program of LF test TimeoutZero.lf: a looped action sender to a consumer""") { () =>
    program = Some(() => TimeoutZeroProbe())
  }

  Given(
    """the program of LF test StopZero.lf: a sender and a receiver that both request stop at \(0, 0)"""
  ) { () =>
    program = Some(() => StopZeroProbe())
  }

  When("""the program runs in fast mode without timeout""") { () =>
    runProgram(RunConfig(fast = true))
  }

  When("""the program runs in fast mode with timeout {duration} and without a trace""") {
    (d: Duration) => runProgram(RunConfig(fast = true, timeout = Some(d), trace = false))
  }

  When("""the program runs with timeout {duration}, once in real time and once in fast mode""") {
    (d: Duration) =>
      runProgram(RunConfig(timeout = Some(d)))
      fastRun = Some(family.runSync(program.get(), RunConfig(fast = true, timeout = Some(d))))
  }

  Then("""the startup reaction runs once, at the tag \({duration}, {int})""") {
    (d: Duration, m: Int) =>
      Steps.equal(tagsOf("startup"), Vector(Tag(d.toNanos, m.toLong)), "tags of startup")
  }

  Then("""the shutdown reaction runs once, at the tag \({duration}, {int})""") {
    (d: Duration, m: Int) =>
      val t = Tag(d.toNanos, m.toLong)
      Steps.equal(tagsOf("shutdown"), Vector(t), "tags of shutdown")
      Steps.equal(run.valuesOf("main.out").map(_._2), Vector(s"bye $t"), "what shutdown saw")
  }

  Then("""the timer reaction runs at the times {durations}""") { (ds: Vector[Duration]) =>
    Steps.equal(tagsOf("tick").map(_.time), ds.map(_.toNanos), "times of the timer reaction")
  }

  Then("""the doubler outputs {int} values""") { (n: Int) =>
    Steps.equal(run.valuesOf("main.d.out").size, n, "values of main.d.out")
  }

  Then("""the run has no trace""") { () =>
    Steps.equal(run.trace, Vector.empty, "trace")
  }

  Then("""the run in real time gives the trace and the final tag of the run in fast mode""") { () =>
    val f = fastRun.getOrElse(sys.error("no run in fast mode"))
    Steps.check(run.trace.nonEmpty, "empty trace")
    Steps.equal(run.trace, f.trace, "trace in real time vs fast mode")
    Steps.equal(run.finalTag, f.finalTag, "final tag in real time vs fast mode")
  }

  Then(
    """for any timer, stop request and timeout, the run ends at the expected final tag, shutdown runs once there, and nothing runs after it"""
  ) { () =>
    val prop = Prop.forAll(genLife) { l =>
      val probe =
        LifecycleProbe(Some(l.offsetMs.ms -> l.periodMs.map(_.ms)), l.stopAtMs.map(_.ms))
      val r = family.runSync(probe, RunConfig(fast = true, timeout = Some(l.timeoutMs.ms)))
      val fin = finalTag(l)
      val shut = r.trace.filter(_.reaction.endsWith(".shutdown")).map(_.tag)
      Prop(r.finalTag == fin) :| s"$l: final ${r.finalTag}, expected $fin" &&
      Prop(shut == Vector(fin)) :| s"ShutdownOnlyAtFinalTag: $shut" &&
      Prop(r.trace.forall(e => Ordering[Tag].lteq(e.tag, fin))) :| "NothingAfterFinalTag"
    }
    PropertyCheck.run("FinalTag", prop, minSuccessfulTests = 100).orThrow
  }

  Then(
    """for any network and scheduler seed, real time under a virtual clock gives the trace of fast mode"""
  ) { () =>
    val timeout = 40.ms
    val prop = Prop.forAll(genNet(maxNodes = 5), genSched) { (spec, s) =>
      val f = family.runSync(RNet(spec), RunConfig(fast = true, timeout = Some(timeout)))
      val v: VirtualRun = family.runVirtual(
        RNet(spec),
        RunConfig(timeout = Some(timeout), workers = s.workers),
        s.seed
      )
      val ctx = s"$s (TestControl seed ${testControlSeed(s.seed)})\n$spec"
      Prop(v.result.trace == f.trace) :| s"trace: $ctx" &&
      Prop(v.result.finalTag == f.finalTag) :| s"final tag: $ctx" &&
      Prop(v.end.toNanos == f.finalTag.time) :| s"virtual clock at the end ${v.end.show}: $ctx"
    }
    PropertyCheck.run("RealTimeMatchesFastMode", prop, minSuccessfulTests = 150).orThrow
  }
