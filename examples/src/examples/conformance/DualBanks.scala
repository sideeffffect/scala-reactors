// Generated from DualBanks.lf by reactors-lf. Do not edit.
package examples.conformance.dualbanks

import reactors.*

class Base(val bank_index: Int = 0) extends Reactor:
  paramNamed("bank_index", "Int", bank_index, "0")
  val I = inputNamed[Int]("I", "Int")
  val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
  reaction(shutdown) {
    if !received.get then throw AssertionError(s"Bank member $bank_index received no input.")
  }

class Hello() extends Base():
  reaction(I) {
    received.set(true)
  }

class World() extends Base():
  reaction(I) {
    received.set(true)
  }

class DualBanks() extends Reactor:
  val hellos = bankNamed("hellos", 3)(_ => Hello())
  val worlds = bankNamed("worlds", 3)(_ => World())
  reaction(startup).effects(hellos.ports(_.I), worlds.ports(_.I)) {
    for i <- 0 until hellos.width do hellos(i).I.set(1)
    for i <- 0 until worlds.width do worlds(i).I.set(1)
  }

object DualBanksMain:
  val config: RunConfig = RunConfig()
  def program(): DualBanks = DualBanks()
  def main(args: Array[String]): Unit = LfMain.run(program(), config, args)
