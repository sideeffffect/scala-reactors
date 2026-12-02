// Generated from GenericMultipleInstantiations.lf by reactors-lf. Do not edit.
package examples.conformance.genericmultipleinstantiations

import reactors.*

class R[T](val expected: T) extends Reactor, R.Body[T]:
  override def typeParams: Vector[String] = Vector("T")

object R:
  trait Body[T] extends Reactor:
    val expected: T
    paramNamed("expected", "T", expected, "")
    val in = inputNamed[T]("in", "T")
    val got = stateNamed[Boolean]("got", () => false, false, "Boolean", "false")
    reaction(in) {
      if in.get != expected then throw AssertionError(s"Expected $expected, got ${in.get}.")
      got.set(true)
    }
    reaction(shutdown) {
      if !got.get then throw AssertionError("No input.")
    }

class GenericMultipleInstantiations() extends Reactor, GenericMultipleInstantiations.Body

object GenericMultipleInstantiations:
  trait Body extends Reactor:
    val r1 = childNamed("r1", R[Int](expected = 1))
    val r2 = childNamed("r2", R[Int](expected = 2))
    val r3 = childNamed("r3", R[String](expected = "test"))
    reaction(startup).effects(r1.in, r2.in, r3.in) {
      r1.in.set(1)
      r2.in.set(2)
      r3.in.set("test")
    }

object GenericMultipleInstantiationsMain:
  val config: RunConfig = RunConfig()
  def program(): GenericMultipleInstantiations = GenericMultipleInstantiations()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
