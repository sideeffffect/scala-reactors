// Generated from ParameterOverride.lf by reactors-lf. Do not edit.
package examples.conformance.parameteroverride

import reactors.*

class A(val x: Int = 0) extends Reactor, A.Body

object A:
  trait Body extends Reactor:
    val x: Int
    paramNamed("x", "Int", x, "0")
    reaction(startup) {
      if x != 1 then throw AssertionError(s"x is $x. Should be 1.")
    }

class B(val x: Int = 1) extends Reactor, B.Body

object B:
  trait Body extends Reactor, A.Body

class ParameterOverride() extends Reactor, ParameterOverride.Body

object ParameterOverride:
  trait Body extends Reactor:
    val b = childNamed("b", B())

object ParameterOverrideMain:
  val config: RunConfig = RunConfig()
  def program(): ParameterOverride = ParameterOverride()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
