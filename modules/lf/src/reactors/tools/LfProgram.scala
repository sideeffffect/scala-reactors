package reactors.tools

import reactors.lf as ast

import java.nio.file.{Files, Path}

/** `Info` is printed and never fails; `Warning` has a [[reactors.Warning]] kind. */
enum Severity derives CanEqual:
  case Error, Warning, Info

final case class Diagnostic(
    severity: Severity,
    message: String,
    file: String,
    pos: ast.Pos,
    kind: Option[reactors.Warning] = None
):
  def isError: Boolean = severity == Severity.Error
  def isWarning: Boolean = severity == Severity.Warning
  override def toString: String =
    val where = if pos == ast.Pos.none then file else s"$file:${pos.line}:${pos.column}"
    s"${severity.toString.toLowerCase}${kind.fold("")(k => s"[${k.id}]")}: $where: $message"

object Diagnostic:
  def warning(kind: reactors.Warning, message: String, file: String, pos: ast.Pos): Diagnostic =
    Diagnostic(Severity.Warning, message, file, pos, Some(kind))

/** A reactor class with the file that declares it. */
final case class ClassRef(cls: ast.Reactor, file: String) derives CanEqual:
  def name: String = cls.name.getOrElse(Path.of(file).getFileName.toString.stripSuffix(".lf"))

/** A parsed LF file and the files it imports, transitively. */
final case class LfProgram(
    file: String,
    model: ast.Model,
    imported: Map[String, ast.Model]
):

  /** Reactor classes visible in the main file: local ones and imports (with aliases). */
  lazy val classes: Map[String, ClassRef] =
    val local = model.reactors.map(r => ClassRef(r, file)).map(c => c.name -> c)
    local.toMap ++ importedClasses(file, model)

  /** Classes that `m` (in file `from`) imports, under their local names. A class that an imported
    * file itself imports is visible too. `seen` stops at import cycles.
    */
  private def importedClasses(
      from: String,
      m: ast.Model,
      seen: Set[String] = Set.empty
  ): Map[String, ClassRef] =
    m.imports.flatMap { imp =>
      imp.source match
        case ast.ImportSource.File(p) =>
          val path = LfProgram.resolve(from, p)
          imported.get(path).filterNot(_ => seen(path)).toList.flatMap { im =>
            val all = importedClasses(path, im, seen + from) ++
              im.reactors.map(r => ClassRef(r, path)).map(c => c.name -> c).toMap
            imp.reactors.flatMap(ir => all.get(ir.name).map(c => ir.alias.getOrElse(ir.name) -> c))
          }
        case ast.ImportSource.Package(_) => Nil
    }.toMap

  /** Classes visible from a given file (for resolving names inside imported classes). */
  def classesOf(f: String): Map[String, ClassRef] =
    if f == file then classes
    else
      val m = imported(f)
      m.reactors.map(r => ClassRef(r, f)).map(c => c.name -> c).toMap ++ importedClasses(f, m)

  def mainClass: Option[ClassRef] =
    model.reactors.find(r => r.kind != ast.ReactorKind.Plain).map(r => ClassRef(r, file))

object LfProgram:

  def resolve(from: String, rel: String): String =
    Path.of(from).toAbsolutePath.getParent.resolve(rel).normalize.toString

  def fromString(text: String, file: String = "<input>.lf")(using
      ast.LfParser
  ): Either[Vector[Diagnostic], LfProgram] =
    parse(text, file).map(m => LfProgram(file, m, Map.empty))

  def parse(text: String, file: String)(using
      parser: ast.LfParser
  ): Either[Vector[Diagnostic], ast.Model] =
    parser
      .parse(text)
      .left
      .map(e => Vector(Diagnostic(Severity.Error, e.message, file, ast.Pos(e.line, e.column))))

  /** Loads a file and all files it imports with `from "file.lf"`. */
  def load(path: Path)(using ast.LfParser): Either[Vector[Diagnostic], LfProgram] =
    val file = path.toAbsolutePath.normalize.toString
    def read(f: String): Either[Vector[Diagnostic], ast.Model] =
      if !Files.exists(Path.of(f)) then
        Left(Vector(Diagnostic(Severity.Error, "file not found", f, ast.Pos.none)))
      else parse(Files.readString(Path.of(f)), f)
    read(file).flatMap { root =>
      // Local accumulators of the import walk (a tool, not the model); they do not escape.
      var errors = Vector.empty[Diagnostic]
      var done = Map.empty[String, ast.Model]
      def visit(from: String, m: ast.Model): Unit =
        m.imports.foreach { imp =>
          imp.source match
            case ast.ImportSource.File(p) =>
              val f = resolve(from, p)
              if !done.contains(f) && f != file then
                if !Files.exists(Path.of(f)) then
                  errors :+= Diagnostic(
                    Severity.Error,
                    s"file not found: $p (resolved to $f)",
                    from,
                    imp.pos
                  )
                else
                  read(f) match
                    case Right(im) =>
                      done += f -> im
                      visit(f, im)
                    case Left(es) => errors ++= es
            case ast.ImportSource.Package(p) =>
              errors :+= Diagnostic.warning(
                reactors.Warning.PackageImport,
                s"package import <$p> is not supported; its classes are unknown",
                from,
                imp.pos
              )
        }
      visit(file, root)
      if errors.exists(_.isError) then Left(errors)
      else
        val prog = LfProgram(file, root, done)
        // Each imported name must be a class of the file (or one that the file imports).
        val missing = ((file -> root) +: done.toVector.sortBy(_._1)).flatMap { (from, m) =>
          m.imports.flatMap { imp =>
            imp.source match
              case ast.ImportSource.File(p) =>
                val f = resolve(from, p)
                val visible =
                  if f == file then root.reactors.map(r => ClassRef(r, f).name).toSet
                  else prog.classesOf(f).keySet
                imp.reactors
                  .filterNot(ir => visible(ir.name))
                  .map(ir =>
                    Diagnostic(Severity.Error, s"no reactor class ${ir.name} in $p", from, imp.pos)
                  )
              case ast.ImportSource.Package(_) => Nil
          }
        }
        if missing.nonEmpty then Left(errors ++ missing) else Right(prog)
    }
