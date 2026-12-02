// Generated from RepeatedInheritance.lf by reactors-lf. Do not edit.
package examples.conformance.repeatedinheritance

import reactors.*
import examples.conformance.lib.count.Count
import examples.conformance.lib.testcount.TestCount

class D() extends Reactor, D.Body

object D:
  trait Body extends Reactor:
    val d = inputNamed[Int]("d", "Int")

class C() extends Reactor, C.Body

object C:
  trait Body extends Reactor, D.Body:
    val c = inputNamed[Int]("c", "Int")

class B() extends Reactor, B.Body

object B:
  trait Body extends Reactor, D.Body:
    val b = inputNamed[Int]("b", "Int")

class A() extends Reactor, A.Body

object A:
  trait Body extends Reactor, B.Body, C.Body:
    val a = inputNamed[Int]("a", "Int")
    val out = outputNamed[Int]("out", "Int")
    reaction(a, b, c, d).effects(out) {
      out.set(a.get + b.get + c.get + d.get)
    }

class RepeatedInheritance() extends Reactor, RepeatedInheritance.Body

object RepeatedInheritance:
  trait Body extends Reactor:
    val c = childNamed("c", Count())
    val a = childNamed("a", A())
    val t = childNamed("t", TestCount(start = 4, stride = 4, num_inputs = 6))
    connectAll(Vector(c.out), Vector(a.a, a.b, a.c, a.d), true, None, false)
    connect(a.out, t.in)

object RepeatedInheritanceMain:
  val config: RunConfig = RunConfig(timeout = Some(5.sec), fast = true)
  def program(): RepeatedInheritance = RepeatedInheritance()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
