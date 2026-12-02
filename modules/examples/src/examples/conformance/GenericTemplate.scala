// Generated from GenericTemplate.lf by reactors-lf. Do not edit.
package examples.conformance.generictemplate

import reactors.*

class Hello[T](val zero: T) extends Reactor, Hello.Body[T]:
  override def typeParams: Vector[String] = Vector("T")

object Hello:
  trait Body[T] extends Reactor:
    val zero: T
    paramNamed("zero", "T", zero, "")
    val count = stateNamed[T]("count", () => zero, false, "T", "zero")
    val out = outputNamed[T]("out", "T")
    reaction(startup).effects(out) {
      out.set(count.get)
    }

class GenericTemplate() extends Reactor, GenericTemplate.Body

object GenericTemplate:
  trait Body extends Reactor:
    val hello = childNamed("hello", Hello[Double](zero = 0.5))
    reaction(hello.out) {
      if hello.out.get != 0.5 then throw AssertionError(s"Expected 0.5, got ${hello.out.get}.")
    }

object GenericTemplateMain:
  val config: RunConfig = RunConfig()
  def program(): GenericTemplate = GenericTemplate()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
