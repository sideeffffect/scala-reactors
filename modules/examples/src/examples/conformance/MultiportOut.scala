// Generated from MultiportOut.lf by reactors-lf. Do not edit.
package examples.conformance.multiportout

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val t = timerNamed("t", Duration.Zero, Some(200.ms))
    val out = multiportNamed[Int]("out", "Int", false, 4, "4")
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    reaction(t).effects(out) {
      for i <- 0 until 4 do out(i).set(s.get)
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

class Destination() extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    val in = multiportNamed[Int]("in", "Int", true, 4, "4")
    reaction(in) {
      val sum = in.values.flatten.sum
      if sum != s.get then throw AssertionError(s"Expected ${s.get}, got $sum.")
      s.set(s.get + 4)
    }
    reaction(shutdown) {
      if s.get == 0 then throw AssertionError("Destination received no input!")
    }

class MultiportOut() extends Reactor, MultiportOut.Body

object MultiportOut:
  trait Body extends Reactor:
    val a = childNamed("a", Source())
    val t1 = childNamed("t1", Computation())
    val t2 = childNamed("t2", Computation())
    val t3 = childNamed("t3", Computation())
    val t4 = childNamed("t4", Computation())
    val b = childNamed("b", Destination())
    connectAll(Vector(a.out), Vector(t1.in, t2.in, t3.in, t4.in), false, None, false)
    connectAll(Vector(t1.out, t2.out, t3.out, t4.out), Vector(b.in), false, None, false)

object MultiportOutMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportOut = MultiportOut()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
