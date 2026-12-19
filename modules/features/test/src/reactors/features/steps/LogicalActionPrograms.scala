package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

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
  val a: LogicalAction[Int]^ = logicalActionNamed[Int]("a", minDelay, spacing, policy, "Int")
  val out: Output[Int]^ = outputNamed[Int]("out", "Int")
  reaction(startup).effects(a)(extras.zipWithIndex.foreach((e, i) => a.schedule(i, e)))
  tick.foreach { (period, count) =>
    val t: Timer^ = timerNamed("tick", Duration.Zero, Some(period))
    val n = stateNamed[Int]("n", () => 0, false, "Int", "0")
    reaction(t).effects(a).writes(n) {
      if n.get < count then a.schedule(n.get)
      n.update(_ + 1)
    }
    ()
  }
  reaction(a).effects(a, out) {
    out.set(a.get)
    echo.foreach((d, n) => if a.get + 1 < n then a.schedule(a.get + 1, d))
  }

/** LF `reaction(startup, a) -> a, out`: counts its runs and schedules `a` with delay 0 until it ran
  * `n` times.
  */
final class ZeroDelayLoop(n: Int) extends Reactor:
  val out: Output[Int]^ = outputNamed[Int]("out", "Int")
  val a: LogicalAction[Int]^ = logicalActionNamed[Int]("a", Duration.Zero, None, Policy.Defer, "Int")
  val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
  reaction(startup, a).effects(a, out).writes(count) {
    count.update(_ + 1)
    out.set(count.get)
    if count.get < n then a.schedule(count.get)
  }

/** `logical action a(0, 0, "defer")` and `logical action b`. Startup schedules `a`; the reaction to
  * `a` writes the payload to `out` and, at its first event, schedules `b`; the reaction to `b`
  * schedules `b` again until it ran `hops` times, then `a` with payload 1. All delays are 0.
  */
final class DeferBehindProbe(hops: Int) extends Reactor:
  val a: LogicalAction[Int]^ =
    logicalActionNamed[Int]("a", Duration.Zero, Some(Duration.Zero), Policy.Defer, "Int")
  val b: LogicalAction[Int]^ = logicalActionNamed[Int]("b", Duration.Zero, None, Policy.Defer, "Int")
  val n = stateNamed[Int]("n", () => 0, false, "Int", "0")
  val out: Output[Int]^ = outputNamed[Int]("out", "Int")
  reaction(startup).effects(a)(a.schedule(0))
  reaction(a).effects(b, out) {
    out.set(a.get)
    if a.get == 0 then b.schedule(0)
  }
  reaction(b).effects(a, b).writes(n) {
    n.update(_ + 1)
    if n.get < hops then b.schedule(0) else a.schedule(1)
  }

/** Port of LF `C/ActionIsPresent.lf`: `reaction(startup, a) -> a`. If `a` is absent it schedules
  * `a` with offset 1 ns; it writes `"absent at <tag>"` or `"present at <tag>"`.
  */
final class ActionPresenceProbe extends Reactor:
  val a: LogicalAction[Int]^ = logicalActionNamed[Int]("a", Duration.Zero, None, Policy.Defer, "Int")
  val out: Output[String]^ = outputNamed[String]("out", "String")
  reaction(startup, a).effects(a, out) {
    if a.isPresent then out.set(s"present at $elapsedTag")
    else
      out.set(s"absent at $elapsedTag")
      a.schedule(0, Duration.nanos(1))
  }

/** A logical action with a `String` payload; the reaction to it writes what it reads. */
final class PayloadProbe(payload: String, extra: Duration) extends Reactor:
  val a: LogicalAction[String]^ =
    logicalActionNamed[String]("a", Duration.Zero, None, Policy.Defer, "String")
  val out: Output[String]^ = outputNamed[String]("out", "String")
  reaction(startup).effects(a)(a.schedule(payload, extra))
  reaction(a).effects(out)(out.set(s"read ${a.get} at ${elapsedTag}"))
