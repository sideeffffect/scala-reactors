// Generated from MultiportFromReaction.lf by reactors-lf. Do not edit.
package examples.conformance.multiportfromreaction

import reactors.*

class Destination(val width: Int = 1) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "1")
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

class MultiportFromReaction(val width: Int = 4) extends Reactor, MultiportFromReaction.Body

object MultiportFromReaction:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val t = timerNamed("t", Duration.Zero, Some(200.ms))
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    val b = childNamed("b", Destination(width = width))
    lfSource(b, "arg:width", "width")
    reaction(t).effects(b.in) {
      for i <- 0 until b.in.width do
        if b.in(i).isPresent then throw AssertionError(s"b.in[$i] is present before set.")
        b.in(i).set(s.get)
        if !b.in(i).isPresent then throw AssertionError(s"b.in[$i] is absent after set.")
        if b.in(i).get != s.get then throw AssertionError(s"b.in[$i] does not read back.")
        s.set(s.get + 1)
    }

object MultiportFromReactionMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportFromReaction = MultiportFromReaction()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
