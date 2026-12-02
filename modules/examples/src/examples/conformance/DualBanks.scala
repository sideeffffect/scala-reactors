// Generated from DualBanks.lf by reactors-lf. Do not edit.
package examples.conformance.dualbanks

import reactors.*

class Base(val bank_index: Int = 0) extends Reactor, Base.Body

object Base:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val I = inputNamed[Int]("I", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(shutdown) {
      if !received.get then throw AssertionError(s"Bank member $bank_index received no input.")
    }

class Hello(val bank_index: Int = 0) extends Reactor, Hello.Body

object Hello:
  trait Body extends Reactor, Base.Body:
    reaction(I) {
      received.set(true)
    }

class World(val bank_index: Int = 0) extends Reactor, World.Body

object World:
  trait Body extends Reactor, Base.Body:
    reaction(I) {
      received.set(true)
    }

class DualBanks() extends Reactor, DualBanks.Body

object DualBanks:
  trait Body extends Reactor:
    val hellos = bankNamed("hellos", 3)(bank_index => Hello(bank_index = bank_index))
    val worlds = bankNamed("worlds", 3)(bank_index => World(bank_index = bank_index))
    reaction(startup).effects(hellos.ports(_.I), worlds.ports(_.I)) {
      for i <- 0 until hellos.width do hellos(i).I.set(1)
      for i <- 0 until worlds.width do worlds(i).I.set(1)
    }

object DualBanksMain:
  val config: RunConfig = RunConfig()
  def program(): DualBanks = DualBanks()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
