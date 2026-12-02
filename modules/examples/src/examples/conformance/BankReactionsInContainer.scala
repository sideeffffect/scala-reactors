// Generated from BankReactionsInContainer.lf by reactors-lf. Do not edit.
package examples.conformance.bankreactionsincontainer

import reactors.*

class R(val bank_index: Int = 0) extends Reactor, R.Body

object R:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val out = multiportNamed[Int]("out", "Int", false, 2, "2")
    val in = multiportNamed[Int]("in", "Int", true, 2, "2")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(startup).effects(out) {
      for i <- 0 until out.width do out(i).set(bank_index * 2 + i)
    }
    reaction(in) {
      for i <- 0 until in.width do
        if in(i).isPresent then
          received.set(true)
          if in(i).get != bank_index * 2 + i then
            throw AssertionError(s"Expected ${bank_index * 2 + i}, got ${in(i).get}.")
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("Received no input.")
    }

class BankReactionsInContainer() extends Reactor, BankReactionsInContainer.Body

object BankReactionsInContainer:
  trait Body extends Reactor:
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    val s = bankNamed("s", 2)(bank_index => R(bank_index = bank_index))
    reaction(startup).effects(s.ports(_.in)) {
      var count = 0
      for i <- 0 until s.width; j <- 0 until s(i).in.width do
        s(i).in(j).set(count)
        count += 1
    }
    reaction(s.ports(_.out)) {
      for j <- 0 until s.width; i <- 0 until s(j).out.width do
        if s(j).out(i).isPresent then
          received.set(true)
          if s(j).out(i).get != j * 2 + i then
            throw AssertionError(s"Expected ${j * 2 + i}, got ${s(j).out(i).get}.")
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("Received no input.")
    }

object BankReactionsInContainerMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec))
  def program(): BankReactionsInContainer = BankReactionsInContainer()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
