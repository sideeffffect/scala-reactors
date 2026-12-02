// Generated from BankMesh.lf by reactors-lf. Do not edit.
package examples.gen

import reactors.*

class Node(val bank_index: Int = 0, val n: Int = 2) extends Reactor, Node.Body

object Node:
  trait Body extends Reactor:
    val bank_index: Int
    val n: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    paramNamed("n", "Int", n, "2")
    val in = multiportNamed[Int]("in", "Int", true, n, "n")
    val out = multiportNamed[Int]("out", "Int", false, n, "n")
    val got = outputNamed[String]("got", "String")
    reaction(startup).effects(out) {
      (0 until n).foreach(j => out(j).set(10 * bank_index + j))
    }
    reaction(in).effects(got) {
      got.set(in.values.flatten.mkString(","))
    }

class Sum(val n: Int = 3) extends Reactor, Sum.Body

object Sum:
  trait Body extends Reactor:
    val n: Int
    paramNamed("n", "Int", n, "3")
    val in = multiportNamed[Int]("in", "Int", true, n, "n")
    val total = outputNamed[Int]("total", "Int")
    reaction(in).effects(total).pure {
      v => total := v.values(in).flatten.sum
    }

class Source(val value: Int = 1) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val value: Int
    paramNamed("value", "Int", value, "1")
    val out = outputNamed[Int]("out", "Int")
    reaction(startup).effects(out) {
      out.set(value)
    }

class BankMesh() extends Reactor, BankMesh.Body

object BankMesh:
  trait Body extends Reactor:
    val nodes = bankNamed("nodes", 3)(bank_index => Node(bank_index = bank_index, n = 3))
    val src = childNamed("src", Source(value = 7))
    val sum = childNamed("sum", Sum(n = 3))
    connect(nodes.ports(_.out), interleaved(nodes.ports(_.in)))
    broadcast(src.out, sum.in)

object BankMeshMain:
  val config: RunConfig = RunConfig(fast = true)
  def program(): BankMesh = BankMesh()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
