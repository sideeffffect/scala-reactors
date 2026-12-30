package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

/** Sources of `features/034-capability-typed-reactions` that must not compile, and one that must.
  */
object CapabilitySteps:
  export CapabilityReactors.*

  private def reactorX(members: String, safe: Boolean = true): String =
    val body =
      s"""object Helpers:
         |  def send(out: Output[Int]^, v: Int): Effects^{out} = out := v
         |
         |final class X extends Stateless:
         |  val in: Input[Int] = Input[Int]
         |  val out: Output[Int] = Output[Int]
         |  val out2: Output[Int] = Output[Int]
         |  override def inputs = Vector(in)
         |  override def outputs = Vector(out, out2)
         |$members
         |""".stripMargin
    if safe then Compile.checked(body)
    else s"""import language.experimental.captureChecking
         |import reactors.*
         |
         |$body""".stripMargin

  val snippets: Map[String, String] = Map(
    "captures a local var" -> reactorX(
      """  override def reactions =
        |    var n = 0
        |    Vector(Reaction[S].on(in)((s, v) => { n += 1; (s, Effects.none) }))""".stripMargin
    ),
    "calls a method of its reactor" -> reactorX(
      """  def helper(): Int = 1
        |  override def reactions =
        |    Vector(Reaction[S].on(in).effects(out)((s, v) => (s, out := helper())))""".stripMargin
    ),
    "gives an undeclared port to a companion helper" -> reactorX(
      "  override def reactions = Vector(Reaction[S].on(in)((s, v) => (s, Helpers.send(out, 1))))"
    ),
    "joins an undeclared effect with ++" -> reactorX(
      "  override def reactions = Vector(Reaction[S].on(in).effects(out)((s, v) => (s, (out := 1) ++ (out2 := 2))))"
    ),
    "calls println in safe mode" -> reactorX(
      "  override def reactions = Vector(Reaction[S].on(in)((s, v) => { println(1); (s, Effects.none) }))"
    ),
    "calls asInstanceOf in safe mode" -> reactorX(
      "  override def reactions = Vector(Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in).asInstanceOf[Int])))"
    ),
    "calls println in a file without safe mode" -> reactorX(
      "  override def reactions = Vector(Reaction[S].on(in)((s, v) => { println(1); (s, Effects.none) }))",
      safe = false
    )
  )

/** Steps of `features/034-capability-typed-reactions`. */
trait CapabilitySteps extends World:
  import CapabilitySteps.*

  Given("""a capture-checked reaction whose body {string}""") { (what: String) =>
    snippet = Some(snippets.getOrElse(what, sys.error(s"no snippet '$what'")))
  }

  Given("""a reactor whose body writes 7 to its effect through a companion helper""") { () =>
    program = Some(() => HelperUser())
  }

  Given("""a reactor whose body writes 1 and 2 to its two effects in one result""") { () =>
    program = Some(() => TwoEffects())
  }

  Given(
    """a parent that writes 5 to the input of its child through the child's reactor view, declaring the input as an effect"""
  ) { () => program = Some(() => ViaView(declare = true)) }

  Given(
    """a parent that writes 5 to the input of its child through the child's reactor view, without declaring it"""
  ) { () => program = Some(() => ViaView(declare = false)) }

  Given("""a reactor whose two children are one reactor object""") { () =>
    program = Some(() => Pair(reuse = true))
  }

  Given("""a reactor whose two children are two reactor objects""") { () =>
    program = Some(() => Pair(reuse = false))
  }

  Then("""the program compiles""") { () =>
    val errs = Compile.errors(snippet.getOrElse(sys.error("no snippet")))
    Steps.equal(errs, Vector.empty, "compile errors")
  }

  Then("""the run fails with an error that mentions {string}""") { (m: String) =>
    Steps.check(result.isEmpty, "the run succeeded")
    val text = failure.fold("")(SupervisionSteps.errorText)
    Steps.check(text.contains(m), s"error does not mention '$m': $text")
  }

  Then("""the program elaborates and runs""") { () =>
    failure.foreach(e => throw AssertionError(s"the run failed: $e", e))
    Steps.check(result.isDefined, "no run")
  }
