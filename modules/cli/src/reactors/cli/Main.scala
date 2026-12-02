package reactors.cli

import reactors.{Assembly, Reactor, RunConfig}
import reactors.lf as ast
import reactors.tools.*

import java.nio.file.{Files, Path}

/** Result of one command: exit code, standard output, standard error. */
final case class Outcome(code: Int, out: String, err: String)

/** `lfs`: tools for Lingua Franca and the Scala reactor runtime. */
object Cli:

  val usage: String =
    """usage: lfs [--parser typelevel|zio-blocks] <command> [options]
      |
      |  --parser: LF parser (default typelevel: cats-parse; zio-blocks: hand-written)
      |
      |  parse <file.lf>                      parse; print `ok` or the error
      |  fmt [--check] [--write] <file.lf>... format (print, check, or rewrite in place)
      |  check <file.lf>                      validate: names, references, widths, causality
      |  levels <file.lf> [--class C]         print reactions with their levels
      |  diagram <file.lf> [--mermaid] [--precedence] [--class C]
      |                                       Graphviz (default) or Mermaid diagram
      |  gen-scala <file.lf> [--package p] [--out dir] [--runtime typelevel|zio-blocks]
      |                                       generate Scala for a `target Scala` file and its imports;
      |                                       `main` runs on the given runtime (default typelevel)
      |  gen-lf <class> [--out file.lf]       export a Scala reactor program on the classpath to LF;
      |                                       <class> is a Reactor with a no-arg constructor or a
      |                                       generated `...Main` object
      |""".stripMargin

  private val parsers: Map[String, ast.LfParser] = Map(
    "typelevel" -> reactors.lf.typelevel.Parser,
    "zio-blocks" -> reactors.lf.zioblocks.Parser
  )

  def run(args: List[String]): Outcome = args match
    case "--parser" :: name :: rest =>
      parsers.get(name) match
        case Some(p) => Commands(using p).run(rest)
        case None    => Outcome(2, "", s"unknown parser $name\n$usage")
    case _ => Commands(using reactors.lf.typelevel.Parser).run(args)

