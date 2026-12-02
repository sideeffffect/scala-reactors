// Generated from BankSelfBroadcast.lf by reactors-lf. Do not edit.
package examples.conformance.bankselfbroadcast

import reactors.*

class A(val bank_index: Int = 0) extends Reactor, A.Body

object A:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val in = multiportNamed[Int]("in", "Int", true, 4, "4")
    val out = outputNamed[Int]("out", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(startup).effects(out) {
      out.set(bank_index)
    }
    reaction(in) {
      for i <- 0 until in.width do
        if !in(i).isPresent then throw AssertionError(s"Reactor $bank_index channel $i is absent.")
        if in(i).get != i then throw AssertionError(s"Expected $i, got ${in(i).get}.")
        received.set(true)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("No inputs received.")
    }

class BankSelfBroadcast() extends Reactor, BankSelfBroadcast.Body

object BankSelfBroadcast:
  trait Body extends Reactor:
    val a = bankNamed("a", 4)(bank_index => A(bank_index = bank_index))
    broadcast(a.ports(_.out), a.ports(_.in))

object BankSelfBroadcastMain:
  val config: RunConfig = RunConfig()
  def program(): BankSelfBroadcast = BankSelfBroadcast()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
