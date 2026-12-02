// Generated from EnclaveConnectionNoDelay.lf by reactors-lf. Do not edit.
package examples.conformance.enclaveconnectionnodelay

import reactors.*

class Src() extends Reactor, Src.Body

object Src:
  trait Body extends Reactor:
    val out = outputNamed[Int]("out", "Int")
    val t = timerNamed("t", 1.ms, None)
    reaction(t).effects(out) {
      out.set(42)
    }

class Sink() extends Reactor, Sink.Body

object Sink:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val check = stateNamed[Boolean]("check", () => false, false, "Boolean", "false")
    reaction(in) {
      if in.get != 42 then throw AssertionError("Expected 42.")
      if elapsedTag != Tag(1.ms.toNanos, 0) then throw AssertionError(s"Got it at $elapsedTag.")
      check.set(true)
    }
    reaction(shutdown) {
      if !check.get then throw AssertionError("No input.")
    }

class EnclaveConnectionNoDelay() extends Reactor, EnclaveConnectionNoDelay.Body

object EnclaveConnectionNoDelay:
  trait Body extends Reactor:
    val src = enclaveNamed("src", Src())
    val sink = childNamed("sink", Sink())
    connect(src.out, sink.in)

object EnclaveConnectionNoDelayMain:
  val config: RunConfig = RunConfig()
  def program(): EnclaveConnectionNoDelay = EnclaveConnectionNoDelay()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
