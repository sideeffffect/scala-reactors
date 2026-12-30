package reactors.cli

import reactors.{Assembly, Reactor, RunConfig}
import reactors.lf as ast
import reactors.tools.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** Result of one command: exit code, standard output, standard error. */
final case class Outcome(code: Int, out: String, err: String)

/** One `lfs` tool: the tools for Lingua Franca and the Scala reactor runtime, with the LF parser
  * and the runtime of one library family. `runtime` is the package of the `LfMain` that a generated
  * `main` calls. Each `lfs-*` module has a `Main` with its own instance.
  */
final class Lfs(name: String, parser: ast.LfParser, runtime: String):

  val usage: String =
    s"""usage: $name <command> [options]
      |
      |  parse <file.lf>                      parse; print `ok` or the error
      |  fmt [--check] [--write] <file.lf>... format (print, check, or rewrite in place)
      |  check <file.lf>                      validate: names, references, widths, causality
      |  levels <file.lf> [--class C]         print reactions with their levels
      |  diagram <file.lf> [--mermaid] [--precedence] [--class C]
      |                                       Graphviz (default) or Mermaid diagram
      |  gen-scala <file.lf> [--package p] [--out dir]
      |                                       generate Scala for a `target Scala` file and its imports;
      |                                       `main` runs on the $runtime runtime
      |  gen-scala --tree <dir> --out dir [--package p]
      |                                       generate Scala for every `.lf` file under <dir>; one
      |                                       package per file: `a/B.lf` -> `p.a.b`
      |  gen-lf <class> [--out file.lf]       export a Scala reactor program on the classpath to LF;
      |                                       <class> is a Reactor with a no-arg constructor or a
      |                                       generated `...Main` object
      |""".stripMargin

  def run(args: List[String]): Outcome = Commands(usage, runtime)(using parser).run(args)

  def main(args: Array[String]): Unit =
    val o = run(args.toList)
    if o.out.nonEmpty then print(o.out)
    if o.err.nonEmpty then System.err.print(o.err)
    sys.exit(o.code)

