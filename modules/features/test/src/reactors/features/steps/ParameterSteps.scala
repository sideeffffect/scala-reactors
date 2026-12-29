package reactors.features.steps

import examples.Examples
import reactors.*
import reactors.features.Steps
import reactors.lf as ast
import reactors.lf.LfParser
import reactors.tools.*

import java.io.ByteArrayOutputStream
import java.nio.file.Path

/** The generated `<Main>Main` object of an LF program, by reflection. */
final class GeneratedMain(f: Path, main: String):
  /** The execution time of the bodies of `program` (LF `@wcet`), as the generated `main` runs it.
    */
  val bodyTime: Reactor => BodyTime = Examples.bodyTimeOf(f, main)

  private val cls = Class.forName(s"${Examples.packageOf(f)}.${main}Main$$")
  private val obj = cls.getField("MODULE$").get(null)

  def config: RunConfig = cls.getMethod("config").invoke(obj).asInstanceOf[RunConfig]

  /** The main parameters that the command line can set; none if the object has no `params`. */
  def params: Vector[LfOptions.Param] =
    cls.getMethods
      .find(m => m.getName == "params" && m.getParameterCount == 0)
      .fold(Vector.empty[LfOptions.Param])(_.invoke(obj).asInstanceOf[Vector[LfOptions.Param]])

  def program(o: LfOptions.Overrides): Reactor =
    if o.values.isEmpty then cls.getMethod("program").invoke(obj).asInstanceOf[Reactor]
    else
      cls
        .getMethod("program", classOf[LfOptions.Overrides])
        .invoke(obj, o)
        .asInstanceOf[Reactor]

  /** Runs the generated `main` in this JVM; returns what it printed. */
  def main(args: Array[String]): String =
    val out = ByteArrayOutputStream()
    Console.withOut(out)(cls.getMethod("main", classOf[Array[String]]).invoke(obj, args))
    out.toString("UTF-8")

object GeneratedMain:
  def of(rel: String)(using LfParser): GeneratedMain =
    val f = LfPrograms.file(rel)
    val main = LfPrograms.load(f).mainClass.getOrElse(throw AssertionError(s"$rel: no main")).name
    GeneratedMain(f, main)

  def args(s: String): List[String] = s.split(" ").toList.filter(_.nonEmpty)

/** Steps of `features/031-parameters`. */
trait ParameterSteps extends LfToolsWorld:

  private var cliError = Option.empty[String]
  private var mainOutput = Option.empty[String]

  private def runWith(rel: String, args: String): Either[String, RunResult] =
    val g = GeneratedMain.of(rel)
    LfOptions
      .configure(g.params, g.config, GeneratedMain.args(args))
      .map { (o, cfg) =>
        val p = g.program(o)
        family.runSync(p, cfg, g.bodyTime(p))
      }

  When("""the LF program {string} runs with the arguments {string}""") {
    (rel: String, args: String) =>
      runWith(rel, args) match
        case Right(r) => result = Some(r)
        case Left(m)  => cliError = Some(m)
  }

  Then("""the arguments are rejected with an error that mentions {string}""") { (frag: String) =>
    cliError match
      case Some(m) => Steps.check(m.contains(frag), s"error '$m' does not mention '$frag'")
      case None    => throw AssertionError(s"the arguments were accepted; run: $result")
  }

  When("""the generated main of {string} runs with the arguments {string}""") {
    (rel: String, args: String) =>
      mainOutput = Some(GeneratedMain.of(rel).main(GeneratedMain.args(args).toArray))
  }

  Then("""the output of the generated main has a line that contains {string}""") { (s: String) =>
    val out = mainOutput.getOrElse(sys.error("the generated main did not run"))
    Steps.check(out.linesIterator.exists(_.contains(s)), s"no line with '$s' in:\n$out")
  }

  Then("""the generated program of {string} offers the parameters {string}""") {
    (rel: String, ps: String) =>
      val got = GeneratedMain
        .of(rel)
        .params
        .map(p => s"${p.name}: ${p.kind}${if p.width then " (width)" else ""}")
      Steps.equal(got.mkString(", "), ps, s"command-line parameters of $rel")
  }

  Then("""the run of {string} with the arguments {string} has the trace of {string}""") {
    (rel: String, args: String, other: String) =>
      val a = runWith(rel, args).fold(m => throw AssertionError(m), identity)
      val b = LfPrograms.run(family, other)
      Steps.equal(a.trace.map(_.toString), b.trace.map(_.toString), s"trace of $rel $args")
      Steps.equal(a.finalTag, b.finalTag, "final tag")
  }

  Then(
    """the generated program of every LF example with a main reactor offers exactly its main parameters of a settable type with a default"""
  ) { () =>
    val bad = for
      f <- Examples.lfFiles(Examples.lfDir)
      prog = LfPrograms.load(f)
      main <- prog.mainClass.toVector
      chain = Elaborator.linearize(prog, main)._1
      expected = chain
        .flatMap(_.cls.params)
        .distinctBy(_.name)
        .filter(p => p.init.isDefined && p.tpe.exists(t => settable(t)))
        .map(_.name)
      got = GeneratedMain(f, main.name).params.map(_.name)
      if got.toSet != expected.toSet
    yield s"${Examples.lfDir.relativize(f)}: expected ${expected.mkString(", ")}, got ${got.mkString(", ")}"
    Steps.equal(bad, Vector.empty, "programs whose offered parameters differ")
  }

  private def settable(t: ast.Type): Boolean = t match
    case ast.Type.TimeType               => true
    case ast.Type.Named(n, Nil, 0, None) =>
      Set("Int", "Long", "Double", "Float", "Boolean", "String")(n)
    case _ => false
