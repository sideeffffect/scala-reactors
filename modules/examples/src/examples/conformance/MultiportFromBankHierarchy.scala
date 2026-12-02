// Generated from MultiportFromBankHierarchy.lf by reactors-lf. Do not edit.
package examples.conformance.multiportfrombankhierarchy

import reactors.*
import examples.conformance.multiportfrombank.Source
import examples.conformance.multiportfrombank.Destination

class Container(val port_width: Int = 3) extends Reactor, Container.Body

object Container:
  trait Body extends Reactor:
    val port_width: Int
    paramNamed("port_width", "Int", port_width, "3")
    val out = multiportNamed[Int]("out", "Int", false, port_width, "port_width")
    val s = bankNamed("s", port_width)(bank_index => Source(bank_index = bank_index, check_override = 1))
    lfSource(s.members, "width", "port_width")
    connect(s.ports(_.out), out)

class MultiportFromBankHierarchy(val width: Int = 4) extends Reactor, MultiportFromBankHierarchy.Body

object MultiportFromBankHierarchy:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val a = childNamed("a", Container(port_width = width))
    lfSource(a, "arg:port_width", "width")
    val b = childNamed("b", Destination(port_width = width))
    lfSource(b, "arg:port_width", "width")
    connect(a.out, b.in)

object MultiportFromBankHierarchyMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportFromBankHierarchy = MultiportFromBankHierarchy()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
