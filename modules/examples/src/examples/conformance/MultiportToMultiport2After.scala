// Generated from MultiportToMultiport2After.lf by reactors-lf. Do not edit.
package examples.conformance.multiporttomultiport2after

import reactors.*

class Source(val width: Int = 2) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "2")
    val out = multiportNamed[Int]("out", "Int", false, width, "width")
    reaction(startup).effects(out) {
      for i <- 0 until out.width do out(i).set(i)
    }

class Destination(val width: Int = 2) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "2")
    val in = multiportNamed[Int]("in", "Int", true, width, "width")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      for i <- 0 until in.width do
        if in(i).isPresent then
          received.set(true)
          if in(i).get != i % 3 then throw AssertionError(s"Expected ${i % 3}, got ${in(i).get}.")
      if elapsed != 1.sec then throw AssertionError(s"Expected input after 1 s, got $elapsed.")
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("No input.")
    }

class MultiportToMultiport2After() extends Reactor, MultiportToMultiport2After.Body

object MultiportToMultiport2After:
  trait Body extends Reactor:
    val a1 = childNamed("a1", Source(width = 3))
    val a2 = childNamed("a2", Source(width = 2))
    val b = childNamed("b", Destination(width = 5))
    connectAll(Vector(a1.out, a2.out), Vector(b.in), false, Some(1.sec), false)

object MultiportToMultiport2AfterMain:
  val config: RunConfig = RunConfig()
  def program(): MultiportToMultiport2After = MultiportToMultiport2After()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
