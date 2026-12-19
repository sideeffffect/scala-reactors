package reactors.features.steps

import examples.Examples
import reactors.*
import reactors.features.*
import reactors.lf.LfParser
import reactors.tools.{LfProgram, ScalaGenerator}

/** Programs of `features/033-safe-dsl`. */
object SafeDslSteps:

  /** Keeps a closure over the context of its startup reaction and calls it at 1 ms (`keep = true`),
    * or writes through the context of the 1 ms reaction (`keep = false`). A test without capture
    * checking: with it, keeping the closure does not compile. The context itself cannot be kept as
    * a value (`BodyCheck`), a closure can.
    */
  final class Keeper(keep: Boolean) extends Reactor:
    private var later: Option[() => Unit] = None
    val t = timer(1.ms)
    val out = output[Int]
    reaction(startup).effects(out) { later = Some(() => out.set(1)) }
    reaction(t).effects(out) { if keep then later.foreach(_()) else out.set(1) }

  /** A startup reaction with a dynamic effect list (`out` or nothing) that writes `out`. */
  final class DynamicWriter(declare: Boolean) extends Reactor:
    val out = output[Int]
    private val effs: Vector[EffectRef] = if declare then Vector(out) else Vector.empty
    reaction(startup).dynamicEffects(effs*)(out.set(1))

  /** Sends a mutable array without a copy (`give`). */
  final class ArraySender extends Reactor:
    val out = output[Array[Int]]
    reaction(startup).effects(out)(out.give(Array(1, 2)))

  /** Changes its own copy (`take`) and writes the changed element. */
  final class ArrayChanger extends Reactor:
    val in = input[Array[Int]]
    val got = output[Int]
    reaction(in).effects(got) {
      val a = in.take
      a(0) = 9
      got.set(a(0))
    }

  /** Writes the first element of the message it receives. */
  final class ArrayObserver extends Reactor:
    val in = input[Array[Int]]
    val got = output[Int]
    reaction(in).effects(got)(got.set(in.get(0)))

  /** One array message to two readers; the changer runs first. */
  final class SharedArray extends Reactor:
    val s = child(ArraySender())
    val c = child(ArrayChanger())
    val o = child(ArrayObserver())
    connect(s.out, c.in)
    connect(s.out, o.in)

/** Steps of `features/033-safe-dsl`. */
trait SafeDslSteps extends World:
  import SafeDslSteps.*

  private var source = ""
  private var errors = Vector.empty[String]

  private def withImports(feature: String, body: String): String =
    s"""import language.experimental.$feature
       |import reactors.*
       |
       |$body
       |""".stripMargin

  Given(
    """a reactor that keeps a closure over the context of its startup reaction and calls it at 1 ms"""
  ) { () =>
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

  Given("""the plain source:""") { (text: String) => source = s"import reactors.*\n\n$text\n" }

  Given("""the capture-checked source:""") { (text: String) =>
    source = withImports("captureChecking", text)
  }

  Given("""the safe doubler source""") { () =>
    source = withImports(
      "safe",
      """class Doubler extends Reactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  val count = state(0)
        |  reaction(in).effects(out) {
        |    count.update(_ + 1)
        |    out.set(in.get * 2)
        |  }
        |""".stripMargin
    )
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
