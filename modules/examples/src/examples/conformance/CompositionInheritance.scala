// Generated from CompositionInheritance.lf by reactors-lf. Do not edit.
package examples.conformance.compositioninheritance

import reactors.*

class Source(val period: Duration = 2.sec) extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val period: Duration
    paramNamed("period", "time", period, "2 sec")
    val foo = inputNamed[Int]("foo", "Int")
    val y = outputNamed[Int]("y", "Int")
    val t = timerNamed("t", 1.sec, Some(period))
    lfSource(t, "period", "period")
    val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    reaction(t).effects(y) {
      y.set(count.get)
    }

class SourceExtended(val period: Duration = 2.sec) extends Reactor, SourceExtended.Body

object SourceExtended:
  trait Body extends Reactor, Source.Body:
    val y2 = outputNamed[Int]("y2", "Int")
    val t2 = timerNamed("t2", 1.sec, Some(3.sec))
    reaction(t2).effects(y2) {
      count.set(count.get + 1)
      y2.set(count.get)
    }

class Test() extends Reactor, Test.Body

object Test:
  trait Body extends Reactor:
    val x = inputNamed[Int]("x", "Int")
    val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    reaction(x) {
      count.set(count.get + 1)
      if x.get != count.get then throw AssertionError(s"Expected ${count.get}, got ${x.get}.")
    }
    reaction(shutdown) {
      if count.get == 0 then throw AssertionError("No data received.")
    }

class CompositionInheritance() extends Reactor, CompositionInheritance.Body

object CompositionInheritance:
  trait Body extends Reactor:
    val s = childNamed("s", SourceExtended(period = 2.sec))
    val d = childNamed("d", Test())
    connect(s.y2, d.x)

object CompositionInheritanceMain:
  val config: RunConfig = RunConfig(fast = true, timeout = Some(10.sec))
  def program(): CompositionInheritance = CompositionInheritance()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
