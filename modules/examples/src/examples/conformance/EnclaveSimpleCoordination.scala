// Generated from EnclaveSimpleCoordination.lf by reactors-lf. Do not edit.
package examples.conformance.enclavesimplecoordination

import reactors.*

class E1() extends Reactor, E1.Body

object E1:
  trait Body extends Reactor:
    val out = outputNamed[Int]("out", "Int")
    val t = timerNamed("t", Duration.Zero, Some(100.ms))
    val cnt = stateNamed[Int]("cnt", () => 0, false, "Int", "0")
    reaction(t).effects(out) {
      Thread.sleep(10)
      out.set(cnt.get)
      cnt.set(cnt.get + 1)
    }

class E2() extends Reactor, E2.Body

object E2:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val t = timerNamed("t", 50.ms, Some(100.ms))
    val cnt = stateNamed[Int]("cnt", () => 0, false, "Int", "0")
    val received = stateNamed[Int]("received", () => 0, false, "Int", "0")
    reaction(in) {
      if in.get != cnt.get then throw AssertionError(s"Received ${in.get}, expected ${cnt.get}.")
      received.set(received.get + 1)
    }
    reaction(t) {
      if cnt.get != received.get - 1 then throw AssertionError(s"cnt ${cnt.get}, received ${received.get}.")
      cnt.set(cnt.get + 1)
    }

class EnclaveSimpleCoordination() extends Reactor, EnclaveSimpleCoordination.Body

object EnclaveSimpleCoordination:
  trait Body extends Reactor:
    val e1 = enclaveNamed("e1", E1())
    val e2 = enclaveNamed("e2", E2())
    connect(e1.out, e2.in, 10.ms)

object EnclaveSimpleCoordinationMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec), fast = true)
  def program(): EnclaveSimpleCoordination = EnclaveSimpleCoordination()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
