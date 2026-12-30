package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

// Reactors of features/008-startup-shutdown-stop (capture-checked, safe mode).

/** A main reactor with reactions named `startup`, `tick` (to an optional timer) and `shutdown`. The
  * shutdown reaction writes `bye <tag>` to `out`. With `stopAt`, the reaction to the timer requests
  * stop at its first event at or after that time.
  */
final class LifecycleProbe(timer: Option[(Duration, Option[Duration])], stopAt: Option[Duration])
    extends Stateless:
  val out: Output[String] = Output[String]
  private val t: Option[Timer ^ {}] =
    Elements.map(timer.toVector)((offset, period) => Timer.named("t", offset, period)).headOption
  override def outputs = Vector(out)
  override def timers = t.toVector
  override def reactions =
    val onStartup =
      Reaction[S].on(startup)((s, _) => (s, Effects.none)).named("startup")
    val onTick = t.map { t =>
      Reaction[S]
        .on(t) { (s, v) =>
          (s, Effects.when(stopAt.exists(at => v.elapsedTag.time >= at.toNanos))(Effects.stop))
        }
        .named("tick")
    }
    val onShutdown = Reaction[S]
      .on(shutdown)
      .effects(out) { (s, v) =>
        (s, out := s"bye ${v.elapsedTag}")
      }
      .named("shutdown")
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
    Reaction[S].on(startup, act).effects(act, out) { (s, _) =>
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
      Reaction[S].on(in).effects(seen)((s, v) => (s, seen := v.get(in))),
      Reaction[S].on(shutdown).effects(bye)((s, _) => (s, bye := 1))
    )
  val cR: Consumer = Consumer()
  val c: Child.One[Consumer] = Child(cR)
  val sR: LoopedActionSender = LoopedActionSender(10, 1.ms)
  val s: Child.One[LoopedActionSender] = Child(sR)
  override def children = Vector(c, s)
  override def connections = Vector(sR.out ~> cR.in)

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
      Reaction[S].on(t).effects(out, act) { (s, v) =>
        (
          s,
          (out := 42) ++ act.scheduled(0) ++ Effects.when(v.elapsedTag == Tag(0, 0))(Effects.stop)
        )
      },
      Reaction[S].on(act).effects(acted)((s, _) => (s, acted := 1)),
      Reaction[S].on(shutdown).effects(bye)((s, _) => (s, bye := 1))
    )
  final class Receiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val bye: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(bye)
    override def reactions = Vector(
      Reaction[S].on(in)((s, v) => (s, Effects.when(v.elapsedTag == Tag(0, 0))(Effects.stop))),
      Reaction[S].on(shutdown).effects(bye)((s, _) => (s, bye := 1))
    )
  val sR: Sender = Sender()
  val s: Child.One[Sender] = Child(sR)
  val rR: Receiver = Receiver()
  val r: Child.One[Receiver] = Child(rR)
  override def children = Vector(s, r)
  override def connections = Vector(sR.out ~> rR.in)
