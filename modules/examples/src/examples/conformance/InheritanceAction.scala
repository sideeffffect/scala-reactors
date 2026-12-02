// Generated from InheritanceAction.lf by reactors-lf. Do not edit.
package examples.conformance.inheritanceaction

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val foo = actionNamed[Int]("foo", false, Duration.Zero, None, Policy.Defer, "Int")
    val y = outputNamed[Int]("y", "Int")
    reaction(foo).effects(y) {
      y.set(foo.get)
    }

class SourceExtended() extends Reactor, SourceExtended.Body

object SourceExtended:
  trait Body extends Reactor, Source.Body:
    reaction(startup).effects(foo) {
      foo.schedule(42)
    }

class Test() extends Reactor, Test.Body

object Test:
  trait Body extends Reactor:
    val x = inputNamed[Int]("x", "Int")
    val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    reaction(x) {
      count.set(count.get + 1)
      if x.get != 42 then throw AssertionError(s"Expected 42, got ${x.get}.")
    }
    reaction(shutdown) {
      if count.get == 0 then throw AssertionError("No data received.")
    }

class InheritanceAction() extends Reactor, InheritanceAction.Body

object InheritanceAction:
  trait Body extends Reactor:
    val s = childNamed("s", SourceExtended())
    val d = childNamed("d", Test())
    connect(s.y, d.x)

object InheritanceActionMain:
  val config: RunConfig = RunConfig(fast = true)
  def program(): InheritanceAction = InheritanceAction()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
