// Generated from Spacing.lf by reactors-lf. Do not edit.
package examples.gen

import reactors.*

class Spacing() extends Reactor, Spacing.Body

object Spacing:
  trait Body extends Reactor:
    val a = actionNamed[Int]("a", false, Duration.Zero, Some(10.ms), Policy.Defer, "Int")
    val out = outputNamed[Int]("out", "Int")
    val late = outputNamed[String]("late", "String")
    reaction(startup).effects(a) {
      a.schedule(1, 100.ms)
      a.schedule(2, 99.ms)
      a.schedule(3, 101.ms)
    }
    reaction(a).effects(out) {
      out.set(a.get)
    }.deadline(1.hours) {
      late.set("late")
    }
    reaction(shutdown).effects(late) {
      late.set(s"done at ${elapsed.show}")
    }

object SpacingMain:
  val config: RunConfig = RunConfig(fast = true, timeout = Some(1.sec))
  def program(): Spacing = Spacing()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
