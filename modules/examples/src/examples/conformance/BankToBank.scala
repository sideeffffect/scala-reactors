// Generated from BankToBank.lf by reactors-lf. Do not edit.
package examples.conformance.banktobank

import reactors.*

class Source(val bank_index: Int = 0) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val t = timerNamed("t", Duration.Zero, Some(200.ms))
    val out = outputNamed[Int]("out", "Int")
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    reaction(t).effects(out) {
      out.set(s.get)
      s.set(s.get + bank_index)
    }

class Destination(val bank_index: Int = 0) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    val in = inputNamed[Int]("in", "Int")
    reaction(in) {
      if in.get != s.get then throw AssertionError(s"Expected ${s.get}, got ${in.get}.")
      s.set(s.get + bank_index)
    }
    reaction(shutdown) {
      if s.get == 0 && bank_index != 0 then
        throw AssertionError(s"Destination $bank_index received no input!")
    }

class BankToBank(val width: Int = 4) extends Reactor, BankToBank.Body

object BankToBank:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val a = bankNamed("a", width)(bank_index => Source(bank_index = bank_index))
    lfSource(a.members, "width", "width")
    val b = bankNamed("b", width)(bank_index => Destination(bank_index = bank_index))
    lfSource(b.members, "width", "width")
    connect(a.ports(_.out), b.ports(_.in))

object BankToBankMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): BankToBank = BankToBank()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
