// Generated from EnclaveContainedToParent.lf by reactors-lf. Do not edit.
package examples.conformance.enclavecontainedtoparent

import reactors.*
import examples.conformance.lib.simpleenclave.EnclaveSink
import examples.conformance.lib.simpleenclave.EnclaveSource

class Container() extends Reactor, Container.Body

object Container:
  trait Body extends Reactor:
    val out = outputNamed[Long]("out", "Long")
    val e = enclaveNamed("e", EnclaveSource())
    connect(e.out, out, 50.ms)

class EnclaveContainedToParent() extends Reactor, EnclaveContainedToParent.Body

object EnclaveContainedToParent:
  trait Body extends Reactor:
    val c = childNamed("c", Container())
    val r = childNamed("r", EnclaveSink())
    connect(c.out, r.in)

object EnclaveContainedToParentMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec), fast = true)
  def program(): EnclaveContainedToParent = EnclaveContainedToParent()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
