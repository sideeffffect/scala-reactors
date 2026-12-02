// Generated from FullyConnectedAddressable.lf by reactors-lf. Do not edit.
package examples.conformance.fullyconnectedaddressable

import reactors.*

class Node(val num_nodes: Int = 4, val bank_index: Int = 0) extends Reactor, Node.Body

object Node:
  trait Body extends Reactor:
    val num_nodes: Int
    val bank_index: Int
    paramNamed("num_nodes", "Int", num_nodes, "4")
    paramNamed("bank_index", "Int", bank_index, "0")
    val in = multiportNamed[Int]("in", "Int", true, num_nodes, "num_nodes")
    val out = multiportNamed[Int]("out", "Int", false, num_nodes, "num_nodes")
    val received = stateNamed[Int]("received", () => 0, false, "Int", "0")
    val triggered = stateNamed[Boolean]("triggered", () => false, false, "Boolean", "false")
    reaction(startup).effects(out) {
      out((bank_index + 1) % num_nodes).set(bank_index)
    }
    reaction(in) {
      triggered.set(true)
      val present = in.presentChannels
      present.foreach(i => received.set(in(i).get))
      val expected = if bank_index == 0 then num_nodes - 1 else bank_index - 1
      if present.size != 1 then
        throw AssertionError(s"Received ${present.size} messages, but expecting only one!")
      if received.get != expected then
        throw AssertionError(s"Received ${received.get}, but expected $expected!")
    }
    reaction(shutdown) {
      if !triggered.get then throw AssertionError("Received no input!")
    }

class FullyConnectedAddressable(val num_nodes: Int = 4) extends Reactor, FullyConnectedAddressable.Body

object FullyConnectedAddressable:
  trait Body extends Reactor:
    val num_nodes: Int
    paramNamed("num_nodes", "Int", num_nodes, "4")
    val nodes1 = bankNamed("nodes1", num_nodes)(bank_index => Node(bank_index = bank_index, num_nodes = num_nodes))
    lfSource(nodes1.members, "width", "num_nodes")
    lfSource(nodes1.members, "arg:num_nodes", "num_nodes")
    val nodes2 = bankNamed("nodes2", num_nodes)(bank_index => Node(bank_index = bank_index, num_nodes = num_nodes))
    lfSource(nodes2.members, "width", "num_nodes")
    lfSource(nodes2.members, "arg:num_nodes", "num_nodes")
    connect(nodes1.ports(_.out), interleaved(nodes1.ports(_.in)))
    connect(interleaved(nodes2.ports(_.out)), nodes2.ports(_.in))

object FullyConnectedAddressableMain:
  val config: RunConfig = RunConfig()
  def program(): FullyConnectedAddressable = FullyConnectedAddressable()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
