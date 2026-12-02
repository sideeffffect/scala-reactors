// Generated from EnclaveWithParameters.lf by reactors-lf. Do not edit.
package examples.conformance.enclavewithparameters

import reactors.*

class Enclave(val p1: Int = 0, val p2: Int = 0, val p3: Int = 0) extends Reactor, Enclave.Body

object Enclave:
  trait Body extends Reactor:
    val p1: Int
    val p2: Int
    val p3: Int
    paramNamed("p1", "Int", p1, "0")
    paramNamed("p2", "Int", p2, "0")
    paramNamed("p3", "Int", p3, "0")
    reaction(startup) {
      if p1 != 42 || p2 != 43 || p3 != 44 then throw AssertionError("Parameters were not forwarded.")
    }

class EnclaveWithParameters() extends Reactor, EnclaveWithParameters.Body

object EnclaveWithParameters:
  trait Body extends Reactor:
    val e = enclaveNamed("e", Enclave(p1 = 42, p2 = 43, p3 = 44))

object EnclaveWithParametersMain:
  val config: RunConfig = RunConfig(timeout = Some(1.ms), fast = true)
  def program(): EnclaveWithParameters = EnclaveWithParameters()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
