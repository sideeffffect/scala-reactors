// Generated from InheritedParameter.lf by reactors-lf. Do not edit.
package examples.conformance.inheritedparameter

import reactors.*

class Parent(val a: Int = 0) extends Reactor, Parent.Body

object Parent:
  trait Body extends Reactor:
    val a: Int
    paramNamed("a", "Int", a, "0")

class T(val b: Int = 0) extends Reactor, T.Body

object T:
  trait Body extends Reactor:
    val b: Int
    paramNamed("b", "Int", b, "0")
    val out = outputNamed[Int]("out", "Int")
    reaction(startup).effects(out) {
      out.set(b)
    }

class Child(val a: Int = 0) extends Reactor, Child.Body

object Child:
  trait Body extends Reactor, Parent.Body:
    val out = outputNamed[Int]("out", "Int")
    val t = childNamed("t", T(b = a))
    lfSource(t, "arg:b", "a")
    connect(t.out, out)

class InheritedParameter() extends Reactor, InheritedParameter.Body

object InheritedParameter:
  trait Body extends Reactor:
    val got = stateNamed[Boolean]("got", () => false, false, "Boolean", "false")
    val c1 = childNamed("c1", Child(a = 42))
    reaction(c1.out) {
      if c1.out.get != 42 then throw AssertionError(s"Expected 42, got ${c1.out.get}.")
      got.set(true)
    }
    reaction(shutdown) {
      if !got.get then throw AssertionError("No output received.")
    }

object InheritedParameterMain:
  val config: RunConfig = RunConfig()
  def program(): InheritedParameter = InheritedParameter()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
