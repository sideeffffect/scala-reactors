// Generated from BankIndexInitializer.lf by reactors-lf. Do not edit.
package examples.conformance.bankindexinitializer

import reactors.*

val table: Vector[Int] = Vector(4, 3, 2, 1)

class Source(val bank_index: Int = 0, val value: Int = 0) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val bank_index: Int
    val value: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    paramNamed("value", "Int", value, "0")
    val out = outputNamed[Int]("out", "Int")
    reaction(startup).effects(out) {
      out.set(value)
    }

class Sink(val width: Int = 4) extends Reactor, Sink.Body

object Sink:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val in = multiportNamed[Int]("in", "Int", true, width, "width")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      for idx <- 0 until in.width do
        if in(idx).isPresent then
          received.set(true)
          if in(idx).get != 4 - idx then
            throw AssertionError(s"Expected ${4 - idx}, got ${in(idx).get}.")
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("Sink received no data.")
    }

class BankIndexInitializer(val width: Int = 4) extends Reactor, BankIndexInitializer.Body

object BankIndexInitializer:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "4")
    val source = bankNamed("source", width)(bank_index => Source(bank_index = bank_index, value = table(bank_index)))
    lfSource(source.members, "width", "width")
    lfSource(source.members, "arg:value", "{= table(bank_index) =}")
    val sink = childNamed("sink", Sink(width = width))
    lfSource(sink, "arg:width", "width")
    connect(source.ports(_.out), sink.in)

object BankIndexInitializerMain:
  val config: RunConfig = RunConfig()
  def program(): BankIndexInitializer = BankIndexInitializer()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
