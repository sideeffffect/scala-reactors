// Generated from DualBanksMultiport.lf by reactors-lf. Do not edit.
package examples.conformance.dualbanksmultiport

import reactors.*

class Base(val bank_index: Int = 0) extends Reactor:
  paramNamed("bank_index", "Int", bank_index, "0")
  val I = multiportNamed[Int]("I", "Int", true, 2, "2")
  val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
  reaction(shutdown) {
    if !received.get then
      throw AssertionError(s"Bank member $bank_index did not receive all inputs.")
  }

class Hello() extends Base():
  reaction(I) {
    if I(0).isPresent && I(1).isPresent then received.set(true)
  }

class World() extends Base():
  reaction(I) {
    if I(0).isPresent && I(1).isPresent then received.set(true)
  }

class DualBanksMultiport() extends Reactor:
  val hellos = bankNamed("hellos", 3)(_ => Hello())
  val worlds = bankNamed("worlds", 3)(_ => World())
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
  def main(args: Array[String]): Unit = LfMain.run(program(), config, args)
