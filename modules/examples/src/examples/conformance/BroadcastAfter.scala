// Generated from BroadcastAfter.lf by reactors-lf. Do not edit.
package examples.conformance.broadcastafter

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val out = outputNamed[Int]("out", "Int")
    reaction(startup).effects(out) {
      out.set(42)
    }

class Destination(val bank_index: Int = 0) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val in = inputNamed[Int]("in", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      if in.get != 42 then throw AssertionError(s"Expected 42, got ${in.get}.")
      if elapsed != 1.sec then throw AssertionError(s"Expected input after 1 s, got $elapsed.")
      received.set(true)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError(s"Destination $bank_index received no input!")
    }

class BroadcastAfter() extends Reactor, BroadcastAfter.Body

object BroadcastAfter:
  trait Body extends Reactor:
    val a = childNamed("a", Source())
    val b = bankNamed("b", 4)(bank_index => Destination(bank_index = bank_index))
    connectAll(Vector(a.out), Vector(b.ports(_.in)), true, Some(1.sec), false)

object BroadcastAfterMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): BroadcastAfter = BroadcastAfter()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
