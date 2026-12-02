// Generated from MultiportMutableInput.lf by reactors-lf. Do not edit.
package examples.conformance.multiportmutableinput

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val out = multiportNamed[Int]("out", "Int", false, 2, "2")
    reaction(startup).effects(out) {
      out(0).set(21)
      out(1).set(42)
    }

class Print(val scale: Int = 1) extends Reactor, Print.Body

object Print:
  trait Body extends Reactor:
    val scale: Int
    paramNamed("scale", "Int", scale, "1")
    val in = multiportNamed[Int]("in", "Int", true, 2, "2")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      var expected = 42
      for j <- 0 until 2 do
        if in(j).get != expected then throw AssertionError(s"Expected $expected, got ${in(j).get}.")
        expected *= 2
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
    val in = multiportNamed[Int]("in", "Int", true, 2, "2")
    val out = multiportNamed[Int]("out", "Int", false, 2, "2")
    reaction(in).effects(out) {
      for j <- 0 until 2 do out(j).set(in(j).get * scale)
    }

class MultiportMutableInput() extends Reactor, MultiportMutableInput.Body

object MultiportMutableInput:
  trait Body extends Reactor:
    val s = childNamed("s", Source())
    val c = childNamed("c", Scale())
    val p = childNamed("p", Print(scale = 2))
    connect(s.out, c.in)
    connect(c.out, p.in)

object MultiportMutableInputMain:
  val config: RunConfig = RunConfig()
  def program(): MultiportMutableInput = MultiportMutableInput()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
