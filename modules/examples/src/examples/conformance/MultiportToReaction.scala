// Generated from MultiportToReaction.lf by reactors-lf. Do not edit.
package examples.conformance.multiporttoreaction

import reactors.*

class Source(val width: Int = 1) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "1")
    val t = timerNamed("t", Duration.Zero, Some(200.ms))
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    val out = multiportNamed[Int]("out", "Int", false, width, "width")
    reaction(t).effects(out) {
      for i <- 0 until out.width do
        out(i).set(s.get)
        s.set(s.get + 1)
    }

class MultiportToReaction() extends Reactor, MultiportToReaction.Body

object MultiportToReaction:
  trait Body extends Reactor:
    val s = stateNamed[Int]("s", () => 6, false, "Int", "6")
    val b = childNamed("b", Source(width = 4))
    reaction(b.out) {
      val sum = (0 until b.out.width).flatMap(i => if b.out(i).isPresent then Some(b.out(i).get) else None).sum
      if sum != s.get then throw AssertionError(s"Expected ${s.get}, got $sum.")
      s.set(s.get + 16)
    }
    reaction(shutdown) {
      if s.get <= 6 then throw AssertionError("No input received!")
    }

object MultiportToReactionMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportToReaction = MultiportToReaction()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
