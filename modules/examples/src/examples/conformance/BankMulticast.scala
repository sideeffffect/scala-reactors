// Generated from BankMulticast.lf by reactors-lf. Do not edit.
package examples.conformance.bankmulticast

import reactors.*
import examples.conformance.lib.count.Count
import examples.conformance.lib.testcount.TestCount

class Foo() extends Reactor, Foo.Body

object Foo:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val out = outputNamed[Int]("out", "Int")
    val c = childNamed("c", Count())
    val d = childNamed("d", TestCount(num_inputs = 4))
    connect(c.out, out)
    connect(in, d.in)

class Bar() extends Reactor, Bar.Body

object Bar:
  trait Body extends Reactor:
    val out = multiportNamed[Int]("out", "Int", false, 4, "4")
    val foo = bankNamed("foo", 4)(_ => Foo())
    connect(foo.ports(_.out), foo.ports(_.in))
    connect(foo.ports(_.out), out)

class BankMulticast() extends Reactor, BankMulticast.Body

object BankMulticast:
  trait Body extends Reactor:
    val bar = childNamed("bar", Bar())
    val d = bankNamed("d", 4)(_ => TestCount(num_inputs = 4))
    connect(bar.out, d.ports(_.in))

object BankMulticastMain:
  val config: RunConfig = RunConfig(timeout = Some(3.sec), fast = true)
  def program(): BankMulticast = BankMulticast()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
