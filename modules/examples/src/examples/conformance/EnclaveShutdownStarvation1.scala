// Generated from EnclaveShutdownStarvation1.lf by reactors-lf. Do not edit.
package examples.conformance.enclaveshutdownstarvation1

import reactors.*

class E(val id: Int = 0) extends Reactor, E.Body

object E:
  trait Body extends Reactor:
    val id: Int
    paramNamed("id", "Int", id, "0")
    reaction(startup) {

    }
    reaction(shutdown) {

    }

class EnclaveShutdownStarvation1() extends Reactor, EnclaveShutdownStarvation1.Body

object EnclaveShutdownStarvation1:
  trait Body extends Reactor:
    val e1 = enclaveNamed("e1", E(id = 0))
    val e2 = enclaveNamed("e2", E(id = 1))

object EnclaveShutdownStarvation1Main:
  val config: RunConfig = RunConfig()
  def program(): EnclaveShutdownStarvation1 = EnclaveShutdownStarvation1()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
