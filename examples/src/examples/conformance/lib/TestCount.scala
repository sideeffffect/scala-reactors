// Generated from TestCount.lf by reactors-lf. Do not edit.
package examples.conformance.lib.testcount

import reactors.*

class TestCount(val start: Int = 1, val stride: Int = 1, val num_inputs: Int = 1) extends Reactor, TestCount.Body

object TestCount:
  trait Body extends Reactor:
    val start: Int
    val stride: Int
    val num_inputs: Int
    paramNamed("start", "Int", start, "1")
    paramNamed("stride", "Int", stride, "1")
    paramNamed("num_inputs", "Int", num_inputs, "1")
    val count = stateNamed[Int]("count", () => start, false, "Int", "start")
    val inputs_received = stateNamed[Int]("inputs_received", () => 0, false, "Int", "0")
    val in = inputNamed[Int]("in", "Int")
    reaction(in) {
      if in.get != count.get then throw AssertionError(s"Expected ${count.get}, got ${in.get}.")
      count.set(count.get + stride)
      inputs_received.set(inputs_received.get + 1)
    }
    reaction(shutdown) {
      if inputs_received.get != num_inputs then
        throw AssertionError(s"Expected $num_inputs inputs, got ${inputs_received.get}.")
    }
