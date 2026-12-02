// Generated from BankToReaction.lf by reactors-lf. Do not edit.
package examples.conformance.banktoreaction

import reactors.*
import examples.conformance.lib.count.Count

class BankToReaction() extends Reactor, BankToReaction.Body

object BankToReaction:
  trait Body extends Reactor:
    val count = stateNamed[Int]("count", () => 1, false, "Int", "1")
    val s = bankNamed("s", 2)(_ => Count())
    reaction(s.ports(_.out)) {
      for i <- 0 until s.width do
        if s(i).out.get != count.get then
          throw AssertionError(s"Expected ${count.get}, got ${s(i).out.get}.")
      count.set(count.get + 1)
    }

object BankToReactionMain:
  val config: RunConfig = RunConfig(timeout = Some(5.sec), fast = true)
  def program(): BankToReaction = BankToReaction()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
