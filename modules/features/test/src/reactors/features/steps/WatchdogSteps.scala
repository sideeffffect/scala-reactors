package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

import java.util.concurrent.{CountDownLatch, TimeUnit}

/** Programs of `features/014-watchdogs`. */
object WatchdogSteps:
  export WatchdogReactors.*

  /** `main.s.work` of [[SlowElsewhere]] takes 300 ms. */
  val slowElsewhereCost: BodyTime =
    BodyTime.Virtual((f, _) => if f == "main.s.work" then 300.ms else Duration.Zero)

  /** `main.begin` of [[Exclusive]] takes 100 ms. */
  val exclusiveCost: BodyTime =
    BodyTime.Virtual((f, _) => if f == "main.begin" then 100.ms else Duration.Zero)

  /** A reaction that uses (`effect`) a watchdog it does not declare. */
  def undeclared(name: String, effect: String): String = Compile.checked(
    s"""final class $name extends Stateless:
       |  val w: Watchdog = Watchdog(3.ms)
       |  override def watchdogs = Vector(w)
       |  override def reactions = Vector(
       |    Reaction[S].on(startup)((s, _) => (s, $effect))
       |  )
       |""".stripMargin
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
    snippet = Some(WatchdogSteps.undeclared("UndeclaredStart", "w.started()"))
  }

  Given("""a reaction that stops a watchdog it does not declare as an effect""") { () =>
    snippet = Some(WatchdogSteps.undeclared("UndeclaredStop", "w.stopped"))
  }

  Given("""a watchdog whose handler declares an output port as its effect""") { () =>
    program = Some(() => PortEffect())
  }

  Given(
    """a watcher that restarts a 150 ms watchdog every 100 ms, and a reaction elsewhere whose body at 50 ms takes 300 ms"""
  ) { () =>
    program = Some(() => SlowElsewhere())
    programBodyTime = slowElsewhereCost
  }

  Given("""a 1 ms watchdog started by a startup reaction that then blocks 100 ms""") { () =>
    program = Some(() => Exclusive())
    programBodyTime = exclusiveCost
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
