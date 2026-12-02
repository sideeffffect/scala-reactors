// Generated from ReactionsToNested.lf by reactors-lf. Do not edit.
package examples.conformance.reactionstonested

import reactors.*

class T(val expected: Int = 0) extends Reactor, T.Body

object T:
  trait Body extends Reactor:
    val expected: Int
    paramNamed("expected", "Int", expected, "0")
    val z = inputNamed[Int]("z", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(z) {
      received.set(true)
      if z.get != expected then throw AssertionError(s"Expected $expected, got ${z.get}.")
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("No input received")
    }

class D() extends Reactor, D.Body

object D:
  trait Body extends Reactor:
    val y = multiportNamed[Int]("y", "Int", true, 2, "2")
    val t1 = childNamed("t1", T(expected = 42))
    val t2 = childNamed("t2", T(expected = 43))
    connectAll(Vector(y), Vector(t1.z, t2.z), false, None, false)

class ReactionsToNested() extends Reactor, ReactionsToNested.Body

object ReactionsToNested:
  trait Body extends Reactor:
    val d = childNamed("d", D())
    reaction(startup).effects(d.y) {
      d.y(0).set(42)
    }
    reaction(startup).effects(d.y) {
      d.y(1).set(43)
    }

object ReactionsToNestedMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec))
  def program(): ReactionsToNested = ReactionsToNested()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
