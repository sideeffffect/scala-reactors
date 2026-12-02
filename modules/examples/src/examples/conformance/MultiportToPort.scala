// Generated from MultiportToPort.lf by reactors-lf. Do not edit.
package examples.conformance.multiporttoport

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val out = multiportNamed[Int]("out", "Int", false, 2, "2")
    reaction(startup).effects(out) {
      for i <- 0 until out.width do out(i).set(i)
    }

class Destination(val expected: Int = 0) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val expected: Int
    paramNamed("expected", "Int", expected, "0")
    val in = inputNamed[Int]("in", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      received.set(true)
      if in.get != expected then throw AssertionError(s"Expected $expected, got ${in.get}.")
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("Destination received no input!")
    }

class MultiportToPort() extends Reactor, MultiportToPort.Body

object MultiportToPort:
  trait Body extends Reactor:
    val a = childNamed("a", Source())
    val b1 = childNamed("b1", Destination())
    val b2 = childNamed("b2", Destination(expected = 1))
    connectAll(Vector(a.out), Vector(b1.in, b2.in), false, None, false)

object MultiportToPortMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportToPort = MultiportToPort()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
