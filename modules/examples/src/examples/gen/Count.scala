// Generated from Count.lf by reactors-lf. Do not edit.
package examples.gen

import reactors.*

class Count(val period: Duration = 1.sec) extends Reactor, Count.Body

object Count:
  trait Body extends Reactor:
    val period: Duration
    paramNamed("period", "time", period, "1 sec")
    val y = outputNamed[Int]("y", "Int")
    val t = timerNamed("t", Duration.Zero, Some(period))
    lfSource(t, "period", "period")
    val n = stateNamed[Int]("n", () => 0, false, "Int", "0")
    reaction(t).effects(y) {
      n.set(n.get + 1)
      y.set(n.get)
    }
