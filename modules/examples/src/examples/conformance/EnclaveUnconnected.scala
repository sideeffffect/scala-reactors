// Generated from EnclaveUnconnected.lf by reactors-lf. Do not edit.
package examples.conformance.enclaveunconnected

import reactors.*
import examples.conformance.lib.simpleenclave.EnclaveSink
import examples.conformance.lib.simpleenclave.EnclaveSource

class NormalSink() extends Reactor, NormalSink.Body

object NormalSink:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    reaction(in) {

    }

class NormalSource() extends Reactor, NormalSource.Body

object NormalSource:
  trait Body extends Reactor:
    val out = outputNamed[Int]("out", "Int")

class EnclaveUnconnected() extends Reactor, EnclaveUnconnected.Body

object EnclaveUnconnected:
  trait Body extends Reactor:
    val e1 = enclaveNamed("e1", EnclaveSource())
    val e2 = enclaveNamed("e2", EnclaveSink())
    val e3 = enclaveNamed("e3", EnclaveSource())
    val e4 = enclaveNamed("e4", EnclaveSource())
    val e6 = enclaveNamed("e6", NormalSink())
    val src = childNamed("src", NormalSource())
    val sink = childNamed("sink", NormalSink())
    connect(e1.out, e2.in, 50.ms)
    connect(src.out, sink.in)

object EnclaveUnconnectedMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec), fast = true)
  def program(): EnclaveUnconnected = EnclaveUnconnected()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
