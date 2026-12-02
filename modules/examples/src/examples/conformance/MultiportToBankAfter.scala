// Generated from MultiportToBankAfter.lf by reactors-lf. Do not edit.
package examples.conformance.multiporttobankafter

import reactors.*

class Source(val width: Int = 2) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "2")
    val out = multiportNamed[Int]("out", "Int", false, width, "width")
    reaction(startup).effects(out) {
      for i <- 0 until out.width do out(i).set(i)
    }

class Destination(val bank_index: Int = 0) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val in = inputNamed[Int]("in", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      if in.get != bank_index then throw AssertionError(s"Expected $bank_index, got ${in.get}.")
      if elapsed != 1.sec then throw AssertionError(s"Expected input after 1 s, got $elapsed.")
      received.set(true)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError(s"Destination $bank_index received no input!")
    }

class MultiportToBankAfter(val width: Int = 3) extends Reactor, MultiportToBankAfter.Body

object MultiportToBankAfter:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "3")
    val a = childNamed("a", Source(width = width))
    lfSource(a, "arg:width", "width")
    val b = bankNamed("b", width)(bank_index => Destination(bank_index = bank_index))
    lfSource(b.members, "width", "width")
    connect(a.out, b.ports(_.in), 1.sec)

object MultiportToBankAfterMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportToBankAfter = MultiportToBankAfter()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
