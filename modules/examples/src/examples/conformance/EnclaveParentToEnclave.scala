// Generated from EnclaveParentToEnclave.lf by reactors-lf. Do not edit.
package examples.conformance.enclaveparenttoenclave

import reactors.*

class E1() extends Reactor, E1.Body

object E1:
  trait Body extends Reactor:
    val out = outputNamed[Long]("out", "Long")
    val t = timerNamed("t", Duration.Zero, Some(100.ms))
    reaction(t).effects(out) {
      Thread.sleep(10)
      out.set(elapsed.toNanos)
    }

class R() extends Reactor, R.Body

object R:
  trait Body extends Reactor:
    val in1 = inputNamed[Long]("in1", "Long")
    val t = timerNamed("t", 75.ms, Some(100.ms))
    val inCnt = stateNamed[Int]("inCnt", () => 0, false, "Int", "0")
    val tCnt = stateNamed[Int]("tCnt", () => 0, false, "Int", "0")
    reaction(in1) {
      val exp = elapsed.toNanos - 50.ms.toNanos
      if in1.get != exp then throw AssertionError(s"Got ${in1.get}, expected $exp.")
      if inCnt.get != tCnt.get then throw AssertionError(s"inCnt ${inCnt.get} != tCnt ${tCnt.get}.")
      inCnt.set(inCnt.get + 1)
    }
    reaction(t) {
      if inCnt.get != tCnt.get + 1 then throw AssertionError("In1 did not fire before timer.")
      tCnt.set(tCnt.get + 1)
    }
    reaction(shutdown) {
      if inCnt.get != 10 || tCnt.get != 10 then throw AssertionError(s"inCnt ${inCnt.get}, tCnt ${tCnt.get}.")
    }

class EnclaveParentToEnclave() extends Reactor, EnclaveParentToEnclave.Body

object EnclaveParentToEnclave:
  trait Body extends Reactor:
    val e1 = childNamed("e1", E1())
    val r = enclaveNamed("r", R())
    connect(e1.out, r.in1, 50.ms)

object EnclaveParentToEnclaveMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec))
  def program(): EnclaveParentToEnclave = EnclaveParentToEnclave()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
