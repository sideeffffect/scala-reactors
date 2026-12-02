// Generated from EnclaveToParent.lf by reactors-lf. Do not edit.
package examples.conformance.enclavetoparent

import reactors.*
import examples.conformance.lib.simpleenclave.EnclaveSink
import examples.conformance.lib.simpleenclave.EnclaveSource

class EnclaveToParent() extends Reactor, EnclaveToParent.Body

object EnclaveToParent:
  trait Body extends Reactor:
    val e1 = enclaveNamed("e1", EnclaveSource())
    val r1 = childNamed("r1", EnclaveSink())
    val r3 = childNamed("r3", EnclaveSink())
    connect(e1.out, r1.in, 50.ms)
    connect(e1.out, r3.in, 50.ms)

object EnclaveToParentMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec), fast = true)
  def program(): EnclaveToParent = EnclaveToParent()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
