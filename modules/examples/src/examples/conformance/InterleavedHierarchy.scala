// Generated from InterleavedHierarchy.lf by reactors-lf. Do not edit.
package examples.conformance.interleavedhierarchy

import reactors.*

class A() extends Reactor, A.Body

object A:
  trait Body extends Reactor:
    val out = multiportNamed[Int]("out", "Int", false, 2, "2")
    val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    val t = timerNamed("t", Duration.Zero, Some(10.ms))
    reaction(t).effects(out) {
      for i <- 0 until 2 do
        out(i).set(count.get)
        count.set(count.get + 1)
    }

class B(val bank_index: Int = 0) extends Reactor, B.Body

object B:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val in = multiportNamed[Int]("in", "Int", true, 3, "3")
    val received = stateNamed[Int]("received", () => 0, false, "Int", "0")
    reaction(in) {
      // a[k].out[p] goes to b[p].in[k], and a[k].out[p] = 2 * step + p.
      val step = received.get
      for i <- 0 until 3 do
        if in(i).get != 2 * step + bank_index then
          throw AssertionError(s"b[$bank_index].in[$i]: expected ${2 * step + bank_index}, got ${in(i).get}.")
      received.set(step + 1)
    }
    reaction(shutdown) {
      if received.get != 3 then throw AssertionError(s"Expected 3 inputs, got ${received.get}.")
    }

class InterleavedHierarchy() extends Reactor, InterleavedHierarchy.Body

object InterleavedHierarchy:
  trait Body extends Reactor:
    val a = bankNamed("a", 3)(_ => A())
    val b = bankNamed("b", 2)(bank_index => B(bank_index = bank_index))
    connect(a.ports(_.out), interleaved(b.ports(_.in)))

object InterleavedHierarchyMain:
  val config: RunConfig = RunConfig(timeout = Some(20.ms))
  def program(): InterleavedHierarchy = InterleavedHierarchy()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
