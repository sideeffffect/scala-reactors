package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

import java.util.concurrent.{CountDownLatch, TimeUnit}

/** Programs of `features/014-watchdogs`. */
object WatchdogSteps:

  /** Restarts its watchdog on every tick until `ticks` ticks; `fired` reports each expiry with the
    * number of handler runs so far.
    */
  final class Watcher(period: Duration, timeout: Duration, ticks: Int) extends Reactor:
    val t = timer(Duration.Zero, period)
    val n = state(0)
    val handled = state(0)
    val fired = output[Int]
    val w = watchdog(timeout)(handled.update(_ + 1))
    reaction(t).effects(w) {
      n.update(_ + 1)
      if n.get <= ticks then w.start()
    }
    reaction(w).effects(fired)(fired.set(handled.get))

  /** `w` is started at startup and stopped at 5 ms; `v` is started at startup with 7 ms extra. */
  final class StopAndExtra extends Reactor:
    val w = watchdog(10.ms)(())
    val v = watchdog(10.ms)(())
    val t = timer(5.ms)
    val keep = timer(50.ms) // an armed watchdog is no event
    val out = output[String]
    reaction(startup).effects(w, v) {
      w.start()
      v.start(extra = 7.ms)
    }
    reaction(t).effects(w)(w.stop())
    reaction(keep)(())
    reaction(w).effects(out)(out.set("w"))
    reaction(v).effects(out)(out.set("v"))

  /** Starts a 3 ms watchdog with the pure form; outputs the elapsed time of the expiry. */
  final class PureStart extends Reactor:
    val w = watchdog(3.ms)(())
    val keep = timer(50.ms)
    val out = output[Long]
    reaction(startup).effects(w).pure(_ => w.started())
    reaction(keep)(())
    reaction(w).effects(out).pure(v => out := v.elapsed.toNanos)

  /** A 3 ms watchdog started at startup and nothing else. */
  final class Alone extends Reactor:
    val w = watchdog(3.ms)(())
    val out = output[Int]
    reaction(startup).effects(w)(w.start())
    reaction(w).effects(out)(out.set(1))

  /** A reaction that starts (or stops) a watchdog it does not declare. */
  final class UndeclaredUse(stop: Boolean) extends Reactor:
    val w = watchdog(3.ms)(())
    reaction(startup)(if stop then w.stop() else w.start())

  /** A watchdog whose handler names an output port as its effect. */
  final class PortEffect extends Reactor:
    val out = output[Int]
    val w = watchdog(3.ms, out)(())

  /** A watchdog that `slow` blocks: a reaction elsewhere sleeps 400 ms at 250 ms. */
  final class Slow extends Reactor:
    val t = timer(250.ms)
    reaction(t)(Thread.sleep(400))

  final class SlowElsewhere extends Reactor:
    val w = child(Watcher(100.ms, 150.ms, 100))
    val s = child(Slow())

  /** The handler checks that the startup reaction (which sleeps 100 ms) has finished. */
  final class Exclusive extends Reactor:
    val phase = state("init")
    val out = output[String]
    val w = watchdog(1.ms) {
      if phase.get != "startup done" then throw AssertionError(s"handler during ${phase.get}")
      phase.set("handled")
    }
    reaction(startup).effects(w) {
      w.start()
      Thread.sleep(100)
      phase.set("startup done")
    }
    reaction(w).effects(out)(out.set(phase.get))

  /** Starts a 15 ms watchdog at startup and again at 30 ms, after it expired at 15 ms. */
  final class Again extends Reactor:
    val w = watchdog(15.ms)(())
    val t = timer(30.ms)
    val keep = timer(60.ms)
    val out = output[Int]
    reaction(startup).effects(w)(w.start())
    reaction(t).effects(w)(w.start())
    reaction(keep)(())
    reaction(w).effects(out)(out.set(1))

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
    """a watcher that restarts a 150 ms watchdog every 100 ms, and a reaction elsewhere that blocks 400 ms at 250 ms"""
  ) { () => program = Some(() => SlowElsewhere()) }

  Given("""a 1 ms watchdog started by a startup reaction that then blocks 100 ms""") { () =>
    program = Some(() => Exclusive())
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

  Then("""the nested watcher first fires at 350 ms, after 1 or 2 handler runs""") { () =>
    // Last timely restart at 200 ms: physical time passes 350 ms while Slow blocks. The late
    // restart at 300 ms runs after 450 ms of physical time, so its handler fires at once and may
    // run before the reaction at 350 ms reads the count: 1 or 2.
    val fired = run.valuesOf("main.w.fired")
    Steps.check(fired.nonEmpty, run.trace.mkString("\n"))
    Steps.equal(fired.head._1, ms(350), "first expiry tag")
    Steps.check(Set[Any](1, 2).contains(fired.head._2), s"handler runs: $fired")
  }

  Then("""the expiry reaction sees the state the handler wrote after the startup reaction""") {
    () => Steps.equal(run.valuesOf("main.out"), Vector(ms(1) -> "handled"), "expiry output")
  }
