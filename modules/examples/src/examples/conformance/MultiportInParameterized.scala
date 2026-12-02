// Generated from MultiportInParameterized.lf by reactors-lf. Do not edit.
package examples.conformance.multiportinparameterized

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val t = timerNamed("t", Duration.Zero, Some(200.ms))
    val out = outputNamed[Int]("out", "Int")
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    reaction(t).effects(out) {
      out.set(s.get)
      s.set(s.get + 1)
    }

class Computation() extends Reactor, Computation.Body

object Computation:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val out = outputNamed[Int]("out", "Int")
    reaction(in).effects(out) {
      out.set(in.get)
    }

class Destination(val width: Int = 1) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "1")
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    val in = multiportNamed[Int]("in", "Int", true, width, "width")
    reaction(in) {
      val sum = (0 until in.width).map(i => in(i).get).sum
      if sum != s.get then throw AssertionError(s"Expected ${s.get}, got $sum.")
      s.set(s.get + 4)
    }
    reaction(shutdown) {
      if s.get == 0 then throw AssertionError("Destination received no input!")
    }

class MultiportInParameterized() extends Reactor, MultiportInParameterized.Body

object MultiportInParameterized:
  trait Body extends Reactor:
    val a = childNamed("a", Source())
    val t1 = childNamed("t1", Computation())
    val t2 = childNamed("t2", Computation())
    val t3 = childNamed("t3", Computation())
    val t4 = childNamed("t4", Computation())
    val b = childNamed("b", Destination(width = 4))
    connect(a.out, t1.in)
    connect(a.out, t2.in)
    connect(a.out, t3.in)
    connect(a.out, t4.in)
    connectAll(Vector(t1.out, t2.out, t3.out, t4.out), Vector(b.in), false, None, false)

object MultiportInParameterizedMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportInParameterized = MultiportInParameterized()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
