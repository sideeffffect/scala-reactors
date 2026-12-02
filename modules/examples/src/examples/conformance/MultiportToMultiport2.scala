// Generated from MultiportToMultiport2.lf by reactors-lf. Do not edit.
package examples.conformance.multiporttomultiport2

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
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("No input.")
    }

class MultiportToMultiport2(val width1: Int = 3, val width2: Int = 2, val width3: Int = 5) extends Reactor, MultiportToMultiport2.Body

object MultiportToMultiport2:
  trait Body extends Reactor:
    val width1: Int
    val width2: Int
    val width3: Int
    paramNamed("width1", "Int", width1, "3")
    paramNamed("width2", "Int", width2, "2")
    paramNamed("width3", "Int", width3, "5")
    val a1 = childNamed("a1", Source(width = width1))
    lfSource(a1, "arg:width", "width1")
    val a2 = childNamed("a2", Source(width = width2))
    lfSource(a2, "arg:width", "width2")
    val b = childNamed("b", Destination(width = width3))
    lfSource(b, "arg:width", "width3")
    connectAll(Vector(a1.out, a2.out), Vector(b.in), false, None, false)

object MultiportToMultiport2Main:
  val config: RunConfig = RunConfig()
  def program(): MultiportToMultiport2 = MultiportToMultiport2()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
