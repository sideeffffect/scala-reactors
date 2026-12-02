// Generated from WatchdogRestartTerminated.lf by reactors-lf. Do not edit.
package examples.conformance.watchdogrestartterminated

import reactors.*

class WatchdogRestartTerminated() extends Reactor, WatchdogRestartTerminated.Body

object WatchdogRestartTerminated:
  trait Body extends Reactor:
    val n_timeouts = stateNamed[Int]("n_timeouts", () => 0, false, "Int", "0")
    val expected_trigger = stateNamed[Long]("expected_trigger", () => 0, false, "Long", "0")
    val t = timerNamed("t", 2.sec, None)
    val watch = watchdogNamed("watch", 1.ms) {
      n_timeouts.set(n_timeouts.get + 1)
    }
    reaction(startup).effects(watch) {
      watch.start()
      expected_trigger.set(tag.time + 1.ms.toNanos)
    }
    reaction(watch).effects(watch) {
      if expected_trigger.get != tag.time then
        throw AssertionError(s"Watchdog triggered at ${tag.time}, expected ${expected_trigger.get}.")
      if n_timeouts.get < 10 then
        watch.start()
        expected_trigger.set(tag.time + 1.ms.toNanos)
    }
    reaction(t) {
      if n_timeouts.get != 10 then throw AssertionError(s"Got ${n_timeouts.get} timeouts, expected 10.")
    }

object WatchdogRestartTerminatedMain:
  val config: RunConfig = RunConfig()
  def program(): WatchdogRestartTerminated = WatchdogRestartTerminated()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
