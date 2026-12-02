// Generated from MultiportToHierarchy.lf by reactors-lf. Do not edit.
package examples.conformance.multiporttohierarchy

import reactors.*

class Source(val width: Int = 2) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "2")
    val t = timerNamed("t", Duration.Zero, Some(200.ms))
    val out = multiportNamed[Int]("out", "Int", false, width, "width")
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    reaction(t).effects(out) {
      for i <- 0 until 4 do
        out(i).set(s.get)
        s.set(s.get + 1)
    }

class Destination(val width: Int = 4) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val s = stateNamed[Int]("s", () => 6, false, "Int", "6")
    val in = multiportNamed[Int]("in", "Int", true, width, "width")
    reaction(in) {
      val sum = in.values.flatten.sum
      if sum != s.get then throw AssertionError(s"Expected ${s.get}, got $sum.")
      s.set(s.get + 16)
    }
    reaction(shutdown) {
      if s.get <= 6 then throw AssertionError("Destination received no input!")
    }

class Container(val width: Int = 4) extends Reactor, Container.Body

object Container:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val in = multiportNamed[Int]("in", "Int", true, width, "width")
    val dst = childNamed("dst", Destination())
    connect(in, dst.in)

class MultiportToHierarchy(val width: Int = 4) extends Reactor, MultiportToHierarchy.Body

object MultiportToHierarchy:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val a = childNamed("a", Source(width = width))
    lfSource(a, "arg:width", "width")
    val b = childNamed("b", Container(width = width))
    lfSource(b, "arg:width", "width")
    connect(a.out, b.in)

object MultiportToHierarchyMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportToHierarchy = MultiportToHierarchy()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
