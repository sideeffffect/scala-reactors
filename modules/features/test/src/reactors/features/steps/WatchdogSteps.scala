package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

import java.util.concurrent.{CountDownLatch, TimeUnit}

/** Programs of `features/014-watchdogs`. */
object WatchdogSteps:

  private def idle[S](t: TriggerRef): Reaction[S] =
    Reaction[S](on = Vector(t))((s, _) => (s, Effects.none))

  /** Restarts its watchdog on every tick until `ticks` ticks; `fired` reports each expiry with the
    * number of handler runs so far.
    */
  final class Watcher(period: Duration, timeout: Duration, ticks: Int) extends Reactor:
    type S <: Rec {
      val n: Int; def withN(v: Int): S
      val handled: Int; def withHandled(v: Int): S
    }
    def initial: S = Rec.of[S](n = 0, handled = 0)
    val t = Timer(Duration.Zero, period)
    val fired = Output[Int]
    val w = Watchdog(timeout).onExpiry[S]((s, _) => (s.withHandled(s.handled + 1), Effects.none))
    override def timers = Vector(t)
    override def outputs = Vector(fired)
    override def watchdogs = Vector(w)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(w)) { (s, _) =>
        val n = s.n + 1
        (s.withN(n), Effects.when(n <= ticks)(w.started()))
      },
      Reaction[S](on = Vector(w), effects = Vector(fired))((s, _) => (s, fired := s.handled))
    )

  /** `w` is started at startup and stopped at 5 ms; `v` is started at startup with 7 ms extra. */
  final class StopAndExtra extends Stateless:
    val w = Watchdog(10.ms)
    val v = Watchdog(10.ms)
    val t = Timer(5.ms)
    val keep = Timer(50.ms) // an armed watchdog is no event
    val out = Output[String]
    override def watchdogs = Vector(w, v)
    override def timers = Vector(t, keep)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(w, v)) { (s, _) =>
        (s, w.started() ++ v.started(extra = 7.ms))
      },
      Reaction[S](on = Vector(t), effects = Vector(w))((s, _) => (s, w.stopped)),
      idle[S](keep),
      Reaction[S](on = Vector(w), effects = Vector(out))((s, _) => (s, out := "w")),
      Reaction[S](on = Vector(v), effects = Vector(out))((s, _) => (s, out := "v"))
    )

  /** Starts a 3 ms watchdog with the start effect; outputs the elapsed time of the expiry. */
  final class PureStart extends Stateless:
    val w = Watchdog(3.ms)
    val keep = Timer(50.ms)
    val out = Output[Long]
    override def watchdogs = Vector(w)
    override def timers = Vector(keep)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(w))((s, _) => (s, w.started())),
      idle[S](keep),
      Reaction[S](on = Vector(w), effects = Vector(out))((s, v) => (s, out := v.elapsed.toNanos))
    )

  /** A 3 ms watchdog started at startup and nothing else. */
  final class Alone extends Stateless:
    val w = Watchdog(3.ms)
    val out = Output[Int]
    override def watchdogs = Vector(w)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(w))((s, _) => (s, w.started())),
      Reaction[S](on = Vector(w), effects = Vector(out))((s, _) => (s, out := 1))
    )

  /** A reaction that starts (or stops) a watchdog it does not declare. */
  final class UndeclaredUse(stop: Boolean) extends Stateless:
    val w = Watchdog(3.ms)
    override def watchdogs = Vector(w)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup))((s, _) => (s, if stop then w.stopped else w.started()))
    )

  /** A watchdog whose handler names an output port as its effect. */
  final class PortEffect extends Stateless:
    val out = Output[Int]
    val w = Watchdog(3.ms, effects = Vector(out))
    override def outputs = Vector(out)
    override def watchdogs = Vector(w)

  /** A reaction `work` elsewhere at 50 ms, whose body takes [[SlowElsewhere.cost]]; `done` is the
    * physical time (ns since the start) at which it ends.
    */
  final class Slow extends Stateless:
    val t = Timer(50.ms)
    val done = Output[Long]
    override def timers = Vector(t)
    override def outputs = Vector(done)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(done)) { (s, v) =>
        (s, done := v.physicalNow - v.startTime)
      }.named("work")
    )

  /** The watcher's restart at 100 ms waits behind `Slow`, whose body takes 300 ms: the restart
    * comes after physical time passed the expiration of the start at 0 ms (150 ms) whatever the
    * load.
    */
  final class SlowElsewhere extends Stateless:
    val w = Child(Watcher(100.ms, 150.ms, 100))
    val s = Child(Slow())
    override def children = Vector(w, s)

  object SlowElsewhere:
    /** `main.s.work` takes 300 ms. */
    val cost: BodyTime =
      BodyTime.Virtual((f, _) => if f == "main.s.work" then 300.ms else Duration.Zero)

  /** The handler checks that the startup reaction `begin` (100 ms, the cost [[Exclusive.cost]]
    * gives it) has finished: the handler and the reactions of its reactor exclude each other.
    */
  final class Exclusive extends Reactor:
    type S <: Rec { val phase: String; def withPhase(v: String): S }
    def initial: S = Rec.of[S](phase = "init")
    val out = Output[String]
    val w = Watchdog(1.ms).onExpiry[S] { (s, _) =>
      if s.phase != "startup done" then throw AssertionError(s"handler during ${s.phase}")
      (s.withPhase("handled"), Effects.none)
    }
    override def outputs = Vector(out)
    override def watchdogs = Vector(w)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(w)) { (s, _) =>
        (s.withPhase("startup done"), w.started())
      }.named("begin"),
      Reaction[S](on = Vector(w), effects = Vector(out))((s, _) => (s, out := s.phase))
    )

  object Exclusive:
    /** `main.begin` takes 100 ms. */
    val cost: BodyTime =
      BodyTime.Virtual((f, _) => if f == "main.begin" then 100.ms else Duration.Zero)

  /** Starts a 15 ms watchdog at startup and again at 30 ms, after it expired at 15 ms. */
  final class Again extends Stateless:
    val w = Watchdog(15.ms)
    val t = Timer(30.ms)
    val keep = Timer(60.ms)
    val out = Output[Int]
    override def watchdogs = Vector(w)
    override def timers = Vector(t, keep)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(w))((s, _) => (s, w.started())),
      Reaction[S](on = Vector(t), effects = Vector(w))((s, _) => (s, w.started())),
      idle[S](keep),
      Reaction[S](on = Vector(w), effects = Vector(out))((s, _) => (s, out := 1))
    )

