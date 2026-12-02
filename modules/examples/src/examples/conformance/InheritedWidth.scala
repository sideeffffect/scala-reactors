// Generated from InheritedWidth.lf by reactors-lf. Do not edit.
package examples.conformance.inheritedwidth

import reactors.*

class Parent(val n_triggers: Int = 1) extends Reactor, Parent.Body

object Parent:
  trait Body extends Reactor:
    val n_triggers: Int
    paramNamed("n_triggers", "Int", n_triggers, "1")

class Child(val n_triggers: Int = 1) extends Reactor, Child.Body

object Child:
  trait Body extends Reactor, Parent.Body:
    val in = multiportNamed[Int]("in", "Int", true, n_triggers, "n_triggers")
    reaction(in) {
      if in(0).get != 42 then throw AssertionError(s"Expected 42, got ${in(0).get}.")
    }

class InheritedWidth() extends Reactor, InheritedWidth.Body

object InheritedWidth:
  trait Body extends Reactor:
    val c = childNamed("c", Child())
    reaction(startup).effects(c.in) {
      c.in(0).set(42)
    }

object InheritedWidthMain:
  val config: RunConfig = RunConfig()
  def program(): InheritedWidth = InheritedWidth()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
