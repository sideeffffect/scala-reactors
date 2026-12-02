// Generated from ReactionToContainedBank.lf by reactors-lf. Do not edit.
package examples.conformance.reactiontocontainedbank

import reactors.*
import examples.conformance.lib.testcount.TestCount

class ReactionToContainedBank(val width: Int = 2) extends Reactor, ReactionToContainedBank.Body

object ReactionToContainedBank:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "2")
    val t = timerNamed("t", Duration.Zero, Some(100.ms))
    val count = stateNamed[Int]("count", () => 1, false, "Int", "1")
    val test = bankNamed("test", width)(_ => TestCount(num_inputs = 11))
    lfSource(test.members, "width", "width")
    reaction(t).effects(test.ports(_.in)) {
      for i <- 0 until width do test(i).in.set(count.get)
      count.set(count.get + 1)
    }

object ReactionToContainedBankMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec), fast = true)
  def program(): ReactionToContainedBank = ReactionToContainedBank()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
