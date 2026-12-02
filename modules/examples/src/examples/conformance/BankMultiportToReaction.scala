// Generated from BankMultiportToReaction.lf by reactors-lf. Do not edit.
package examples.conformance.bankmultiporttoreaction

import reactors.*
import examples.conformance.lib.count.Count

class DoubleCount() extends Reactor, DoubleCount.Body

object DoubleCount:
  trait Body extends Reactor:
    val out = multiportNamed[Int]("out", "Int", false, 2, "2")
    val c1 = childNamed("c1", Count())
    val c2 = childNamed("c2", Count())
    connectAll(Vector(c1.out, c2.out), Vector(out), false, None, false)

class BankMultiportToReaction() extends Reactor, BankMultiportToReaction.Body

object BankMultiportToReaction:
  trait Body extends Reactor:
    val count = stateNamed[Int]("count", () => 1, false, "Int", "1")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    val s = bankNamed("s", 2)(_ => DoubleCount())
    reaction(s.ports(_.out)) {
      for i <- 0 until s.width; j <- 0 until s(0).out.width do
        if s(i).out(j).isPresent then
          if count.get != s(i).out(j).get then
            throw AssertionError(s"Expected ${count.get}, got ${s(i).out(j).get}.")
          received.set(true)
      count.set(count.get + 1)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("No inputs present.")
    }

object BankMultiportToReactionMain:
  val config: RunConfig = RunConfig(timeout = Some(5.sec), fast = true)
  def program(): BankMultiportToReaction = BankMultiportToReaction()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
