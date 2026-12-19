package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

import java.util.concurrent.{CountDownLatch, TimeUnit}
import reactors.features.steps.WatchdogStepsPrograms.*

/** Steps of `features/014-watchdogs`. */
trait WatchdogSteps extends World:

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
    Steps.rejected(
      undeclaredUseStatic(stop = false),
      "UndeclaredUse.this.w` is not included in the allowed capture set"
    )
    program = Some(() => WatchdogStepsDynamic.UndeclaredUse(stop = false))
  }

  Given("""a reaction that stops a watchdog it does not declare as an effect""") { () =>
    Steps.rejected(
      undeclaredUseStatic(stop = true),
      "UndeclaredUse.this.w` is not included in the allowed capture set"
    )
    program = Some(() => WatchdogStepsDynamic.UndeclaredUse(stop = true))
  }

  Given("""a watchdog whose handler declares an action of a child as its effect""") { () =>
    program = Some(() => ChildActionEffect())
  }

  Given(
    """a watcher that restarts a 150 ms watchdog every 100 ms, and a reaction elsewhere that blocks at 50 ms until the watchdog handler has run"""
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

  Then("""the nested watcher first fires at 150 ms, after 1 or 2 handler runs""") { () =>
    // The start at 0 ms is the only one before Slow blocks; its handler runs when physical time
    // passes 150 ms and so lets Slow go on. The late restart at 100 ms expires at 250 ms; its
    // handler runs before the reaction at 150 ms reads the count if the loop lags 100 ms: 1 or 2.
    Steps.equal(run.valuesOf("main.s.waited"), Vector(ms(50) -> true), "the handler ran")
    val fired = run.valuesOf("main.w.fired")
    Steps.check(fired.nonEmpty, run.trace.mkString("\n"))
    Steps.equal(fired.head._1, ms(150), "first expiry tag")
    Steps.check(Set[Any](1, 2).contains(fired.head._2), s"handler runs: $fired")
  }

  Then("""the expiry reaction sees the state the handler wrote after the startup reaction""") {
    () => Steps.equal(run.valuesOf("main.out"), Vector(ms(1) -> "handled"), "expiry output")
  }
