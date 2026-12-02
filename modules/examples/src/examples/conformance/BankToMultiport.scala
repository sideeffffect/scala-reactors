// Generated from BankToMultiport.lf by reactors-lf. Do not edit.
package examples.conformance.banktomultiport

import reactors.*

class Source(val bank_index: Int = 0) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val out = outputNamed[Int]("out", "Int")
    reaction(startup).effects(out) {
      out.set(bank_index)
    }

class Sink(val width: Int = 4) extends Reactor, Sink.Body

object Sink:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val in = multiportNamed[Int]("in", "Int", true, width, "width")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      for i <- 0 until in.width do
        if in(i).isPresent then
          received.set(true)
          if in(i).get != i then throw AssertionError(s"Expected $i, got ${in(i).get}.")
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("Sink received no data.")
    }

class BankToMultiport(val width: Int = 5) extends Reactor, BankToMultiport.Body

object BankToMultiport:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "5")
    val source = bankNamed("source", width)(bank_index => Source(bank_index = bank_index))
    lfSource(source.members, "width", "width")
    val sink = childNamed("sink", Sink(width = width))
    lfSource(sink, "arg:width", "width")
    connect(source.ports(_.out), sink.in)

object BankToMultiportMain:
  val config: RunConfig = RunConfig()
  def program(): BankToMultiport = BankToMultiport()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