/** The commands, with one LF parser. */
private final class Commands(using ast.LfParser):

  private def flag(args: List[String], f: String): Boolean = args.contains(f)
  private def opt(args: List[String], o: String): Option[String] =
    args.sliding(2).collectFirst { case List(`o`, v) => v }
  private def positional(args: List[String], withValue: Set[String]): List[String] =
    args
      .foldLeft((List.empty[String], false)) {
        case ((acc, true), _)                   => (acc, false)
        case ((acc, _), a) if withValue(a)      => (acc, true)
        case ((acc, _), a) if a.startsWith("-") => (acc, false)
        case ((acc, _), a)                      => (acc :+ a, false)
      }
      ._1

  private def show(ds: Vector[Diagnostic]): String = ds.map(_.toString).mkString("", "\n", "\n")

  def run(args: List[String]): Outcome = args match
    case "parse" :: rest                 => parse(rest)
    case "fmt" :: rest                   => fmt(rest)
    case "check" :: rest                 => check(rest)
    case "levels" :: rest                => levels(rest)
    case "diagram" :: rest               => diagram(rest)
    case "gen-scala" :: rest             => genScala(rest)
    case "gen-lf" :: rest                => genLf(rest)
    case ("-h" | "--help" | "help") :: _ => Outcome(0, Cli.usage, "")
    case _                               => Outcome(2, "", Cli.usage)

  private def one(rest: List[String], withValue: Set[String] = Set.empty)(
      f: Path => Outcome
  ): Outcome =
    positional(rest, withValue) match
      case List(p) => f(Path.of(p))
      case _       => Outcome(2, "", Cli.usage)

  private def parse(rest: List[String]): Outcome = one(rest) { p =>
    LfProgram.parse(Files.readString(p), p.toString) match
      case Right(_) => Outcome(0, "ok\n", "")
      case Left(ds) => Outcome(1, "", show(ds))
  }

  private def fmt(rest: List[String]): Outcome =
    val files = positional(rest, Set.empty).map(Path.of(_))
    if files.isEmpty then Outcome(2, "", Cli.usage)
    else
      val results = files.map { p =>
        val text = Files.readString(p)
        LfProgram.parse(text, p.toString).map(m => (p, text, ast.Formatter.format(m)))
      }
      val errors = results.collect { case Left(ds) => ds }.flatten.toVector
      val ok = results.collect { case Right(x) => x }
      if flag(rest, "--check") then
        val bad = ok.filter((_, t, f) => t != f).map(_._1.toString)
        val msg =
          bad.map(b => s"not formatted: $b").mkString("", "\n", if bad.isEmpty then "" else "\n")
        Outcome(if bad.isEmpty && errors.isEmpty then 0 else 1, "", show(errors) + msg)
      else if flag(rest, "--write") then
        ok.foreach((p, t, f) => if t != f then Files.writeString(p, f))
        Outcome(if errors.isEmpty then 0 else 1, "", if errors.isEmpty then "" else show(errors))
      else
        Outcome(
          if errors.isEmpty then 0 else 1,
          ok.map(_._3).mkString,
          if errors.isEmpty then "" else show(errors)
        )

  private def load(p: Path)(f: LfProgram => Outcome): Outcome =
    LfProgram.load(p) match
      case Left(ds)    => Outcome(1, "", show(ds))
      case Right(prog) => f(prog)

  private def check(rest: List[String]): Outcome = one(rest) { p =>
    load(p) { prog =>
      val ds = Validator.validate(prog)
      val errs = ds.count(_.isError)
      Outcome(
        if errs == 0 then 0 else 1,
        if errs == 0 then "ok\n" else "",
        if ds.isEmpty then "" else show(ds)
      )
    }
  }

  private def assembled(rest: List[String])(f: Assembly => Outcome): Outcome =
    one(rest, Set("--class")) { p =>
      load(p) { prog =>
        Elaborator.assemble(prog, opt(rest, "--class")) match
          case Left(ds)   => Outcome(1, "", show(ds))
          case Right(asm) => f(asm)
      }
    }

  private def levels(rest: List[String]): Outcome = assembled(rest) { asm =>
    val lines = asm.reactions.map { ri =>
      val dl = ri.inferredDeadline.fold("")(d => s" deadline ${d.show}")
      s"L${ri.level} ${ri.reaction.fqn}$dl"
    }
    Outcome(0, lines.mkString("", "\n", "\n"), asm.warnings.map(w => s"warning: $w\n").mkString)
  }

  private def diagram(rest: List[String]): Outcome = assembled(rest) { asm =>
    val o = Diagram.Options(precedence = flag(rest, "--precedence"))
    Outcome(0, if flag(rest, "--mermaid") then Diagram.mermaid(asm, o) else Diagram.dot(asm, o), "")
  }

  private def genScala(rest: List[String]): Outcome =
    val runtime = opt(rest, "--runtime").fold(Option(ScalaGenerator.Runtime.Typelevel))(
      ScalaGenerator.Runtime.named
    )
    runtime.fold(Outcome(2, "", s"unknown runtime; use typelevel or zio-blocks\n$Cli.usage")) {
      rt =>
        genScalaWith(rest, rt)
    }

  private def genScalaWith(rest: List[String], rt: ScalaGenerator.Runtime): Outcome =
    one(rest, Set("--package", "--out", "--runtime")) { p =>
      load(p) { prog =>
        val o = ScalaGenerator.Options(opt(rest, "--package").getOrElse("generated"), runtime = rt)
        val files = (prog.file +: prog.imported.keys.toVector).map { f =>
          val sub = if f == prog.file then prog else LfProgram(f, prog.imported(f), prog.imported)
          f -> ScalaGenerator.generate(sub, o)
        }
        val errs = files.collect { case (_, Left(ds)) => ds }.flatten
        if errs.exists(_.isError) then Outcome(1, "", show(errs))
        else
          opt(rest, "--out") match
            case Some(dir) =>
              val d = Path.of(dir)
              Files.createDirectories(d)
              val written = files.collect { case (f, Right(src)) =>
                val target =
                  d.resolve(Path.of(f).getFileName.toString.stripSuffix(".lf") + ".scala")
                Files.writeString(target, src)
                target.toString
              }
              Outcome(0, written.mkString("", "\n", "\n"), show(errs).trim)
            case None => Outcome(0, files.collect { case (_, Right(s)) => s }.mkString("\n"), "")
      }
    }

  /** Loads a reactor program by class name: a no-arg Reactor or a generated `...Main` object. */
  def instantiate(name: String): Either[String, (Reactor, Option[RunConfig])] =
    def obj(n: String): Option[Any] =
      try Some(Class.forName(n + "$").getField("MODULE$").get(null))
      catch case _: ReflectiveOperationException => None
    obj(name) match
      case Some(o) =>
        try
          val prog = o.getClass.getMethod("program").invoke(o).asInstanceOf[Reactor]
          val cfg = o.getClass.getMethod("config").invoke(o).asInstanceOf[RunConfig]
          Right(prog -> Some(cfg))
        catch case e: ReflectiveOperationException => Left(s"$name: $e")
      case None =>
        try
          Right(
            Class.forName(name).getDeclaredConstructor().newInstance().asInstanceOf[Reactor] -> None
          )
        catch case e: ReflectiveOperationException => Left(s"cannot instantiate $name: $e")

  private def genLf(rest: List[String]): Outcome =
    positional(rest, Set("--out")) match
      case List(cls) =>
        instantiate(cls).flatMap((r, cfg) =>
          LfExporter.toLf(r, cfg).left.map(_.mkString("\n"))
        ) match
          case Left(e)     => Outcome(1, "", e + "\n")
          case Right(text) =>
            opt(rest, "--out") match
              case Some(f) =>
                Files.writeString(Path.of(f), text)
                Outcome(0, f + "\n", "")
              case None => Outcome(0, text, "")
      case _ => Outcome(2, "", Cli.usage)

object Main:
  def main(args: Array[String]): Unit =
    val o = Cli.run(args.toList)
    if o.out.nonEmpty then print(o.out)
    if o.err.nonEmpty then System.err.print(o.err)
    sys.exit(o.code)
