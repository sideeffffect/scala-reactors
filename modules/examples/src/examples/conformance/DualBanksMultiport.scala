// Generated from DualBanksMultiport.lf by reactors-lf. Do not edit.
package examples.conformance.dualbanksmultiport

import reactors.*

class Base(val bank_index: Int = 0) extends Reactor, Base.Body

object Base:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val I = multiportNamed[Int]("I", "Int", true, 2, "2")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(shutdown) {
      if !received.get then
        throw AssertionError(s"Bank member $bank_index did not receive all inputs.")
    }

class Hello(val bank_index: Int = 0) extends Reactor, Hello.Body

object Hello:
  trait Body extends Reactor, Base.Body:
    reaction(I) {
      if I(0).isPresent && I(1).isPresent then received.set(true)
    }

class World(val bank_index: Int = 0) extends Reactor, World.Body

object World:
  trait Body extends Reactor, Base.Body:
    reaction(I) {
      if I(0).isPresent && I(1).isPresent then received.set(true)
    }

class DualBanksMultiport() extends Reactor, DualBanksMultiport.Body

object DualBanksMultiport:
  trait Body extends Reactor:
    val hellos = bankNamed("hellos", 3)(bank_index => Hello(bank_index = bank_index))
    val worlds = bankNamed("worlds", 3)(bank_index => World(bank_index = bank_index))
    reaction(startup).effects(hellos.ports(_.I), worlds.ports(_.I)) {
      for i <- 0 until hellos.width do
        hellos(i).I(0).set(1)
        hellos(i).I(1).set(1)
      for i <- 0 until worlds.width do
        worlds(i).I(0).set(1)
        worlds(i).I(1).set(1)
    }

object DualBanksMultiportMain:
  val config: RunConfig = RunConfig()
  def program(): DualBanksMultiport = DualBanksMultiport()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
