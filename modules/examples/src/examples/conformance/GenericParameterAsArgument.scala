// Generated from GenericParameterAsArgument.lf by reactors-lf. Do not edit.
package examples.conformance.genericparameterasargument

import reactors.*

class Child[T1, In, Out](val f: In => Out) extends Reactor, Child.Body[T1, In, Out]:
  override def typeParams: Vector[String] = Vector("T1", "In", "Out")

object Child:
  trait Body[T1, In, Out] extends Reactor:
    val f: In => Out
    paramNamed("f", "In => Out", f, "")
    val in = inputNamed[In]("in", "In")
    val out = outputNamed[Out]("out", "Out")
    reaction(in).effects(out) {
      out.set(f(in.get))
    }

class Super[T1, T2, T3, In, Out](val f: In => Out) extends Reactor, Super.Body[T1, T2, T3, In, Out]:
  override def typeParams: Vector[String] = Vector("T1", "T2", "T3", "In", "Out")

object Super:
  trait Body[T1, T2, T3, In, Out] extends Reactor:
    val f: In => Out
    paramNamed("f", "In => Out", f, "")
    val in = inputNamed[In]("in", "In")
    val out = outputNamed[Out]("out", "Out")
    val c = childNamed("c", Child[T3, In, Out](f = f))
    lfSource(c, "arg:f", "f")
    connect(in, c.in)
    connect(c.out, out)

class GenericParameterAsArgument() extends Reactor, GenericParameterAsArgument.Body

object GenericParameterAsArgument:
  trait Body extends Reactor:
    val cc = childNamed("cc", Super[Long, Double, Char, Int, String](f = (i: Int) => s"<$i>"))
    lfSource(cc, "arg:f", "{= (i: Int) => s\"<$i>\" =}")
    reaction(startup).effects(cc.in) {
      cc.in.set(42)
    }
    reaction(cc.out) {
      if cc.out.get != "<42>" then throw AssertionError(s"Got ${cc.out.get}.")
    }

object GenericParameterAsArgumentMain:
  val config: RunConfig = RunConfig()
  def program(): GenericParameterAsArgument = GenericParameterAsArgument()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
