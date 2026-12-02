// Generated from MultiportFromBank.lf by reactors-lf. Do not edit.
package examples.conformance.multiportfrombank

import reactors.*

class Source(val check_override: Int = 0, val bank_index: Int = 0) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val check_override: Int
    val bank_index: Int
    paramNamed("check_override", "Int", check_override, "0")
    paramNamed("bank_index", "Int", bank_index, "0")
    val out = outputNamed[Int]("out", "Int")
    reaction(startup).effects(out) {
      out.set(bank_index * check_override)
    }

class Destination(val port_width: Int = 3) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val port_width: Int
    paramNamed("port_width", "Int", port_width, "3")
    val in = multiportNamed[Int]("in", "Int", true, port_width, "port_width")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      for i <- 0 until in.width do
        if in(i).get != i then throw AssertionError(s"Expected $i, got ${in(i).get}.")
      received.set(true)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("Destination received no input!")
    }

class MultiportFromBank(val width: Int = 4) extends Reactor, MultiportFromBank.Body

object MultiportFromBank:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val a = bankNamed("a", width)(bank_index => Source(bank_index = bank_index, check_override = 1))
    lfSource(a.members, "width", "width")
    val b = childNamed("b", Destination(port_width = width))
    lfSource(b, "arg:port_width", "width")
    connect(a.ports(_.out), b.in)

object MultiportFromBankMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportFromBank = MultiportFromBank()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
