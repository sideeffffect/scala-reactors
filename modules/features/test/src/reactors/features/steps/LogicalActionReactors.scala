package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

// Reactors of features/006-logical-actions (capture-checked, safe mode).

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
  private val ticker: Option[(Timer ^ {}, Int)] =
    tick.flatMap((period, count) =>
      Elements
        .map(Vector(period))(p => Timer.named("tick", Duration.Zero, Some(p)))
        .headOption
        .map(_ -> count)
    )
  override def actions = Vector(a)
  override def outputs = Vector(out)
  override def timers = ticker.map(_._1).toVector
  override def reactions =
    val onStartup = Reaction[S]
      .on(startup)
      .effects(a)((s, _) => (s, Effects.all(extras.zipWithIndex.map((e, i) => a.scheduled(i, e)))))
    val onTick = ticker.map { (t, count) =>
      Reaction[S]
        .on(t)
        .effects(a)((s, _) => (s.withN(s.n + 1), Effects.when(s.n < count)(a.scheduled(s.n))))
    }
    val onA = Reaction[S].on(a).effects(a, out) { (s, v) =>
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
    Reaction[S].on(startup, a).effects(a, out) { (s, _) =>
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
    Reaction[S].on(startup).effects(a)((s, _) => (s, a.scheduled(0))),
    Reaction[S].on(a).effects(b, out) { (s, v) =>
      val x = v.get(a)
      (s, (out := x) ++ Effects.when(x == 0)(b.scheduled(0)))
    },
    Reaction[S].on(b).effects(a, b) { (s, _) =>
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
    Reaction[S].on(startup, a).effects(a, out) { (s, v) =>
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
    Reaction[S].on(startup).effects(a)((s, _) => (s, a.scheduled(payload, extra))),
    Reaction[S].on(a).effects(out)((s, v) => (s, out := s"read ${v.get(a)} at ${v.elapsedTag}"))
  )
