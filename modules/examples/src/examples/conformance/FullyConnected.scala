// Generated from FullyConnected.lf by reactors-lf. Do not edit.
package examples.conformance.fullyconnected

import reactors.*

class Node(val num_nodes: Int = 4, val bank_index: Int = 0) extends Reactor, Node.Body

object Node:
  trait Body extends Reactor:
    val num_nodes: Int
    val bank_index: Int
    paramNamed("num_nodes", "Int", num_nodes, "4")
    paramNamed("bank_index", "Int", bank_index, "0")
    val in = multiportNamed[Int]("in", "Int", true, num_nodes, "num_nodes")
    val out = outputNamed[Int]("out", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(startup).effects(out) {
      out.set(bank_index)
    }
    reaction(in) {
      val count = in.presentChannels.size
      if count > 0 then received.set(true)
      if count != num_nodes then
        throw AssertionError(s"Received $count messages, expected $num_nodes.")
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("Received no input!")
    }

class FullyConnected(val num_nodes: Int = 4) extends Reactor, FullyConnected.Body

object FullyConnected:
  trait Body extends Reactor:
    val num_nodes: Int
    paramNamed("num_nodes", "Int", num_nodes, "4")
    val nodes = bankNamed("nodes", num_nodes)(bank_index => Node(bank_index = bank_index, num_nodes = num_nodes))
    lfSource(nodes.members, "width", "num_nodes")
    lfSource(nodes.members, "arg:num_nodes", "num_nodes")
    broadcast(nodes.ports(_.out), nodes.ports(_.in))

object FullyConnectedMain:
  val config: RunConfig = RunConfig()
  def program(): FullyConnected = FullyConnected()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
