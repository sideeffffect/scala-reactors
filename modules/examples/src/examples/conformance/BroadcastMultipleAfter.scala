// Generated from BroadcastMultipleAfter.lf by reactors-lf. Do not edit.
package examples.conformance.broadcastmultipleafter

import reactors.*

class Source(val value: Int = 42) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val value: Int
    paramNamed("value", "Int", value, "42")
    val out = outputNamed[Int]("out", "Int")
    reaction(startup).effects(out) {
      out.set(value)
    }

class Destination(val bank_index: Int = 0) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val in = inputNamed[Int]("in", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      val expected = bank_index % 3 + 1
      if in.get != expected then throw AssertionError(s"Expected $expected, got ${in.get}.")
      if elapsed != 1.sec then throw AssertionError(s"Expected input after 1 s, got $elapsed.")
      received.set(true)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError(s"Destination $bank_index received no input!")
    }

class BroadcastMultipleAfter() extends Reactor, BroadcastMultipleAfter.Body

object BroadcastMultipleAfter:
  trait Body extends Reactor:
    val a1 = childNamed("a1", Source(value = 1))
    val a2 = childNamed("a2", Source(value = 2))
    val a3 = childNamed("a3", Source(value = 3))
    val b = bankNamed("b", 9)(bank_index => Destination(bank_index = bank_index))
    connectAll(Vector(a1.out, a2.out, a3.out), Vector(b.ports(_.in)), true, Some(1.sec), false)

object BroadcastMultipleAfterMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): BroadcastMultipleAfter = BroadcastMultipleAfter()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
