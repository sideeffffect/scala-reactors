// Generated from WatchdogMutex.lf by reactors-lf. Do not edit.
package examples.conformance.watchdogmutex

import reactors.*

class WatchdogMutex() extends Reactor, WatchdogMutex.Body

object WatchdogMutex:
  trait Body extends Reactor:
    val phase = stateNamed[String]("phase", () => "invalid", false, "String", "\"invalid\"")
    val t = timerNamed("t", 1.sec, None)
    val watch = watchdogNamed("watch", 1.ms) {
      if phase.get != "startup done" then throw AssertionError(s"Handler in phase ${phase.get}.")
      phase.set("handler done")
    }
    reaction(startup).effects(watch) {
      watch.start()
      phase.set("startup done")
    }
    reaction(watch) {
      if phase.get != "handler done" then throw AssertionError("Watchdog handler not finished.")
      phase.set("reaction done")
    }
    reaction(t) {
      if phase.get != "reaction done" then throw AssertionError("Watchdog did not expire.")
    }

object WatchdogMutexMain:
  val config: RunConfig = RunConfig()
  def program(): WatchdogMutex = WatchdogMutex()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
