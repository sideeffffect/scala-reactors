// Generated from EnclaveShutdownStarvation2.lf by reactors-lf. Do not edit.
package examples.conformance.enclaveshutdownstarvation2

import reactors.*

class E(val id: Int = 0) extends Reactor, E.Body

object E:
  trait Body extends Reactor:
    val id: Int
    paramNamed("id", "Int", id, "0")
    val a = actionNamed[Int]("a", false, 1.sec, None, Policy.Defer, "Int")
    val cnt = stateNamed[Int]("cnt", () => 0, false, "Int", "0")
    reaction(startup).effects(a) {
      if id == 0 then a.schedule(0)
    }
    reaction(a) {
      cnt.set(cnt.get + 1)
    }
    reaction(shutdown) {
      val exp = if id == 0 then 1 else 0
      if cnt.get != exp then throw AssertionError(s"Enclave $id: cnt ${cnt.get}.")
    }

class EnclaveShutdownStarvation2() extends Reactor, EnclaveShutdownStarvation2.Body

object EnclaveShutdownStarvation2:
  trait Body extends Reactor:
    val e1 = enclaveNamed("e1", E(id = 0))
    val e2 = enclaveNamed("e2", E(id = 1))

object EnclaveShutdownStarvation2Main:
  val config: RunConfig = RunConfig()
  def program(): EnclaveShutdownStarvation2 = EnclaveShutdownStarvation2()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
