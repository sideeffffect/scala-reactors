package reactors.features.steps

import examples.Examples
import reactors.*
import reactors.features.*
import reactors.lf.LfParser
import reactors.tools.{LfProgram, ScalaGenerator}
import reactors.features.steps.SafeDslStepsPrograms.*

/** Programs of `features/034-safe-dsl` without capture checking: a cap reactor in such a file
  * declares dynamic reactions only (static ones need capture checking).
  */
object SafeDslSteps:

  /** Keeps a closure over the context of its startup reaction and calls it at 1 ms (`keep = true`),
    * or writes through the context of the 1 ms reaction (`keep = false`). Without capture checking;
    * with it, keeping the closure does not compile ([[SafeDslStepsPrograms.keeperStatic]]).
    */
  final class Keeper(keep: Boolean) extends cap.Reactor:
    private var later: Option[() => Unit] = None
    val t: cap.Timer = timer(1.ms)
    val out: cap.Output[Int] = output[Int]
    dynamicReaction().trigger(startup).effect(out) { later = Some(() => out.set(1)) }
    dynamicReaction().trigger(t).effect(out) { if keep then later.foreach(_()) else out.set(1) }

  /** A startup reaction with a dynamic effect list (`out` or nothing) that writes `out`. */
  final class DynamicWriter(declare: Boolean) extends cap.Reactor:
    val out: cap.Output[Int] = output[Int]
    private val effs: Vector[cap.Effect] = if declare then Vector(out) else Vector.empty
    dynamicReaction().trigger(startup).effects(effs)(out.set(1))

/** Steps of `features/034-safe-dsl`. */
trait SafeDslSteps extends World:
  import SafeDslSteps.*

  private var source = ""
  private var errors = Vector.empty[String]

  private var assembled: Option[Either[Throwable, Assembly]] = None

  private def withImports(feature: String, body: String): String =
    s"""import language.experimental.$feature
       |import reactors.cap.*
       |
       |$body
       |""".stripMargin

  Given(
    """a reactor that keeps a closure over the context of its startup reaction and calls it at 1 ms"""
  ) { () =>
    Steps.rejected(keeperStatic, "cannot flow into capture set")
    program = Some(() => Keeper(keep = true))
  }

  Given("""a reactor that writes through the context of its own reaction at 1 ms""") { () =>
    program = Some(() => Keeper(keep = false))
  }

  Given(
    """a reactor whose startup reaction has an empty dynamic effect list and writes its output"""
  ) { () =>
    program = Some(() => DynamicWriter(declare = false))
  }

  Given(
    """a reactor whose startup reaction declares its output in a dynamic effect list and writes it"""
  ) { () =>
    program = Some(() => DynamicWriter(declare = true))
  }

  Then("""the run fails with an error that mentions {string}""") { (s: String) =>
    Steps.check(result.isEmpty, "the run succeeded")
    val text = failure.fold("")(e =>
      Iterator
        .iterate[Throwable](e)(_.getCause)
        .takeWhile(_ != null)
        .map(_.toString)
        .mkString(" / ")
    )
    Steps.check(text.contains(s), s"error does not mention '$s': $text")
  }

  Given("""the safe source:""") { (text: String) => source = withImports("safe", text) }

  Given("""the exception-checked safe source:""") { (text: String) =>
    source = withImports("safe\nimport language.experimental.saferExceptions", text)
  }

  Given("""the separation-checked safe source:""") { (text: String) =>
    source = withImports("safe\nimport language.experimental.separationChecking", text)
  }

  Given(
    """a sender that gives an array to a reader that changes its copy and to a reader that only reads"""
  ) { () =>
    program = Some(() => SharedArray())
  }

  Given("""the plain source:""") { (text: String) => source = s"import reactors.cap.*\n\n$text\n" }

  Given("""the capture-checked source:""") { (text: String) =>
    source = withImports("captureChecking", text)
  }

  Given("""the separation-checked source:""") { (text: String) =>
    source = withImports("captureChecking\nimport language.experimental.separationChecking", text)
  }

  Given("""the safe doubler source""") { () =>
    source = withImports(
      "safe",
      """class Doubler extends Reactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  val count = state(0)
        |  reaction(in).effects(out).writes(count) {
        |    count.update(_ + 1)
        |    out.set(in.get * 2)
        |  }
        |""".stripMargin
    )
  }

  Given("""a top that connects the input of a child to the input of another child""") { () =>
    program = Some(() => InputToInput())
  }

  Given("""a top that connects the output of a grandchild to the input of a child""") { () =>
    program = Some(() => SkipLevel())
  }

  Given("""a federation with a plain connection between the reactors of two federates""") { () =>
    program = Some(() => PlainFederation())
  }

  Given("""a top whose connections each span one level of hierarchy""") { () =>
    program = Some(() => LevelCorrect())
  }

  Given("""a federation whose federates connect by link""") { () =>
    program = Some(() => LinkedFederation())
  }

  Then("""the assembly succeeds""") { () =>
    assembled match
      case Some(Right(_)) => ()
      case other          => throw AssertionError(s"expected an assembly, got $other")
  }

  When("""the program is assembled""") { () =>
    val make = program.getOrElse(sys.error("no program"))
    assembled = Some(
      try Right(Assembly.of(cap.Program.coreOf(make())))
      catch case e: Exception => Left(e)
    )
  }

  Then("""the assembly fails with an error that mentions {string}""") { (s: String) =>
    assembled match
      case Some(Left(e: AssemblyError)) =>
        Steps.check(e.getMessage.contains(s), s"error does not mention '$s': ${e.getMessage}")
      case other => throw AssertionError(s"expected an assembly error, got $other")
  }

  When("""the source is compiled""") { () => errors = Compile.errors(source) }

  Then("""it compiles without errors""") { () =>
    Steps.equal(errors, Vector.empty, "compile errors")
  }

  Then("""compilation fails with an error that mentions {string}""") { (s: String) =>
    Steps.check(errors.nonEmpty, "the source compiled")
    Steps.check(errors.exists(_.contains(s)), s"no error mentions '$s':\n${errors.mkString("\n")}")
  }

  Then(
    """every Scala file generated from the example LF files imports language.experimental.safe, separationChecking and saferExceptions"""
  ) { () =>
    given LfParser = family.parser
    val files = Examples.lfFiles(Examples.lfDir)
    Steps.check(files.nonEmpty, "no example LF files")
    val unsafe = files.filterNot { f =>
      val prog = LfProgram.load(f).fold(ds => throw AssertionError(ds.mkString("\n")), identity)
      ScalaGenerator
        .generate(prog, ScalaGenerator.Options("rt"))
        .fold(ds => throw AssertionError(ds.mkString("\n")), identity)
        .linesIterator
        .toSet
        .intersect(
          Set(
            "import language.experimental.safe",
            "import language.experimental.separationChecking",
            "import language.experimental.saferExceptions"
          )
        )
        .size == 3
    }
    Steps.equal(unsafe, Vector.empty, "generated files without safe mode")
  }
