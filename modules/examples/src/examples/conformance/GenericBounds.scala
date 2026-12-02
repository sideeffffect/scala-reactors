// Generated from GenericBounds.lf by reactors-lf. Do not edit.
package examples.conformance.genericbounds

import reactors.*

class Base[T: Numeric]() extends Reactor, Base.Body[T]:
  override def typeParams: Vector[String] = Vector("T")

object Base:
  trait Body[T: Numeric] extends Reactor:
    val a = inputNamed[T]("a", "T")
    val b = inputNamed[T]("b", "T")

class Adder[T: Numeric]() extends Reactor, Adder.Body[T]:
  override def typeParams: Vector[String] = Vector("T")

object Adder:
  trait Body[T: Numeric] extends Reactor, Base.Body[T]:
    val sum = outputNamed[T]("sum", "T")
    reaction(a, b).effects(sum) {
      sum.set(summon[Numeric[T]].plus(a.get, b.get))
    }

class GenericBounds() extends Reactor, GenericBounds.Body

object GenericBounds:
  trait Body extends Reactor:
    val add = childNamed("add", Adder[Long]())
    reaction(startup).effects(add.a, add.b) {
      add.a.set(40L)
      add.b.set(2L)
    }
    reaction(add.sum) {
      if add.sum.get != 42L then throw AssertionError(s"Got ${add.sum.get}.")
    }

object GenericBoundsMain:
  val config: RunConfig = RunConfig()
  def program(): GenericBounds = GenericBounds()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
