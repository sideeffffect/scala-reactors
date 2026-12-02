// Generated from TestCountMultiport.lf by reactors-lf. Do not edit.
package examples.conformance.lib.testcountmultiport

import reactors.*

class TestCountMultiport(val start: Int = 1, val stride: Int = 1, val num_inputs: Int = 1, val width: Int = 2) extends Reactor, TestCountMultiport.Body

object TestCountMultiport:
  trait Body extends Reactor:
    val start: Int
    val stride: Int
    val num_inputs: Int
    val width: Int
    paramNamed("start", "Int", start, "1")
    paramNamed("stride", "Int", stride, "1")
    paramNamed("num_inputs", "Int", num_inputs, "1")
    paramNamed("width", "Int", width, "2")
    val count = stateNamed[Int]("count", () => start, false, "Int", "start")
    val inputs_received = stateNamed[Int]("inputs_received", () => 0, false, "Int", "0")
    val in = multiportNamed[Int]("in", "Int", true, width, "width")
    reaction(in) {
      for i <- 0 until in.width do
        if !in(i).isPresent then throw AssertionError(s"No input on channel $i.")
        if in(i).get != count.get then
          throw AssertionError(s"Expected ${count.get} on channel $i, got ${in(i).get}.")
        count.set(count.get + stride)
      inputs_received.set(inputs_received.get + 1)
    }
    reaction(shutdown) {
      if inputs_received.get != num_inputs then
        throw AssertionError(s"Expected $num_inputs inputs, got ${inputs_received.get}.")
    }
