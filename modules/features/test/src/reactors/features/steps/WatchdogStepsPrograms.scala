package reactors.features.steps

import language.experimental.captureChecking

import java.util.concurrent.{CountDownLatch, TimeUnit}

import reactors.cap.*

object WatchdogStepsPrograms:

  /** Restarts its watchdog on every tick until `ticks` ticks; `fired` reports each expiry with the
    * number of handler runs so far. Each handler run opens `ran`.
    */
  final class Watcher(
      period: Duration,
      timeout: Duration,
      ticks: Int,
      ran: CountDownLatch = CountDownLatch(0)
  ) extends Reactor:
    val t: Timer^ = timer(Duration.Zero, period)
    val n: State.Of[Int, this.type]^ = state(0)
    val handled: State.Of[Int, this.type]^ = state(0)
    val fired: Output[Int]^ = output[Int]
    val w: Watchdog^ = watchdog(timeout).writes(handled) {
      handled.update(_ + 1)
      ran.countDown()
    }
    reaction(t).writes(n).effects(w) {
      n.update(_ + 1)
      if n.get <= ticks then w.start()
    }
    reaction(w).reads(handled).effects(fired)(fired.set(handled.get))

  /** `w` is started at startup and stopped at 5 ms; `v` is started at startup with 7 ms extra. */
  final class StopAndExtra extends Reactor:
    val w: Watchdog^ = watchdog(10.ms)(())
    val v: Watchdog^ = watchdog(10.ms)(())
    val t: Timer^ = timer(5.ms)
    val keep: Timer^ = timer(50.ms) // an armed watchdog is no event
    val out: Output[String]^ = output[String]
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
    val w: Watchdog^ = watchdog(3.ms)(())
    val keep: Timer^ = timer(50.ms)
    val out: Output[Long]^ = output[Long]
    reaction(startup).effects(w).pure(w.started())
    reaction(keep)(())
    reaction(w).effects(out).pure(out := elapsed.toNanos)

  /** A 3 ms watchdog started at startup and nothing else. */
  final class Alone extends Reactor:
    val w: Watchdog^ = watchdog(3.ms)(())
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(w)(w.start())
    reaction(w).effects(out)(out.set(1))

  /** The watchdog of [[WatchdogStepsDynamic.UndeclaredUse]] (a static watchdog needs capture
    * checking).
    */
  abstract class UndeclaredUseBase extends Reactor:
    val w: Watchdog^ = watchdog(3.ms)(())

  /** Static form of [[WatchdogStepsDynamic.UndeclaredUse]]: does not compile. */
  def undeclaredUseStatic(stop: Boolean): String =
    s"""class UndeclaredUse extends Reactor:
       |  val w: Watchdog^ = watchdog(3.ms)(())
       |  reaction(startup)(w.${if stop then "stop" else "start"}())
       |""".stripMargin

  /** A reactor with an action. */
  final class WithAction extends Reactor:
    val a: LogicalAction[Int]^ = logicalAction[Int]()

  /** A watchdog whose handler names an action of a child as its effect (a port does not compile:
    * handler effects are typed `Action[?]`).
    */
  final class ChildActionEffect extends Reactor:
    val c: WithAction^ = child(WithAction())
    val w: Watchdog^ = watchdog(3.ms).effects(c.a)(())

  /** A reaction elsewhere that blocks at 50 ms until `ran` opens (at most 5 s; `waited` tells
    * whether it opened).
    */
  final class Slow(ran: CountDownLatch) extends Reactor:
    val t: Timer^ = timer(50.ms)
    val waited: Output[Boolean]^ = output[Boolean]
    reaction(t).effects(waited)(waited.set(ran.await(5, TimeUnit.SECONDS)))

  /** The watcher's restart at 100 ms waits behind `Slow`, which waits for the watcher's handler:
    * the start at 0 ms expires at 150 ms whatever the load of the machine.
    */
  final class SlowElsewhere extends Reactor:
    private val ran = CountDownLatch(1)
    val w: Watcher^ = child(Watcher(100.ms, 150.ms, 100, ran))
    val s: Slow^ = child(Slow(ran))

  /** The handler checks that the startup reaction (which sleeps 100 ms) has finished. */
  final class Exclusive extends Reactor:
    val phase: State.Of[String, this.type]^ = state("init")
    val out: Output[String]^ = output[String]
    val w: Watchdog^ = watchdog(1.ms).writes(phase) {
      if phase.get != "startup done" then throw AssertionError(s"handler during ${phase.get}")
      phase.set("handled")
    }
    reaction(startup).writes(phase).effects(w).withPhysicalTime {
      w.start()
      sleep(100.ms)
      phase.set("startup done")
    }
    reaction(w).reads(phase).effects(out)(out.set(phase.get))

  /** Starts a 15 ms watchdog at startup and again at 30 ms, after it expired at 15 ms. */
  final class Again extends Reactor:
    val w: Watchdog^ = watchdog(15.ms)(())
    val t: Timer^ = timer(30.ms)
    val keep: Timer^ = timer(60.ms)
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(w)(w.start())
    reaction(t).effects(w)(w.start())
    reaction(keep)(())
    reaction(w).effects(out)(out.set(1))
