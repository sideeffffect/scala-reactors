// Generated from GenericTypeCheck.lf by reactors-lf. Do not edit.
package examples.conformance.generictypecheck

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

class TestCount[T](val start: Int = 1, val num_inputs: Int = 1) extends Reactor, TestCount.Body[T]:
  override def typeParams: Vector[String] = Vector("T")

object TestCount:
  trait Body[T] extends Reactor:
    val start: Int
    val num_inputs: Int
    paramNamed("start", "Int", start, "1")
    paramNamed("num_inputs", "Int", num_inputs, "1")
    val count = stateNamed[Int]("count", () => start, false, "Int", "start")
    val inputs_received = stateNamed[Int]("inputs_received", () => 0, false, "Int", "0")
    val in = inputNamed[T]("in", "T")
    reaction(in) {
      if in.get != count.get then throw AssertionError(s"Expected ${count.get}, got ${in.get}.")
      count.set(count.get + 1)
      inputs_received.set(inputs_received.get + 1)
    }
    reaction(shutdown) {
      if inputs_received.get != num_inputs then
        throw AssertionError(s"Expected $num_inputs inputs, got ${inputs_received.get}.")
    }

class GenericTypeCheck() extends Reactor, GenericTypeCheck.Body

object GenericTypeCheck:
  trait Body extends Reactor:
    val count = childNamed("count", Count())
    val testcount = childNamed("testcount", TestCount[Int](num_inputs = 4))
    connect(count.out, testcount.in)

object GenericTypeCheckMain:
  val config: RunConfig = RunConfig(timeout = Some(3.sec), fast = true)
  def program(): GenericTypeCheck = GenericTypeCheck()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
