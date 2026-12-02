// Generated from ReactionToContainedBankMultiport.lf by reactors-lf. Do not edit.
package examples.conformance.reactiontocontainedbankmultiport

import reactors.*
import examples.conformance.lib.testcountmultiport.TestCountMultiport

class ReactionToContainedBankMultiport(val width: Int = 2) extends Reactor, ReactionToContainedBankMultiport.Body

object ReactionToContainedBankMultiport:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "2")
    val t = timerNamed("t", Duration.Zero, Some(100.ms))
    val count = stateNamed[Int]("count", () => 1, false, "Int", "1")
    val test = bankNamed("test", width)(_ => TestCountMultiport(num_inputs = 11, width = width))
    lfSource(test.members, "width", "width")
    lfSource(test.members, "arg:width", "width")
    reaction(t).effects(test.ports(_.in)) {
      for i <- 0 until width do
        for j <- 0 until width do test(j).in(i).set(count.get)
        count.set(count.get + 1)
    }

object ReactionToContainedBankMultiportMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec), fast = true)
  def program(): ReactionToContainedBankMultiport = ReactionToContainedBankMultiport()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
