// Generated from Modes.lf by reactors-lf. Do not edit.
package examples.gen

import reactors.*

class Modal() extends Reactor, Modal.Body

object Modal:
  trait Body extends Reactor:
    val One = modeNamed("One", initial = true)
    val Two = modeNamed("Two", initial = false)
    val next = inputNamed[Unit]("next", "Unit")
    val out = outputNamed[String]("out", "String")
    inMode(One) {
      val t = timerNamed("t", Duration.Zero, Some(100.ms))
      reaction(t).effects(out) {
        out.set("one")
      }
      reaction(next).effects(Two.reset) {
        setMode(Two)
      }
    }
    inMode(Two) {
      val t = timerNamed("t", Duration.Zero, Some(100.ms))
      reaction(t).effects(out) {
        out.set("two")
      }
      reaction(next).effects(One.history) {
        setMode(One)
      }
    }

class Modes() extends Reactor, Modes.Body

object Modes:
  trait Body extends Reactor:
    val t = timerNamed("t", 250.ms, Some(250.ms))
    val m = childNamed("m", Modal())
    reaction(t).effects(m.next) {
      m.next.set(())
    }

object ModesMain:
  val config: RunConfig = RunConfig(timeout = Some(800.ms), fast = true)
  def program(): Modes = Modes()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
