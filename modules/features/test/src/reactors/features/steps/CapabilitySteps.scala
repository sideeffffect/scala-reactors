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
         |final class Sink extends Stateless:
         |  val p: Input[Int] = Input[Int]
         |  override def inputs = Vector(p)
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

  /** A body that writes `value` to its effect. */
  private def calls(value: String): String = reactorX(
    s"  override def reactions = Vector(Reaction[S].on(in).effects(out)((s, v) => (s, out := $value)))"
  )

  /** A reactor with a port of type `t`. */
  private def port(t: String): String = Compile.checked(
    s"""import scala.collection.mutable
       |final case class Order(id: Int, lines: mutable.ArrayBuffer[String])
       |enum Command { case Go; case Load(xs: LazyList[Int]) }
       |final case class Line(name: String, amounts: Vector[Int], next: Option[Line])
       |final class Z extends Stateless:
       |  val p: Input[$t] = Input[$t]
       |  override def inputs = Vector(p)""".stripMargin
  )

  val ports: Map[String, String] = Map(
    "a mutable buffer" -> "mutable.ArrayBuffer[Int]",
    "a lazy list" -> "LazyList[Int]",
    "an iterator in an option" -> "Option[Iterator[Int]]",
    "a case class with a mutable field" -> "Order",
    "an enum with a lazy case" -> "Command",
    "an immutable, recursive case class" -> "Line"
  ).map((k, t) => k -> port(t))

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
    "writes a port of its child that it does not declare" -> reactorX(
      """  val c: Child.One[Sink] = Child(Sink())
        |  override def children = Vector(c)
        |  override def reactions = Vector(Reaction[S].on(in)((s, v) => (s, c.reactor.p := 1)))""".stripMargin
    ),
    "writes a port of its bank that it does not declare" -> reactorX(
      """  val b: Bank[Sink] = Bank(2)(_ => Sink())
        |  override def children = Vector(b)
        |  override def reactions = Vector(Reaction[S].on(in)((s, v) => (s, b(0).p := 1)))""".stripMargin
    ),
    "returns an undeclared effect in a mutation" -> reactorX(
      "  override def reactions = Vector(Reaction[S].on(in).mutation((s, v) => (s, Mutation.effects(out := 1))))"
    ),
    "builds effects from the items of an undeclared one" -> reactorX(
      "  override def reactions = Vector(Reaction[S].on(in)((s, v) => (s, Effects((out := 1).items))))"
    ),
    "deletes a child that it does not declare" -> reactorX(
      """  val c: Child.One[Sink] = Child(Sink())
        |  override def children = Vector(c)
        |  override def reactions = Vector(Reaction[S].on(in).mutation((s, v) => (s, Mutation.delete(c.reactor))))""".stripMargin
    ),
    "sends its view to a port" -> reactorX(
      """  val views: Output[View] = Output[View]
        |  override def reactions = Vector(Reaction[S].on(in).effects(views)((s, v) => (s, views := v)))""".stripMargin
    ),
    "calls println in safe mode" -> reactorX(
      "  override def reactions = Vector(Reaction[S].on(in)((s, v) => { println(1); (s, Effects.none) }))"
    ),
    "calls asInstanceOf in safe mode" -> reactorX(
      "  override def reactions = Vector(Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in).asInstanceOf[Int])))"
    ),
    "reads the clock" -> calls("java.time.Instant.now().getNano"),
    "makes a system clock" -> calls("java.time.Clock.systemUTC().millis().toInt"),
    "takes a random number" -> calls("scala.util.Random.nextInt()"),
    "makes a random source without a seed" -> calls("scala.util.Random().nextInt()"),
    "calls math.random" -> calls("math.random().toInt"),
    "makes a random source with a seed" -> calls("scala.util.Random(v.get(in).toLong).nextInt()"),
    "calls println in a file without safe mode" -> reactorX(
      "  override def reactions = Vector(Reaction[S].on(in)((s, v) => { println(1); (s, Effects.none) }))",
      safe = false
    )
  )

  private def reactorS(fieldType: String, value: String): String = Compile.checked(
    s"""final class Leaf extends Stateless
       |final class Y extends Reactor:
       |  type S <: Rec { val x: $fieldType; def withX(v: $fieldType): S }
       |  def initial: S = Rec.of[S](x = $value)""".stripMargin
  )

  /** A whole program in one file in safe mode, `main` included, on the runtime `rt`. */
  def runs(rt: String, inBody: Boolean): String =
    val run = s"$rt.LfMain.run(Hello(), RunConfig(fast = true), Array.empty[String])"
    val value = if inBody then s"{ $run; 1 }" else "1"
    Compile.checked(
      s"""final class Hello extends Stateless:
         |  val out: Output[Int] = Output[Int]
         |  override def outputs = Vector(out)
         |  override def reactions =
         |    Vector(Reaction[S].on(startup).effects(out)((s, v) => (s, out := $value)))
         |
         |def result = $rt.Runtime.run(Hello(), RunConfig(timeout = Some(1.sec)))
         |@main def hello(): Unit = $run""".stripMargin
    )

  val states: Map[String, String] = Map(
    "has a pure function and a pure reactor" ->
      reactorS("(Int -> Int, Option[Leaf^{}])", "((i: Int) => i + 1, None)"),
    "has an optional view" -> reactorS("Option[View]", "None"),
    "has a function that can capture" -> reactorS("Option[() => Int]", "None"),
    "has a tracked reactor" -> reactorS("Option[Leaf]", "None"),
    "has a mutable buffer" ->
      reactorS("Option[collection.mutable.ArrayBuffer[Int]]", "None")
  )

