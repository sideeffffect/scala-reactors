// Generated from SimpleEnclave.lf by reactors-lf. Do not edit.
package examples.conformance.lib.simpleenclave

import reactors.*

class EnclaveSink(val afterDelay: Duration = 50.ms, val timerPeriod: Duration = 100.ms, val timerOffset: Duration = 75.ms, val expectedInputs: Int = 10, val inputPeriod: Duration = 100.ms, val duration: Duration = 1.sec) extends Reactor, EnclaveSink.Body

object EnclaveSink:
  trait Body extends Reactor:
    val afterDelay: Duration
    val timerPeriod: Duration
    val timerOffset: Duration
    val expectedInputs: Int
    val inputPeriod: Duration
    val duration: Duration
    paramNamed("afterDelay", "time", afterDelay, "50 msec")
    paramNamed("timerPeriod", "time", timerPeriod, "100 msec")
    paramNamed("timerOffset", "time", timerOffset, "75 msec")
    paramNamed("expectedInputs", "Int", expectedInputs, "10")
    paramNamed("inputPeriod", "time", inputPeriod, "100 msec")
    paramNamed("duration", "time", duration, "1 sec")
    val in = inputNamed[Long]("in", "Long")
    val t = timerNamed("t", timerOffset, Some(timerPeriod))
    lfSource(t, "offset", "timerOffset")
    lfSource(t, "period", "timerPeriod")
    val inCnt = stateNamed[Int]("inCnt", () => 0, false, "Int", "0")
    val tCnt = stateNamed[Int]("tCnt", () => 0, false, "Int", "0")
    reaction(in) {
      val expected = elapsed.toNanos - afterDelay.toNanos
      if in.get != expected then throw AssertionError(s"EnclaveSink got ${in.get}, expected $expected.")
      if inCnt.get != tCnt.get then throw AssertionError(s"inCnt ${inCnt.get} != tCnt ${tCnt.get}.")
      inCnt.set(inCnt.get + 1)
    }
    reaction(t) {
      if inCnt.get != tCnt.get + 1 then throw AssertionError("In did not fire before timer.")
      tCnt.set(tCnt.get + 1)
    }
    reaction(shutdown) {
      val expectedT = ((duration.toNanos - timerOffset.toNanos) / timerPeriod.toNanos + 1).toInt
      if inCnt.get != expectedInputs then throw AssertionError(s"inCnt ${inCnt.get}, expected $expectedInputs.")
      if tCnt.get != expectedT then throw AssertionError(s"tCnt ${tCnt.get}, expected $expectedT.")
    }

class EnclaveSource(val timerPeriod: Duration = 100.ms, val timerOffset: Duration = 0.ms) extends Reactor, EnclaveSource.Body

object EnclaveSource:
  trait Body extends Reactor:
    val timerPeriod: Duration
    val timerOffset: Duration
    paramNamed("timerPeriod", "time", timerPeriod, "100 msec")
    paramNamed("timerOffset", "time", timerOffset, "0 msec")
    val out = outputNamed[Long]("out", "Long")
    val t = timerNamed("t", timerOffset, Some(timerPeriod))
    lfSource(t, "offset", "timerOffset")
    lfSource(t, "period", "timerPeriod")
    reaction(t).effects(out) {
      out.set(elapsed.toNanos)
    }
