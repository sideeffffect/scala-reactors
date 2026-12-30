package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors of `features/014-watchdogs` (capture-checked, safe mode). */
object WatchdogReactors:

  private def idle[S](t: TriggerRef^): Reaction[S] =
    Reaction[S].on(t)((s, _) => (s, Effects.none))

  /** Restarts its watchdog on every tick until `ticks` ticks; `fired` reports each expiry with the
    * number of handler runs so far.
    */
  final class Watcher(period: Duration, timeout: Duration, ticks: Int) extends Reactor:
    type S <: Rec {
      val n: Int; def withN(v: Int): S
      val handled: Int; def withHandled(v: Int): S
    }
    def initial: S = Rec.of[S](n = 0, handled = 0)
    val t: Timer = Timer(Duration.Zero, period)
    val fired: Output[Int] = Output[Int]
    val w: Watchdog =
      Watchdog(timeout).handler[S]((s, _) => (s.withHandled(s.handled + 1), Effects.none))
    override def timers = Vector(t)
    override def outputs = Vector(fired)
    override def watchdogs = Vector(w)
    override def reactions = Vector(
      Reaction[S].on(t).effects(w) { (s, _) =>
        val n = s.n + 1
        (s.withN(n), Effects.when(n <= ticks)(w.started()))
      },
      Reaction[S].on(w).effects(fired)((s, _) => (s, fired := s.handled))
    )

  /** `w` is started at startup and stopped at 5 ms; `v` is started at startup with 7 ms extra. */
  final class StopAndExtra extends Stateless:
    val w: Watchdog = Watchdog(10.ms)
    val v: Watchdog = Watchdog(10.ms)
    val t: Timer = Timer(5.ms)
    val keep: Timer = Timer(50.ms) // an armed watchdog is no event
    val out: Output[String] = Output[String]
    override def watchdogs = Vector(w, v)
    override def timers = Vector(t, keep)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(w, v) { (s, _) =>
        (s, w.started() ++ v.started(extra = 7.ms))
      },
      Reaction[S].on(t).effects(w)((s, _) => (s, w.stopped)),
      idle[S](keep),
      Reaction[S].on(w).effects(out)((s, _) => (s, out := "w")),
      Reaction[S].on(v).effects(out)((s, _) => (s, out := "v"))
    )

  /** Starts a 3 ms watchdog with the start effect; outputs the elapsed time of the expiry. */
  final class PureStart extends Stateless:
    val w: Watchdog = Watchdog(3.ms)
    val keep: Timer = Timer(50.ms)
    val out: Output[Long] = Output[Long]
    override def watchdogs = Vector(w)
    override def timers = Vector(keep)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(w)((s, _) => (s, w.started())),
      idle[S](keep),
      Reaction[S].on(w).effects(out)((s, v) => (s, out := v.elapsed.toNanos))
    )

  /** A 3 ms watchdog started at startup and nothing else. */
  final class Alone extends Stateless:
    val w: Watchdog = Watchdog(3.ms)
    val out: Output[Int] = Output[Int]
    override def watchdogs = Vector(w)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(w)((s, _) => (s, w.started())),
      Reaction[S].on(w).effects(out)((s, _) => (s, out := 1))
    )

  /** A watchdog whose handler names an output port as its effect. */
  final class PortEffect extends Stateless:
    val out: Output[Int] = Output[Int]
    val w: Watchdog = Watchdog(3.ms).handler[S].effects(out)((s, _) => (s, Effects.none))
    override def outputs = Vector(out)
    override def watchdogs = Vector(w)

  /** A reaction `work` elsewhere at 50 ms, whose body takes `WatchdogSteps.slowElsewhereCost`; `done` is the
    * physical time (ns since the start) at which it ends.
    */
  final class Slow extends Stateless:
    val t: Timer = Timer(50.ms)
    val done: Output[Long] = Output[Long]
    override def timers = Vector(t)
    override def outputs = Vector(done)
    override def reactions = Vector(
      Reaction[S].on(t).effects(done) { (s, v) =>
        (s, done := v.physicalNow - v.startTime)
      }.named("work")
    )

  /** The watcher's restart at 100 ms waits behind `Slow`, whose body takes 300 ms: the restart
    * comes after physical time passed the expiration of the start at 0 ms (150 ms) whatever the
    * load.
    */
  final class SlowElsewhere extends Stateless:
    val w: Child.One[Watcher] = Child(Watcher(100.ms, 150.ms, 100))
    val s: Child.One[Slow] = Child(Slow())
    override def children = Vector(w, s)

  /** The handler checks that the startup reaction `begin` (100 ms, the cost `WatchdogSteps.exclusiveCost`
    * gives it) has finished: the handler and the reactions of its reactor exclude each other.
    */
  final class Exclusive extends Reactor:
    type S <: Rec { val phase: String; def withPhase(v: String): S }
    def initial: S = Rec.of[S](phase = "init")
    val out: Output[String] = Output[String]
    val w: Watchdog = Watchdog(1.ms).handler[S] { (s, _) =>
      if s.phase != "startup done" then throw IllegalStateException(s"handler during ${s.phase}")
      (s.withPhase("handled"), Effects.none)
    }
    override def outputs = Vector(out)
    override def watchdogs = Vector(w)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(w) { (s, _) =>
        (s.withPhase("startup done"), w.started())
      }.named("begin"),
      Reaction[S].on(w).effects(out)((s, _) => (s, out := s.phase))
    )

  /** Starts a 15 ms watchdog at startup and again at 30 ms, after it expired at 15 ms. */
  final class Again extends Stateless:
    val w: Watchdog = Watchdog(15.ms)
    val t: Timer = Timer(30.ms)
    val keep: Timer = Timer(60.ms)
    val out: Output[Int] = Output[Int]
    override def watchdogs = Vector(w)
    override def timers = Vector(t, keep)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(w)((s, _) => (s, w.started())),
      Reaction[S].on(t).effects(w)((s, _) => (s, w.started())),
      idle[S](keep),
      Reaction[S].on(w).effects(out)((s, _) => (s, out := 1))
    )
