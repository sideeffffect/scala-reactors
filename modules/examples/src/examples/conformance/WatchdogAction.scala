// Generated from WatchdogAction.lf by reactors-lf. Do not edit.
package examples.conformance.watchdogaction

import reactors.*

class Watcher(val timeout: Duration = 1500.ms) extends Reactor, Watcher.Body

object Watcher:
  trait Body extends Reactor:
    val timeout: Duration
    paramNamed("timeout", "time", timeout, "1500 ms")
    val t = timerNamed("t", 1.sec, Some(1.sec))
    val d = outputNamed[Int]("d", "Int")
    val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    val a = actionNamed[Unit]("a", false, Duration.Zero, None, Policy.Defer, "")
    val poodle = watchdogNamed("poodle", timeout, a) {
      count.set(count.get + 1)
      a.schedule()
    }
    lfSource(poodle, "timeout", "timeout")
    reaction(t).effects(poodle, d) {
      if elapsed < 2.sec then poodle.start()
      d.set(42)
    }
    reaction(a).effects(d) {
      if elapsedTag != Tag(2500.ms.toNanos, 1) then throw AssertionError(s"Action at $elapsedTag.")
      d.set(1)
    }
    reaction(shutdown) {
      if count.get != 1 then throw AssertionError(s"Expired ${count.get} times.")
    }

class WatchdogAction() extends Reactor, WatchdogAction.Body

object WatchdogAction:
  trait Body extends Reactor:
    val got = stateNamed[List[Int]]("got", () => Nil, false, "List[Int]", "{= Nil =}")
    val w = childNamed("w", Watcher())
    reaction(w.d) {
      got.set(got.get :+ w.d.get)
    }
    reaction(shutdown) {
      if got.get != List(42, 42, 1, 42) then throw AssertionError(s"Got ${got.get}.")
    }

object WatchdogActionMain:
  val config: RunConfig = RunConfig(timeout = Some(3.sec))
  def program(): WatchdogAction = WatchdogAction()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
