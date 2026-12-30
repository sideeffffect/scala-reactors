package reactors.tools

import reactors.Warning
import reactors.lf as ast

/** `@allow("id", ...)` on an LF statement (own extension, see
  * `features/033-warnings/033-warnings.md`): the warnings of these kinds at this statement do not
  * fail the tool. Every other warning fails it. An allow that suppresses nothing, or an unknown id,
  * is an error.
  */
object Allows:

  val name = "allow"

  /** One `@allow` on a statement: file and position of the statement, and its kinds. */
  final case class Site(file: String, pos: ast.Pos, kinds: Vector[Warning])

  /** The kinds of an attribute list, or the errors of its `@allow`s. */
  def kindsOf(as: List[ast.Attribute]): Either[Vector[String], Vector[Warning]] =
    val results = as
      .filter(_.name == name)
      .map { a =>
        if a.params.isEmpty then Vector(Left("@allow needs at least one warning id"))
        else
          a.params.toVector.map {
            case ast.AttrParam(None, Some(ast.Literal.Str(raw))) =>
              val id = SupervisionLf.unquote(raw)
              Warning.of(id).toRight(s"unknown warning id \"$id\" in @allow$known")
            case p => Left(s"@allow takes warning ids as strings, got $p")
          }
      }
      .flatten
    val errs = results.collect { case Left(e) => e }
    if errs.nonEmpty then Left(errs.toVector)
    else Right(results.collect { case Right(k) => k }.toVector)

  private val known = Warning.values.map(_.id).mkString("; known: ", ", ", "")

  /** The kinds that a connection allows and that assembly reports (for the runtime's `allow`). */
  def assemblyKinds(c: ast.Connection): Vector[Warning] =
    kindsOf(c.attributes).toOption.toVector.flatten.filter(Warning.assemblyKinds)

  /** Statements of a file with their attributes and positions. */
  private def statements(m: ast.Model): Vector[(List[ast.Attribute], ast.Pos)] =
    def members(ms: List[ast.Member]): Vector[(List[ast.Attribute], ast.Pos)] =
      ms.toVector.flatMap {
        case x: ast.Mode                    => members(x.members)
        case x: ast.StateVar                => Vector(x.attributes -> x.pos)
        case x: ast.Input                   => Vector(x.attributes -> x.pos)
        case x: ast.Output                  => Vector(x.attributes -> x.pos)
        case x: ast.Timer                   => Vector(x.attributes -> x.pos)
        case x: ast.Action                  => Vector(x.attributes -> x.pos)
        case x: ast.Watchdog                => Vector(x.attributes -> x.pos)
        case x: ast.Instantiation           => Vector(x.attributes -> x.pos)
        case x: ast.Connection              => Vector(x.attributes -> x.pos)
        case x: ast.Reaction                => Vector(x.attributes -> x.pos)
        case _: (ast.Preamble | ast.Method) => Vector.empty
      }
    m.target.toVector.map(t => t.attributes -> t.pos) ++
      m.imports.map(i => i.attributes -> i.pos) ++
      m.reactors.flatMap(r => (r.attributes -> r.pos) +: members(r.members))

  /** The `@allow` sites of a file, and the errors of bad `@allow`s. */
  def sites(file: String, m: ast.Model): (Vector[Site], Vector[Diagnostic]) =
    val found = statements(m).filter(_._1.exists(_.name == name)).map { (as, pos) =>
      kindsOf(as) match
        case Right(ks) => Left(Site(file, pos, ks))
        case Left(es)  => Right(es.map(e => Diagnostic(Severity.Error, e, file, pos)))
    }
    (found.collect { case Left(s) => s }, found.collect { case Right(ds) => ds }.flatten)

  /** Applies the `@allow`s of `prog` to the diagnostics of one tool. A warning whose statement
    * allows its kind is dropped. An allow of a kind that `checked` holds and that nothing at its
    * statement gave is an error, for statements of the files in `own` and only when there is no
    * other error (a failed tool may have skipped the check that would use it).
    */
  def apply(
      prog: LfProgram,
      diags: Vector[Diagnostic],
      checked: Set[Warning],
      own: Set[String]
  ): Vector[Diagnostic] =
    val files = (prog.file -> prog.model) +: prog.imported.toVector.sortBy(_._1)
    val all = files.map(sites(_, _))
    val ss = all.flatMap(_._1)
    val bad = all.flatMap(_._2).filter(d => own(d.file))
    val allows = ss.flatMap(s => s.kinds.map(k => (s.file, s.pos, k))).toSet
    def isAllowed(d: Diagnostic) = d.isWarning && d.kind.exists(k => allows((d.file, d.pos, k)))
    val (allowed, kept) = diags.partition(isAllowed)
    val used = allowed.flatMap(d => d.kind.map(k => (d.file, d.pos, k))).toSet
    val unused =
      if kept.exists(_.isError) || bad.nonEmpty then Vector.empty
      else
        ss.filter(s => own(s.file)).flatMap { s =>
          s.kinds.distinct
            .filter(k => checked(k) && !used((s.file, s.pos, k)))
            .map(k =>
              Diagnostic(
                Severity.Error,
                s"unused @allow(\"${k.id}\"): no ${k.id} warning here",
                s.file,
                s.pos
              )
            )
        }
    kept ++ bad ++ unused