/** The commands, with one LF parser. */
private final class Commands(usage: String, runtime: String)(using ast.LfParser):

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

  /** An error or a warning (that no `@allow` allows) fails a command; an info does not. */
  private def fails(ds: Vector[Diagnostic]): Boolean = ds.exists(d => d.isError || d.isWarning)

  def run(args: List[String]): Outcome = args match
    case "parse" :: rest                 => parse(rest)
    case "fmt" :: rest                   => fmt(rest)
    case "check" :: rest                 => check(rest)
    case "levels" :: rest                => levels(rest)
    case "diagram" :: rest               => diagram(rest)
    case "gen-scala" :: rest             => genScala(rest)
    case "gen-lf" :: rest                => genLf(rest)
    case ("-h" | "--help" | "help") :: _ => Outcome(0, usage, "")
    case _                               => Outcome(2, "", usage)

  private def one(rest: List[String], withValue: Set[String] = Set.empty)(
      f: Path => Outcome
  ): Outcome =
    positional(rest, withValue) match
      case List(p) => f(Path.of(p))
      case _       => Outcome(2, "", usage)

  /** The text of `p`, or a "file not found" diagnostic (as `LfProgram.load` reports it). */
  private def read(p: Path): Either[Vector[Diagnostic], String] =
    if Files.isRegularFile(p) then Right(Files.readString(p))
    else
      val f = p.toAbsolutePath.normalize.toString
      Left(Vector(Diagnostic(Severity.Error, "file not found", f, ast.Pos.none)))

  private def parse(rest: List[String]): Outcome = one(rest) { p =>
    read(p).flatMap(LfProgram.parse(_, p.toString)) match
      case Right(_) => Outcome(0, "ok\n", "")
      case Left(ds) => Outcome(1, "", show(ds))
  }

  private def fmt(rest: List[String]): Outcome =
    val files = positional(rest, Set.empty).map(Path.of(_))
    if files.isEmpty then Outcome(2, "", usage)
    else
      val results = files.map { p =>
        read(p).flatMap(text =>
          LfProgram.parse(text, p.toString).map(m => (p, text, ast.Formatter.format(m)))
        )
      }
      val errors = results.collect { case Left(ds) => ds }.flatten.toVector
      val ok = results.collect { case Right(x) => x }
      if flag(rest, "--check") then
        val bad = ok.filter((_, t, f) => t != f).map(_._1.toString)
        val msg =
          bad.map(b => s"not formatted: $b").mkString("", "\n", if bad.isEmpty then "" else "\n")
        val errs = if errors.isEmpty then "" else show(errors)
        Outcome(if bad.isEmpty && errors.isEmpty then 0 else 1, "", errs + msg)
      else if flag(rest, "--write") then
        ok.foreach((p, t, f) => if t != f then Files.writeString(p, f): Unit)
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
      val bad = fails(ds)
      Outcome(if bad then 1 else 0, if bad then "" else "ok\n", if ds.isEmpty then "" else show(ds))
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
      s"L${ri.level} ${ri.fqn}$dl"
    }
    Outcome(0, lines.mkString("", "\n", "\n"), "")
  }

  private def diagram(rest: List[String]): Outcome = assembled(rest) { asm =>
    val o = Diagram.Options(precedence = flag(rest, "--precedence"))
    Outcome(0, if flag(rest, "--mermaid") then Diagram.mermaid(asm, o) else Diagram.dot(asm, o), "")
  }

  private def genScala(rest: List[String]): Outcome =
    (opt(rest, "--tree"), opt(rest, "--out")) match
      case (Some(dir), Some(out)) => genTree(rest, Path.of(dir), Path.of(out))
      case (Some(_), None)        => Outcome(2, "", usage)
      case (None, _)              => genFile(rest)

  /** Every `.lf` file under `root`, each in its own package, written to `out` with the same tree.
    */
  private def genTree(rest: List[String], dir: Path, out: Path): Outcome =
    val root = dir.toAbsolutePath.normalize
    if Files.isDirectory(root) then genTreeOf(rest, root, out)
    else
      val d = Diagnostic(Severity.Error, "directory not found", root.toString, ast.Pos.none)
      Outcome(1, "", show(Vector(d)))

  private val scalaKeywords = Set(
    "abstract",
    "case",
    "catch",
    "class",
    "def",
    "do",
    "else",
    "enum",
    "export",
    "extends",
    "false",
    "final",
    "finally",
    "for",
    "given",
    "if",
    "implicit",
    "import",
    "lazy",
    "match",
    "new",
    "null",
    "object",
    "override",
    "package",
    "private",
    "protected",
    "return",
    "sealed",
    "super",
    "then",
    "throw",
    "trait",
    "true",
    "try",
    "type",
    "val",
    "var",
    "while",
    "with",
    "yield"
  )

  // A package segment that is a Scala keyword (lf/imports/Import.lf) is quoted.
  private def segment(s: String): String = if scalaKeywords(s) then s"`$s`" else s

  private def genTreeOf(rest: List[String], root: Path, out: Path): Outcome =
    val base = opt(rest, "--package").getOrElse("generated")
    def packageOf(file: String): String =
      val rel = root.relativize(Path.of(file).toAbsolutePath.normalize)
      val parts = rel.iterator.asScala.map(_.toString).toVector
      val last = parts.last.stripSuffix(".lf").toLowerCase.filter(_.isLetterOrDigit)
      (base +: parts.init.map(_.toLowerCase) :+ last).map(segment).mkString(".")
    val lfFiles =
      Files.walk(root).iterator.asScala.filter(_.toString.endsWith(".lf")).toVector.sorted
    val results = lfFiles.map { f =>
      LfProgram
        .load(f)
        .flatMap { prog =>
          val o = ScalaGenerator.Options(runtime, packageOf(prog.file), Some(packageOf))
          ScalaGenerator.generateFilesWithWarnings(prog, o)
        }
        .map(root.relativize(f) -> _)
    }
    val errs = results.collect {
      case Left(ds)            => ds
      case Right((_, (_, ws))) => ws
    }.flatten
    if fails(errs) then Outcome(1, "", show(errs))
    else
      val written = results.collect { case Right((rel, (g, _))) =>
        val target = out.resolve(rel.toString.stripSuffix(".lf") + ".scala")
        Files.createDirectories(target.getParent)
        writeGenerated(target, g)
      }.flatten
      Outcome(0, written.mkString("", "\n", "\n"), if errs.isEmpty then "" else show(errs))

  /** Writes the classes to `target` (`X.scala`) and the main object, if any, next to it
    * (`X.main.scala`). Returns the paths written.
    */
  private def writeGenerated(target: Path, g: ScalaGenerator.Generated): Vector[String] =
    Files.writeString(target, g.source)
    val main = g.main.map { (_, src) =>
      val t =
        target.resolveSibling(target.getFileName.toString.stripSuffix(".scala") + ".main.scala")
      Files.writeString(t, src)
      t.toString
    }
    target.toString +: main.toVector

  private def genFile(rest: List[String]): Outcome =
    one(rest, Set("--package", "--out")) { p =>
      load(p) { prog =>
        val o = ScalaGenerator.Options(runtime, opt(rest, "--package").getOrElse("generated"))
        val files = (prog.file +: prog.imported.keys.toVector).map { f =>
          val sub = if f == prog.file then prog else LfProgram(f, prog.imported(f), prog.imported)
          f -> ScalaGenerator.generateFilesWithWarnings(sub, o)
        }
        val errs = files.collect {
          case (_, Left(ds))       => ds
          case (_, Right((_, ws))) => ws
        }.flatten
        if fails(errs) then Outcome(1, "", show(errs))
        else
          opt(rest, "--out") match
            case Some(dir) =>
              val d = Path.of(dir)
              Files.createDirectories(d)
              val written = files.collect { case (f, Right((g, _))) =>
                writeGenerated(
                  d.resolve(Path.of(f).getFileName.toString.stripSuffix(".lf") + ".scala"),
                  g
                )
              }.flatten
              Outcome(0, written.mkString("", "\n", "\n"), show(errs).trim)
            case None =>
              Outcome(
                0,
                files.collect { case (_, Right((g, _))) => g.text }.mkString("\n"),
                show(errs).trim
              )
      }
    }

  /** Loads a reactor program by class name: a generated `...Main` object (an object with
    * `program()`), or a no-arg Reactor class (whose companion object is not a program).
    */
  def instantiate(name: String): Either[String, (Reactor, Option[RunConfig])] =
    def obj(n: String): Option[Any] =
      // `null`: the receiver of a static field in Java reflection.
      try Some(Class.forName(n + "$").getField("MODULE$").get(null))
      catch case _: ReflectiveOperationException => None
    obj(name).filter(_.getClass.getMethods.exists(_.getName == "program")) match
      case Some(o) =>
        try
          val prog = o.getClass.getMethod("program").invoke(o).asInstanceOf[Reactor]
          val cfg = o.getClass.getMethod("config").invoke(o).asInstanceOf[RunConfig]
          Right(prog -> Some(cfg))
        catch case e: (ReflectiveOperationException | ClassCastException) => Left(s"$name: $e")
      case None =>
        try
          Right(
            Class.forName(name).getDeclaredConstructor().newInstance().asInstanceOf[Reactor] -> None
          )
        catch
          case e: (ReflectiveOperationException | ClassCastException) =>
            Left(s"cannot instantiate $name: $e")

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
      case _ => Outcome(2, "", usage)
