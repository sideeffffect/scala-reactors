// Generated from BankGangedConnections.lf by reactors-lf. Do not edit.
package examples.conformance.bankgangedconnections

import reactors.*
import examples.conformance.lib.count.Count
import examples.conformance.lib.testcount.TestCount

class Through() extends Reactor, Through.Body

object Through:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val out = outputNamed[Int]("out", "Int")
    reaction(in).effects(out) {
      out.set(in.get)
    }

class Bank() extends Reactor, Bank.Body

object Bank:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val out = outputNamed[Int]("out", "Int")
    val t = childNamed("t", Through())
    connectAll(Vector(in, t.out), Vector(t.in, out), false, None, false)

class BankGangedConnections() extends Reactor, BankGangedConnections.Body

object BankGangedConnections:
  trait Body extends Reactor:
    val b = bankNamed("b", 2)(_ => Bank())
    val s = childNamed("s", Count())
    val t = childNamed("t", TestCount())
    connectAll(Vector(s.out, b.ports(_.out)), Vector(b.ports(_.in), t.in), false, None, false)

object BankGangedConnectionsMain:
  val config: RunConfig = RunConfig(timeout = Some(0.sec))
  def program(): BankGangedConnections = BankGangedConnections()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
