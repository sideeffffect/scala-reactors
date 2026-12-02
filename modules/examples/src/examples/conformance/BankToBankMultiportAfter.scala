// Generated from BankToBankMultiportAfter.lf by reactors-lf. Do not edit.
package examples.conformance.banktobankmultiportafter

import reactors.*

class Source(val width: Int = 1) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "1")
    val t = timerNamed("t", Duration.Zero, Some(200.ms))
    val out = multiportNamed[Int]("out", "Int", false, width, "width")
    val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    reaction(t).effects(out) {
      for i <- 0 until out.width do
        out(i).set(s.get)
        s.set(s.get + 1)
    }

class Destination(val width: Int = 1) extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "1")
    val s = stateNamed[Int]("s", () => 6, false, "Int", "6")
    val in = multiportNamed[Int]("in", "Int", true, width, "width")
    reaction(in) {
      val sum = in.values.flatten.sum
      if sum != s.get then throw AssertionError(s"Expected ${s.get}, got $sum.")
      s.set(s.get + 16)
    }
    reaction(shutdown) {
      if s.get <= 6 then throw AssertionError("Destination received no input!")
    }

class BankToBankMultiportAfter(val bank_width: Int = 4) extends Reactor, BankToBankMultiportAfter.Body

object BankToBankMultiportAfter:
  trait Body extends Reactor:
    val bank_width: Int
    paramNamed("bank_width", "Int", bank_width, "4")
    val a = bankNamed("a", bank_width)(_ => Source(width = 4))
    lfSource(a.members, "width", "bank_width")
    val b = bankNamed("b", bank_width)(_ => Destination(width = 4))
    lfSource(b.members, "width", "bank_width")
    connect(a.ports(_.out), b.ports(_.in), 200.ms)

object BankToBankMultiportAfterMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): BankToBankMultiportAfter = BankToBankMultiportAfter()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
