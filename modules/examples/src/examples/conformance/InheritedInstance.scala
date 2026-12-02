// Generated from InheritedInstance.lf by reactors-lf. Do not edit.
package examples.conformance.inheritedinstance

import reactors.*

class Foo() extends Reactor, Foo.Body

object Foo:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val out = outputNamed[Int]("out", "Int")
    reaction(in).effects(out) {
      out.set(in.get)
    }

class Parent() extends Reactor, Parent.Body

object Parent:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val out = outputNamed[Int]("out", "Int")
    val f = childNamed("f", Foo())

class Child() extends Reactor, Child.Body

object Child:
  trait Body extends Reactor, Parent.Body:
    val got = stateNamed[Boolean]("got", () => false, false, "Boolean", "false")
    reaction(startup).effects(f.in) {
      f.in.set(42)
    }
    reaction(f.out) {
      if f.out.get != 42 then throw AssertionError(s"Expected 42, got ${f.out.get}.")
      got.set(true)
    }
    reaction(shutdown) {
      if !got.get then throw AssertionError("No output received.")
    }

class InheritedInstance() extends Reactor, InheritedInstance.Body

object InheritedInstance:
  trait Body extends Reactor:
    val c = childNamed("c", Child())

object InheritedInstanceMain:
  val config: RunConfig = RunConfig()
  def program(): InheritedInstance = InheritedInstance()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
