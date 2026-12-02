// Generated from WatchdogMultiple.lf by reactors-lf. Do not edit.
package examples.conformance.watchdogmultiple

import reactors.*

class WithWatchdog() extends Reactor, WithWatchdog.Body

object WithWatchdog:
  trait Body extends Reactor:
    val cnt = stateNamed[Int]("cnt", () => 0, false, "Int", "0")
    val watch = watchdogNamed("watch", 10.ms) {

    }
    reaction(startup).effects(watch) {
      watch.start()
    }
    reaction(watch) {
      cnt.set(cnt.get + 1)
      if elapsed != 10.ms then throw AssertionError(s"Watchdog triggered at $elapsed, expected 10 ms.")
    }
    reaction(shutdown) {
      if cnt.get != 1 then throw AssertionError("Watchdog did not time out.")
    }

class WatchdogMultiple() extends Reactor, WatchdogMultiple.Body

object WatchdogMultiple:
  trait Body extends Reactor:
    val t = timerNamed("t", 2.sec, None)
    val w1 = childNamed("w1", WithWatchdog())
    val w2 = childNamed("w2", WithWatchdog())
    reaction(t) {

    }

object WatchdogMultipleMain:
  val config: RunConfig = RunConfig()
  def program(): WatchdogMultiple = WatchdogMultiple()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
