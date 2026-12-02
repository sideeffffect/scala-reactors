// Generated from FullyConnectedAddressableAfter.lf by reactors-lf. Do not edit.
package examples.conformance.fullyconnectedaddressableafter

import reactors.*
import examples.conformance.fullyconnectedaddressable.Node

class FullyConnectedAddressableAfter(val num_nodes: Int = 4) extends Reactor, FullyConnectedAddressableAfter.Body

object FullyConnectedAddressableAfter:
  trait Body extends Reactor:
    val num_nodes: Int
    paramNamed("num_nodes", "Int", num_nodes, "4")
    val nodes1 = bankNamed("nodes1", num_nodes)(bank_index => Node(bank_index = bank_index, num_nodes = num_nodes))
    lfSource(nodes1.members, "width", "num_nodes")
    lfSource(nodes1.members, "arg:num_nodes", "num_nodes")
    val nodes2 = bankNamed("nodes2", num_nodes)(bank_index => Node(bank_index = bank_index, num_nodes = num_nodes))
    lfSource(nodes2.members, "width", "num_nodes")
    lfSource(nodes2.members, "arg:num_nodes", "num_nodes")
    connect(nodes1.ports(_.out), interleaved(nodes1.ports(_.in)), 200.ms)
    connect(interleaved(nodes2.ports(_.out)), nodes2.ports(_.in), 400.ms)

object FullyConnectedAddressableAfterMain:
  val config: RunConfig = RunConfig()
  def program(): FullyConnectedAddressableAfter = FullyConnectedAddressableAfter()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
