// Generated from WatchdogBank.lf by reactors-lf. Do not edit.
package examples.conformance.watchdogbank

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
    }
    reaction(shutdown) {
      if cnt.get != 1 then throw AssertionError("Watchdog did not time out.")
    }

class WatchdogBank() extends Reactor, WatchdogBank.Body

object WatchdogBank:
  trait Body extends Reactor:
    val t = timerNamed("t", 2.sec, None)
    val w = bankNamed("w", 3)(_ => WithWatchdog())
    reaction(t) {

    }

object WatchdogBankMain:
  val config: RunConfig = RunConfig()
  def program(): WatchdogBank = WatchdogBank()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
