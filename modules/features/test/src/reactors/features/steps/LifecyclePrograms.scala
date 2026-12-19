package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

/** A main reactor with reactions named `startup`, `tick` (to an optional timer) and `shutdown`. The
  * shutdown reaction writes `bye <tag>` to `out`. With `stopAt`, the reaction to the timer requests
  * stop at its first event at or after that time.
  */
final class LifecycleProbe(timer: Option[(Duration, Option[Duration])], stopAt: Option[Duration])
    extends Reactor:
  val out: Output[String]^ = outputNamed[String]("out", "String")
  reaction(startup).named("startup")(())
  timer.foreach { (offset, period) =>
    val t = timerNamed("t", offset, period)
    reaction(t).named("tick") {
      stopAt.foreach(at => if elapsedTag.time >= at.toNanos then requestStop())
    }
    ()
  }
  reaction(shutdown).effects(out).named("shutdown")(out.set(s"bye $elapsedTag"))

/** LF `lib/LoopedActionSender.lf`: `reaction(startup, act) -> act, out` sends a counter, then
  * schedules `act` with delay 0, or after `breakAfter` messages with `breakInterval`.
  */
final class LoopedActionSender(breakAfter: Int, breakInterval: Duration) extends Reactor:
  val out: Output[Int]^ = outputNamed[Int]("out", "Int")
  val act: LogicalAction[Int]^ = logicalActionNamed[Int]("act", Duration.Zero, None, Policy.Defer, "Int")
  val sent = stateNamed[Int]("sent", () => 0, false, "Int", "0")
  reaction(startup, act).effects(act, out).writes(sent) {
    out.set(sent.get)
    sent.update(_ + 1)
    if sent.get < breakAfter then act.schedule(0)
    else
      sent.set(0)
      act.schedule(0, breakInterval)
  }

/** LF test `TimeoutZero.lf`: a looped sender (10 messages per microstep burst, break 1 ms) to a
  * consumer, with timeout 0. The consumer writes what it receives to `seen` and 1 to `bye` at
  * shutdown.
  */
final class TimeoutZeroProbe extends Reactor:
  final class Consumer extends Reactor:
    val in: Input[Int]^ = inputNamed[Int]("in", "Int")
    val seen: Output[Int]^ = outputNamed[Int]("seen", "Int")
    val bye: Output[Int]^ = outputNamed[Int]("bye", "Int")
    reaction(in).effects(seen)(seen.set(in.get))
    reaction(shutdown).effects(bye)(bye.set(1))
  val c: Consumer^ = childNamed("c", Consumer())
  val s: LoopedActionSender^ = childNamed("s", LoopedActionSender(10, 1.ms))
  connect(s.out, c.in)

/** LF test `StopZero.lf`: a sender with `timer t(0, 1 us)` and `logical action act` sends 42,
  * schedules `act` and requests stop at (0, 0); the receiver requests stop too when 42 arrives at
  * (0, 0). The reaction to `act` writes 1 to `acted`; each shutdown reaction writes 1 to `bye`.
  */
final class StopZeroProbe extends Reactor:
  final class Sender extends Reactor:
    val out: Output[Int]^ = outputNamed[Int]("out", "Int")
    val acted: Output[Int]^ = outputNamed[Int]("acted", "Int")
    val bye: Output[Int]^ = outputNamed[Int]("bye", "Int")
    val t: Timer^ = timerNamed("t", Duration.Zero, Some(1.us))
    val act: LogicalAction[Int]^ =
      logicalActionNamed[Int]("act", Duration.Zero, None, Policy.Defer, "Int")
    reaction(t).effects(out, act) {
      out.set(42)
      act.schedule(0)
      if elapsedTag == Tag(0, 0) then requestStop()
    }
    reaction(act).effects(acted)(acted.set(1))
    reaction(shutdown).effects(bye)(bye.set(1))
  final class Receiver extends Reactor:
    val in: Input[Int]^ = inputNamed[Int]("in", "Int")
    val bye: Output[Int]^ = outputNamed[Int]("bye", "Int")
    reaction(in)(if elapsedTag == Tag(0, 0) then requestStop())
    reaction(shutdown).effects(bye)(bye.set(1))
  val s: Sender^ = childNamed("s", Sender())
  val r: Receiver^ = childNamed("r", Receiver())
  connect(s.out, r.in)
