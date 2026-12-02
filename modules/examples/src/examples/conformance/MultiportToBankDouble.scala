// Generated from MultiportToBankDouble.lf by reactors-lf. Do not edit.
package examples.conformance.multiporttobankdouble

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val out = multiportNamed[Int]("out", "Int", false, 3, "3")
    reaction(startup).effects(out) {
      for i <- 0 until out.width do out(i).set(i)
    }
    reaction(startup).effects(out) {
      for i <- 0 until out.width do out(i).set(i * 2)
    }

class Destination(val bank_index: Int = 0) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val in = inputNamed[Int]("in", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      if in.get != bank_index * 2 then
        throw AssertionError(s"Expected ${bank_index * 2}, got ${in.get}.")
      received.set(true)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError(s"Destination $bank_index received no input!")
    }

class MultiportToBankDouble() extends Reactor, MultiportToBankDouble.Body

object MultiportToBankDouble:
  trait Body extends Reactor:
    val a = childNamed("a", Source())
    val b = bankNamed("b", 3)(bank_index => Destination(bank_index = bank_index))
    connect(a.out, b.ports(_.in))

object MultiportToBankDoubleMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): MultiportToBankDouble = MultiportToBankDouble()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
