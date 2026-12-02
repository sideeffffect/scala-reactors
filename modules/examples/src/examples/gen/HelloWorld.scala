// Generated from HelloWorld.lf by reactors-lf. Do not edit.
package examples.gen

import reactors.*

class HelloWorld() extends Reactor, HelloWorld.Body

object HelloWorld:
  trait Body extends Reactor:
    val greeting = outputNamed[String]("greeting", "String")
    val t = timerNamed("t", Duration.Zero, Some(1.sec))
    val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    reaction(t).effects(greeting) {
      count.set(count.get + 1)
      greeting.set(s"Hello World #${count.get} at ${elapsed.show}")
    }

object HelloWorldMain:
  val config: RunConfig = RunConfig(timeout = Some(3.sec), fast = true)
  def program(): HelloWorld = HelloWorld()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
