// Generated from Broadcast.lf by reactors-lf. Do not edit.
package examples.conformance.broadcast

import reactors.*

class Source() extends Reactor:
  val out = outputNamed[Int]("out", "Int")
  reaction(startup).effects(out) {
    out.set(42)
  }

class Destination(val bank_index: Int = 0) extends Reactor:
  paramNamed("bank_index", "Int", bank_index, "0")
  val in = inputNamed[Int]("in", "Int")
  val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
  reaction(in) {
    if in.get != 42 then throw AssertionError(s"Expected 42, got ${in.get}.")
    received.set(true)
  }
  reaction(shutdown) {
    if !received.get then throw AssertionError(s"Destination $bank_index received no input!")
  }

class Broadcast() extends Reactor:
  val a = childNamed("a", Source())
  val b = bankNamed("b", 4)(bank_index => Destination(bank_index = bank_index))
  broadcast(a.out, b.ports(_.in))

object BroadcastMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): Broadcast = Broadcast()
  def main(args: Array[String]): Unit = LfMain.run(program(), config, args)
