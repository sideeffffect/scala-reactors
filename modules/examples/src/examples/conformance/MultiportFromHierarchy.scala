// Generated from MultiportFromHierarchy.lf by reactors-lf. Do not edit.
package examples.conformance.multiportfromhierarchy

import reactors.*

class Source(val width: Int = 3) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "3")
    val t = timerNamed("t", Duration.Zero, Some(200.ms))
    val out = multiportNamed[Int]("out", "Int", false, width, "width")
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    reaction(t).effects(out) {
      for i <- 0 until out.width do
        out(i).set(s.get)
        s.set(s.get + 1)
    }

class Destination(val width: Int = 3) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "3")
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

class Container(val width: Int = 3) extends Reactor, Container.Body

object Container:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "3")
    val out = multiportNamed[Int]("out", "Int", false, width, "width")
    val src = childNamed("src", InsideContainer(width = width))
    lfSource(src, "arg:width", "width")
    connect(src.out, out)

class InsideContainer(val width: Int = 3) extends Reactor, InsideContainer.Body

object InsideContainer:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "3")
    val out = multiportNamed[Int]("out", "Int", false, width, "width")
    val src = childNamed("src", Source(width = width))
    lfSource(src, "arg:width", "width")
    connect(src.out, out)

class MultiportFromHierarchy(val width: Int = 4) extends Reactor, MultiportFromHierarchy.Body

object MultiportFromHierarchy:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val a = childNamed("a", Container(width = width))
    lfSource(a, "arg:width", "width")
    val b = childNamed("b", Destination(width = width))
    lfSource(b, "arg:width", "width")
    connect(a.out, b.in)

object MultiportFromHierarchyMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportFromHierarchy = MultiportFromHierarchy()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