/** Steps of `features/014-watchdogs`. */
trait WatchdogSteps extends World:
  import WatchdogSteps.*

  private var blockTimerThread = false

  private def ms(n: Long) = Tag(n * 1000000L, 0)

  private def at(s: String): Vector[Tag] =
    s.split(",").toVector.map(_.trim).filter(_.nonEmpty).map(x => ms(x.stripSuffix(" ms").toLong))

  Given("""a watcher that restarts a {duration} watchdog every {duration} for {int} ticks""") {
    (timeout: Duration, period: Duration, n: Int) =>
      program = Some(() => Watcher(period, timeout, n))
  }

  Given(
    """a watchdog {string} started at startup and stopped at 5 ms, and a watchdog {string} started at startup with 7 ms extra, both of 10 ms"""
  ) { (_: String, _: String) =>
    program = Some(() => StopAndExtra())
  }

  Given("""a 3 ms watchdog started at startup with the pure start effect""") { () =>
    program = Some(() => PureStart())
  }

  Given("""a 3 ms watchdog started at startup and no other event""") { () =>
    program = Some(() => Alone())
  }

  Given("""a reaction that starts a watchdog it does not declare as an effect""") { () =>
    program = Some(() => UndeclaredUse(stop = false))
  }

  Given("""a reaction that stops a watchdog it does not declare as an effect""") { () =>
    program = Some(() => UndeclaredUse(stop = true))
  }

  Given("""a watchdog whose handler declares an output port as its effect""") { () =>
    program = Some(() => PortEffect())
  }

  Given(
    """a watcher that restarts a 150 ms watchdog every 100 ms, and a reaction elsewhere whose body at 50 ms takes 300 ms"""
  ) { () =>
    program = Some(() => SlowElsewhere())
    programBodyTime = SlowElsewhere.cost
  }

  Given("""a 1 ms watchdog started by a startup reaction that then blocks 100 ms""") { () =>
    program = Some(() => Exclusive())
    programBodyTime = Exclusive.cost
  }

  Given("""a 15 ms watchdog started at startup and started again at 30 ms""") { () =>
    program = Some(() => Again())
  }

  Given("""the watchdog timer thread is blocked during the run""") { () =>
    blockTimerThread = true
  }

  When("""the watchdog program runs in fast mode until it stops""") { () =>
    runProgram(RunConfig(fast = true))
  }

  When("""the watchdog program runs in fast mode with keepalive and timeout {duration}""") {
    (d: Duration) => runProgram(RunConfig(fast = true, keepalive = true, timeout = Some(d)))
  }

  When("""the watchdog program runs in real time with keepalive and timeout {duration}""") {
    (d: Duration) => runProgram(RunConfig(keepalive = true, timeout = Some(d)))
  }

  When("""the watchdog program runs in real time with timeout {duration}""") { (d: Duration) =>
    val cfg = RunConfig(timeout = Some(d))
    if !blockTimerThread then runProgram(cfg)
    else
      // Every handler thread waits behind this task: no handler thread fires an expiry.
      val gate = CountDownLatch(1)
      Engine.watchdogTimer.execute(() => { val _ = gate.await(5, TimeUnit.SECONDS) })
      try runProgram(cfg)
      finally gate.countDown()
  }

  Then("""the watchdog fires only at {string} with {int} handler run(s) before""") {
    (t: String, n: Int) =>
      Steps.equal(run.valuesOf("main.fired"), at(t).map(_ -> n), "expiries")
  }

  Then("""the watchdog never fires""") { () =>
    Steps.equal(run.valuesOf("main.fired"), Vector.empty, "expiries")
  }

  Then("""only watchdog {string} fires, at {duration}""") { (n: String, d: Duration) =>
    Steps.equal(run.valuesOf("main.out"), Vector(Tag(d.toNanos, 0) -> n), "expiries")
  }

  Then("""the expiry reaction sees an elapsed time of 3 ms""") { () =>
    Steps.equal(run.valuesOf("main.out").map(_._2), Vector(3000000L), "elapsed at the expiry")
  }

  Then("""the program stops at 0 ms microstep 1 and the watchdog never fires""") { () =>
    Steps.equal(run.finalTag, Tag(0, 1), "final tag")
    Steps.equal(run.valuesOf("main.out"), Vector.empty, "expiries")
  }

  Then("""the watchdog fires at {string}""") { (t: String) =>
    Steps.equal(run.valuesOf("main.out").map(_._1), at(t), "expiry tags")
  }

  Then("""the run fails with an error that the watchdog {string}""") { (s: String) =>
    val text = failure.fold("")(SupervisionSteps.errorText)
    Steps.check(result.isEmpty, "the run succeeded")
    Steps.check(text.contains(s), s"error does not mention '$s': $text")
  }

  Then("""assembly fails because the watchdog handler effect {string}""") { (s: String) =>
    failure match
      case Some(e: AssemblyError) => Steps.check(e.errors.exists(_.contains(s)), s"${e.errors}")
      case other                  => throw AssertionError(s"no assembly error: $other")
  }

  Then("""the nested watcher first fires at 150 ms, after 1 or 2 handler runs""") { () =>
    // The start at 0 ms is the only one before Slow; its handler runs when physical time passes
    // 150 ms, while Slow's body takes until 350 ms. The late restart at 100 ms expires at 250 ms,
    // already passed: its handler may run before the reaction at 150 ms reads the count: 1 or 2.
    val done = run.valuesOf("main.s.done").map(_._2.asInstanceOf[Long])
    Steps.check(
      done.size == 1 && done.head > 150.ms.toNanos,
      s"the reaction elsewhere did not hold the loop past 150 ms: $done"
    )
    val fired = run.valuesOf("main.w.fired")
    Steps.check(fired.nonEmpty, run.trace.mkString("\n"))
    Steps.equal(fired.head._1, ms(150), "first expiry tag")
    Steps.check(Set[Any](1, 2).contains(fired.head._2), s"handler runs: $fired")
  }

  Then("""the expiry reaction sees the state the handler wrote after the startup reaction""") {
    () => Steps.equal(run.valuesOf("main.out"), Vector(ms(1) -> "handled"), "expiry output")
  }
