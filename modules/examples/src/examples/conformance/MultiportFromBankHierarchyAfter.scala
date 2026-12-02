// Generated from MultiportFromBankHierarchyAfter.lf by reactors-lf. Do not edit.
package examples.conformance.multiportfrombankhierarchyafter

import reactors.*
import examples.conformance.multiportfrombank.Destination
import examples.conformance.multiportfrombankhierarchy.Container

class MultiportFromBankHierarchyAfter() extends Reactor, MultiportFromBankHierarchyAfter.Body

object MultiportFromBankHierarchyAfter:
  trait Body extends Reactor:
    val a = childNamed("a", Container(port_width = 4))
    val b = childNamed("b", Destination(port_width = 4))
    connect(a.out, b.in, 1.sec)

object MultiportFromBankHierarchyAfterMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportFromBankHierarchyAfter = MultiportFromBankHierarchyAfter()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