/** Steps of `features/034-capability-typed-reactions`. */
trait CapabilitySteps extends World:
  import CapabilitySteps.*

  Given("""a capture-checked reaction whose body {string}""") { (what: String) =>
    snippet = Some(snippets.getOrElse(what, sys.error(s"no snippet '$what'")))
  }

  Given("""a program in safe mode that its own main runs""") { () =>
    snippet = Some(runs(family.runtimePackage, inBody = false))
  }

  Given("""a program in safe mode whose reaction body runs a program""") { () =>
    snippet = Some(runs(family.runtimePackage, inBody = true))
  }

  Given("""a reactor with a port that carries {string}""") { (what: String) =>
    snippet = Some(ports.getOrElse(what, sys.error(s"no port type '$what'")))
  }

  Given("""a capture-checked reactor whose state {string}""") { (what: String) =>
    snippet = Some(states.getOrElse(what, sys.error(s"no state '$what'")))
  }

  Given("""a reactor that sends a lazy list over its view, computed in the body""") { () =>
    program = Some(() => LazyPipe(forced = true))
  }

  Given("""a reactor that sends a lazy list over its view, computed by the receiver""") { () =>
    program = Some(() => LazyPipe(forced = false))
  }

  Given("""a reactor whose body writes the microstep of its view to its effect""") { () =>
    program = Some(() => ViewReader())
  }

  Given(
    """a parent that writes 5 to the input of member 1 of its bank and declares the inputs of the bank"""
  ) { () => program = Some(() => ToBank(other = false)) }

  Given(
    """a parent that writes 5 to the outputs of its bank members and declares only their inputs"""
  ) { () => program = Some(() => ToBank(other = true)) }

  Given("""a reactor whose body writes 7 to its effect through a companion helper""") { () =>
    program = Some(() => HelperUser())
  }

  Given("""a reactor whose body writes 1 and 2 to its two effects in one result""") { () =>
    program = Some(() => TwoEffects())
  }

  Given(
    """a parent that writes 5 to the input of its child through a view from Elements, declaring the input as an effect"""
  ) { () => program = Some(() => ViaElements(declare = true)) }

  Given(
    """a parent that writes 5 to the input of its child through a view from Elements, without declaring it"""
  ) { () => program = Some(() => ViaElements(declare = false)) }

  Given("""a reactor whose two children are one reactor object""") { () =>
    program = Some(() => Pair(reuse = true))
  }

  Given("""a reactor whose two children are two reactor objects""") { () =>
    program = Some(() => Pair(reuse = false))
  }

  Then("""the program compiles""") { () =>
    // zio-blocks is compiled with `-experimental`, so its users need the flag.
    val options = if family.name == "zio" then Seq("-experimental") else Seq.empty
    val errs = Compile.errors(snippet.getOrElse(sys.error("no snippet")), options)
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
