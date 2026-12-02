// Generated from SubclassesAndStartup.lf by reactors-lf. Do not edit.
package examples.conformance.subclassesandstartup

import reactors.*

class Super() extends Reactor, Super.Body

object Super:
  trait Body extends Reactor:
    val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    reaction(startup) {
      count.set(count.get + 1)
    }
    reaction(shutdown) {
      if count.get == 0 then throw AssertionError("No startup reaction was invoked!")
    }

class SubA(val label: String = "SubA") extends Reactor, SubA.Body

object SubA:
  trait Body extends Reactor, Super.Body:
    val label: String
    paramNamed("label", "String", label, "\"SubA\"")
    reaction(startup) {
      if count.get == 0 then throw AssertionError(s"$label: base class startup reaction was not invoked!")
    }

class SubB(val label: String = "SubB") extends Reactor, SubB.Body

object SubB:
  trait Body extends Reactor, Super.Body:
    val label: String
    paramNamed("label", "String", label, "\"SubB\"")
    reaction(startup) {
      if count.get == 0 then throw AssertionError(s"$label: base class startup reaction was not invoked!")
    }

class SubclassesAndStartup() extends Reactor, SubclassesAndStartup.Body

object SubclassesAndStartup:
  trait Body extends Reactor:
    val a = childNamed("a", SubA())
    val b = childNamed("b", SubB())

object SubclassesAndStartupMain:
  val config: RunConfig = RunConfig()
  def program(): SubclassesAndStartup = SubclassesAndStartup()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
