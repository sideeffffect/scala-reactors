// Generated from EnclaveShutdownCoordinated.lf by reactors-lf. Do not edit.
package examples.conformance.enclaveshutdowncoordinated

import reactors.*

class E1() extends Reactor, E1.Body

object E1:
  trait Body extends Reactor:
    val cnt = stateNamed[Int]("cnt", () => 0, false, "Int", "0")
    val t = timerNamed("t", Duration.Zero, Some(100.ms))
    val out = outputNamed[Long]("out", "Long")
    reaction(t).effects(out) {
      cnt.set(cnt.get + 1)
      out.set(elapsed.toNanos)
      if cnt.get == 5 then requestStop()
    }
    reaction(shutdown) {
      if cnt.get != 5 then throw AssertionError("E1 shut down prematurely.")
    }

class E2() extends Reactor, E2.Body

object E2:
  trait Body extends Reactor:
    val cnt = stateNamed[Int]("cnt", () => 0, false, "Int", "0")
    val in = inputNamed[Long]("in", "Long")
    val t = timerNamed("t", 50.ms, Some(100.ms))
    reaction(in) {

    }
    reaction(t) {
      cnt.set(cnt.get + 1)
    }
    reaction(shutdown) {
      if cnt.get != 4 then throw AssertionError(s"E2 shut down with cnt ${cnt.get}.")
      if elapsedTag != Tag(400.ms.toNanos, 1) then throw AssertionError(s"Stopped at $elapsedTag.")
    }

class EnclaveShutdownCoordinated() extends Reactor, EnclaveShutdownCoordinated.Body

object EnclaveShutdownCoordinated:
  trait Body extends Reactor:
    val e1 = enclaveNamed("e1", E1())
    val e2 = enclaveNamed("e2", E2())
    connect(e1.out, e2.in)

object EnclaveShutdownCoordinatedMain:
  val config: RunConfig = RunConfig()
  def program(): EnclaveShutdownCoordinated = EnclaveShutdownCoordinated()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
