// Generated from MultiportToMultiportArray.lf by reactors-lf. Do not edit.
package examples.conformance.multiporttomultiportarray

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val t = timerNamed("t", Duration.Zero, Some(200.ms))
    val out = multiportNamed[Vector[Int]]("out", "Vector<Int>", false, 2, "2")
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    reaction(t).effects(out) {
      for i <- 0 until out.width do
        val base = s.get
        out(i).set(Vector(base, base + 1, base + 2))
        s.set(base + 3)
    }

class Destination() extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val s = stateNamed[Int]("s", () => 15, false, "Int", "15")
    val in = multiportNamed[Vector[Int]]("in", "Vector<Int>", true, 2, "2")
    reaction(in) {
      for i <- 0 until in.width do
        if !in(i).isPresent then throw AssertionError(s"Channel $i is absent.")
      val sum = (0 until in.width).map(i => in(i).get.sum).sum
      if sum != s.get then throw AssertionError(s"Expected ${s.get}, got $sum.")
      s.set(s.get + 36)
    }
    reaction(shutdown) {
      if s.get <= 15 then throw AssertionError("Destination received no input!")
    }

class MultiportToMultiportArray() extends Reactor, MultiportToMultiportArray.Body

object MultiportToMultiportArray:
  trait Body extends Reactor:
    val a = childNamed("a", Source())
    val b = childNamed("b", Destination())
    connect(a.out, b.in)

object MultiportToMultiportArrayMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportToMultiportArray = MultiportToMultiportArray()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
