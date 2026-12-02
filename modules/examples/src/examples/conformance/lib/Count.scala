// Generated from Count.lf by reactors-lf. Do not edit.
package examples.conformance.lib.count

import reactors.*

class Count(val offset: Duration = Duration.Zero, val period: Duration = 1.sec) extends Reactor, Count.Body

object Count:
  trait Body extends Reactor:
    val offset: Duration
    val period: Duration
    paramNamed("offset", "time", offset, "0")
    paramNamed("period", "time", period, "1 sec")
    val count = stateNamed[Int]("count", () => 1, false, "Int", "1")
    val out = outputNamed[Int]("out", "Int")
    val t = timerNamed("t", offset, Some(period))
    lfSource(t, "offset", "offset")
    lfSource(t, "period", "period")
    reaction(t).effects(out) {
      out.set(count.get)
      count.set(count.get + 1)
    }
