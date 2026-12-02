// Generated from MultiportMutableInputArray.lf by reactors-lf. Do not edit.
package examples.conformance.multiportmutableinputarray

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val out = multiportNamed[Vector[Int]]("out", "Vector<Int>", false, 2, "2")
    reaction(startup).effects(out) {
      out(0).set(Vector(0, 1, 2))
      out(1).set(Vector(3, 4, 5))
    }

class Print(val scale: Int = 1) extends Reactor, Print.Body

object Print:
  trait Body extends Reactor:
    val scale: Int
    paramNamed("scale", "Int", scale, "1")
    val in = multiportNamed[Vector[Int]]("in", "Vector<Int>", true, 2, "2")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      val all = (0 until 2).flatMap(j => in(j).get)
      if all != (0 until 6).map(_ * scale) then throw AssertionError(s"Got $all.")
      received.set(true)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("No input.")
    }

class Scale(val scale: Int = 2) extends Reactor, Scale.Body

object Scale:
  trait Body extends Reactor:
    val scale: Int
    paramNamed("scale", "Int", scale, "2")
    val in = multiportNamed[Vector[Int]]("in", "Vector<Int>", true, 2, "2")
    val out = multiportNamed[Vector[Int]]("out", "Vector<Int>", false, 2, "2")
    reaction(in).effects(out) {
      for j <- 0 until in.width do
        if in(j).isPresent then out(j).set(in(j).get.map(_ * scale))
    }

class MultiportMutableInputArray() extends Reactor, MultiportMutableInputArray.Body

object MultiportMutableInputArray:
  trait Body extends Reactor:
    val s = childNamed("s", Source())
    val c = childNamed("c", Scale())
    val p = childNamed("p", Print(scale = 2))
    connect(s.out, c.in)
    connect(c.out, p.in)

object MultiportMutableInputArrayMain:
  val config: RunConfig = RunConfig()
  def program(): MultiportMutableInputArray = MultiportMutableInputArray()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
