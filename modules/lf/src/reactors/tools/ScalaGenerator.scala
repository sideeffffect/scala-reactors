package reactors.tools

import reactors.lf as ast

/** LF (`target Scala`) to Scala source, on top of the `reactors` functional model.
  *
  * Each LF class becomes a class and a trait `Body` of immutable definitions: elements are values,
  * listed in the overridden `Reactor` members (`inputs`, `timers`, `reactions`, ...). State
  * variables are the fields of the record type `S` (`reactors.Rec`), with a `withX` per field.
  *
  * Conventions for target code: a reaction body (and a deadline, tardy or watchdog handler) is a
  * pure lambda `(s, v) => (newState, effects)`: `s` is the state (`s.n`, `s.withN(1)`), `v` the
  * `View` (`v.get(x)`, `v(x)`, `v.present(x)`, `v.elapsed`); effects are `y := v`,
  * `a.scheduled(v, d)`, `M.reset.effect`, `w.started()`, `Effects.stop`, combined with `++`. A
  * mutation body returns `(newState, Mutation[?])`. Ports, actions, timers, modes and parameters
  * are in scope by their LF names; a child's port is `c.reactor.p`.
  */
object ScalaGenerator:

  private val word = raw"[A-Za-z_][A-Za-z0-9_]*".r
  private val definition =
    raw"^(\s*)(?:(?:final|sealed|abstract|case|implicit|lazy|private\[\w+\]|opaque)\s+)*(?:class|object|trait|enum|type|def|val|var)\s+([A-Za-z_][A-Za-z0-9_]*)".r

  /** Top-level names defined by the file-level preambles of `m` (at the least indentation, outside
    * braces), sorted. Givens and extensions are not found.
    */
  private def preambleNames(m: ast.Model): Vector[String] =
    m.preambles
      .flatMap { p =>
        val lines = p.code.raw.linesIterator.toVector
        val indent = lines.filter(_.trim.nonEmpty).map(_.takeWhile(_.isWhitespace).length)
        val base = indent.minOption.getOrElse(0)
        val depths = lines.scanLeft(0)((d, l) => d + l.count(_ == '{') - l.count(_ == '}'))
        lines.zip(depths).flatMap { (l, d) =>
          definition
            .findFirstMatchIn(l)
            .filter(mm => d == 0 && mm.group(1).nn.length == base)
            .map(_.group(2).nn)
        }
      }
      .distinct
      .sorted
      .toVector

  /** `runtime` is the package of the `LfMain` that a generated `main` calls (for example
    * `reactors.typelevel`). `packageOf` maps an LF file path to the Scala package of its classes
    * (default: `pkg`).
    */
  final case class Options(
      runtime: String,
      pkg: String = "generated",
      packageOf: Option[String => String] = None
  )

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

  /** Names of `Reactor` members that a declaration must not shadow, and names the generated code
    * uses (`S`, `Shape`, `Body`). `name`, `parent`, `fqn`, `decls`, `bankIndex` and `parentMode`
    * were members of the earlier DSL; they stay reserved (feature 022 scenarios).
    */
  val reservedNames: Set[String] = Set(
    "startup",
    "shutdown",
    "reset",
    "inputs",
    "outputs",
    "timers",
    "actions",
    "watchdogs",
    "modes",
    "children",
    "connections",
    "reactions",
    "supervisors",
    "lfExtras",
    "initial",
    "onReset",
    "S",
    "Shape",
    "Body",
    "name",
    "parent",
    "fqn",
    "decls",
    "className",
    "typeParams",
    "bankIndex",
    "parentMode",
    "toString",
    "hashCode",
    "equals",
    "getClass"
  )

  def ident(n: String): String = if scalaKeywords(n) then s"`$n`" else n

  def lit(s: String): String =
    val e = s.flatMap {
      case '\\' => "\\\\"
      case '"'  => "\\\""
      case '\n' => "\\n"
      case '\r' => "\\r"
      case '\t' => "\\t"
      case c    => c.toString
    }
    "\"" + e + "\""

  private val unitMap = Map(
    "ns" -> "ns",
    "nsec" -> "ns",
    "nsecs" -> "ns",
    "us" -> "us",
    "usec" -> "us",
    "usecs" -> "us",
    "ms" -> "ms",
    "msec" -> "ms",
    "msecs" -> "ms",
    "s" -> "sec",
    "sec" -> "sec",
    "secs" -> "sec",
    "second" -> "sec",
    "seconds" -> "sec",
    "min" -> "minutes",
    "mins" -> "minutes",
    "minute" -> "minutes",
    "minutes" -> "minutes",
    "h" -> "hours",
    "hour" -> "hours",
    "hours" -> "hours",
    "d" -> "days",
    "day" -> "days",
    "days" -> "days",
    "week" -> "weeks",
    "wk" -> "weeks",
    "weeks" -> "weeks"
  )

  /** Reaction attribute `@wcet(t)` (upstream: worst-case execution time). Here it is the execution
    * time of the body on the platform: the generated main runs with `BodyTime.Virtual`.
    */
  val Wcet = "wcet"

  /** The warning kinds of the generator. */
  val kinds: Set[reactors.Warning] = Set(
    reactors.Warning.PackageImport,
    reactors.Warning.HostIgnored,
    reactors.Warning.TypeArgsIgnored,
    reactors.Warning.EnclaveOnFederate,
    reactors.Warning.SerializerIgnored,
    reactors.Warning.TardyWithoutBody,
    reactors.Warning.TargetPropertyIgnored
  )

  /** The generated sources of one LF file: the reactor classes (capture-checked, in safe mode) and,
    * for a main or federated reactor, the main object in its own file (`mainName.scala`): a program
    * entry point stays outside safe mode.
    */
  final case class Generated(source: String, main: Option[(String, String)]):
    /** Both files, the main object last. */
    def text: String = (source +: main.toList.map(_._2)).mkString("\n")

  /** Generates the Scala files for one LF file. A warning (of the generator or of the validator)
    * that no `@allow` allows fails it.
    */
  def generateFiles(prog: LfProgram, o: Options): Either[Vector[Diagnostic], Generated] =
    generateFilesWithWarnings(prog, o).flatMap((g, ds) =>
      if ds.exists(_.isWarning) then Left(ds) else Right(g)
    )

  /** As [[generateFiles]], with the infos and the warnings (that no `@allow` allows) of a
    * successful generation.
    */
  def generateFilesWithWarnings(
      prog: LfProgram,
      o: Options
  ): Either[Vector[Diagnostic], (Generated, Vector[Diagnostic])] =
    Gen(prog, o).run()

  /** The text of the generated files ([[Generated.text]]). */
  def generate(prog: LfProgram, o: Options): Either[Vector[Diagnostic], String] =
    generateFiles(prog, o).map(_.text)

  /** As [[generate]], with the infos and the warnings of a successful generation. */
  def generateWithWarnings(
      prog: LfProgram,
      o: Options
  ): Either[Vector[Diagnostic], (String, Vector[Diagnostic])] =
    generateFilesWithWarnings(prog, o).map((g, ds) => (g.text, ds))

  // One generation run. Its builders and flags are local to `run()` (text output, not the model).
  private final class Gen(prog: LfProgram, o: Options):
    private val file = prog.file
    private val diags = Vector.newBuilder[Diagnostic]
    private val classes = StringBuilder()
    private val mainOut = StringBuilder()
    // The file that `line` writes to: the classes, or the main object (tool-local state).
    private var out = classes
    private def err(m: String, p: ast.Pos): Unit = diags += Diagnostic(Severity.Error, m, file, p)
    private def warn(k: reactors.Warning, m: String, p: ast.Pos): Unit =
      diags += Diagnostic.warning(k, m, file, p)
    private def info(m: String, p: ast.Pos) = diags += Diagnostic(Severity.Info, m, file, p)
    private def line(indent: Int, s: String): Unit =
      if s.isEmpty then out ++= "\n" else out ++= ("  " * indent) + s + "\n"
    private def block(indent: Int, code: String): Unit =
      reactors.Code.dedent(code).split("\n", -1).foreach(l => line(indent, l))

    def run(): Either[Vector[Diagnostic], (Generated, Vector[Diagnostic])] =
      val m = prog.model
      m.target match
        case Some(t) if t.name == "Scala" => ()
        case Some(t)                      =>
          err(s"target ${t.name} is not Scala; only `target Scala` can be generated", t.pos)
        case None => err("missing `target Scala`", ast.Pos.none)
      val ds = diags.result()
      if ds.exists(_.isError) then Left(ds)
      else
        header(m)
        m.reactors.foreach(reactor)
        val mainName = m.reactors.find(_.kind != ast.ReactorKind.Plain).map { r =>
          out = mainOut
          mainObject(m, r)
          out = classes
          s"${className(r)}Main"
        }
        // The validator's warnings fail generation too (as lfc validates before it generates).
        // Its errors do not (generation never depended on them); with them, the validator may
        // have skipped the checks that use an allow, so only the generator's kinds are checked.
        val v = Validator.all(prog)
        val checked = if v.exists(_.isError) then kinds else kinds ++ Validator.kinds
        val all =
          Allows(prog, (diags.result() ++ v.filter(_.isWarning)).distinct, checked, Set(file))
        if all.exists(_.isError) then Left(all)
        else Right(Generated(classes.result(), mainName.map(_ -> mainOut.result())) -> all)

    private def fileClassName: String =
      java.nio.file.Path.of(file).getFileName.toString.stripSuffix(".lf")

    private def className(r: ast.Reactor): String = r.name.getOrElse(fileClassName)

    private def header(m: ast.Model): Unit =
      line(
        0,
        s"// Generated from ${java.nio.file.Path.of(file).getFileName} by reactors-lf. Do not edit."
      )
      line(0, s"package ${o.pkg}")
      line(0, "")
      // Reactor code is capture-checked and in safe mode (the main object is in its own file).
      line(0, "import language.experimental.captureChecking")
      line(0, "import language.experimental.safe")
      line(0, "")
      line(0, "import reactors.*")
      m.imports.foreach { imp =>
        imp.reactors.foreach(ir => importLine(ir).foreach(line(0, _)))
        imp.source match
          case ast.ImportSource.Package(p) =>
            warn(
              reactors.Warning.PackageImport,
              s"package import <$p>: classes must exist in ${o.pkg}",
              imp.pos
            )
          case _ => ()
      }
      // File-level preambles of imported files (also transitively) are visible, as in upstream C
      // (ImportedType.lf): import the names they define that this file uses (no unused import).
      o.packageOf.foreach { pkgOf =>
        lazy val used = word.findAllIn(ast.Formatter.format(m.copy(imports = Nil))).toSet
        prog.imported.toVector
          .sortBy(_._1)
          .map((f, im) => (pkgOf(f), preambleNames(im).filter(used)))
          .filter((p, ns) => p != o.pkg && ns.nonEmpty)
          .foreach { (p, ns) =>
            line(
              0,
              if ns.sizeIs == 1 then s"import $p.${ns.head}"
              else ns.mkString(s"import $p.{", ", ", "}")
            )
          }
      }
      m.preambles.foreach { p =>
        line(0, "")
        block(0, p.code.raw)
      }

    /** The import of an imported reactor class, if it is in another package or renamed. */
    private def importLine(ir: ast.ImportedReactor): Option[String] =
      val local = ir.alias.getOrElse(ir.name)
      val pkg = (o.packageOf, prog.classes.get(local)) match
        case (Some(f), Some(c)) => f(c.file)
        case _                  => o.pkg
      (pkg == o.pkg, ir.alias) match
        case (true, None)     => None
        case (true, Some(a))  => Some(s"import $pkg.{${ir.name} as $a}")
        case (false, None)    => Some(s"import $pkg.${ir.name}")
        case (false, Some(a)) => Some(s"import $pkg.{${ir.name} as $a}")

    // Expressions and types

    def time(t: ast.Time): String = t match
      case ast.Time.Interval(v, u) =>
        unitMap.get(u) match
          case Some(su) => s"$v.$su"
          case None     =>
            err(s"invalid time unit $u", ast.Pos.none)
            "Duration.Zero"
      case ast.Time.Forever => "Duration.Forever"
      case ast.Time.Never   => "Duration.Never"

    def expr(e: ast.Expr, asTime: Boolean = false): String = e match
      case ast.Expr.Lit(ast.Literal.Int(v)) =>
        if asTime && v == 0 then "Duration.Zero"
        else if v.isValidInt then v.toString
        else s"${v}L"
      case ast.Expr.Lit(ast.Literal.Str(s))   => s
      case ast.Expr.Lit(ast.Literal.Char(s))  => s
      case ast.Expr.Lit(ast.Literal.Float(s)) =>
        if s.startsWith(".") then "0" + s else if s.startsWith("-.") then "-0" + s.drop(1) else s
      case ast.Expr.Lit(b: ast.Literal.Bool) => b.raw.toLowerCase
      case ast.Expr.TimeExpr(t)              => time(t)
      // `this.` keeps the parent's bank_index visible inside a bank's member lambda.
      case ast.Expr.ParamRef("bank_index") => "this.bank_index"
      case ast.Expr.ParamRef(n)            => ident(n)
      case ast.Expr.CodeExpr(c)            => c.raw.trim
      case ast.Expr.Braced(xs)             => xs.map(expr(_)).mkString("Vector(", ", ", ")")
      case ast.Expr.Bracket(xs)            => xs.map(expr(_)).mkString("Vector(", ", ", ")")
      case ast.Expr.Paren(xs)              => xs.map(expr(_)).mkString("(", ", ", ")")

    def init(i: ast.Initializer, asTime: Boolean = false): String = i match
      case ast.Initializer.Assign(e)  => expr(e, asTime)
      case ast.Initializer.Braced(xs) => xs.map(expr(_)).mkString("Vector(", ", ", ")")
      case ast.Initializer.Paren(xs)  => xs.map(expr(_)).mkString("(", ", ", ")")

    def tpe(t: ast.Type, pos: ast.Pos): String = t match
      case ast.Type.TimeType                   => "Duration"
      case ast.Type.Named(n, args, stars, arr) =>
        if stars > 0 || arr.isDefined then
          err(s"C pointer or array type ${TypeText.of(t)} in Scala", pos)
        val a = if args.isEmpty then "" else args.map(tpe(_, pos)).mkString("[", ", ", "]")
        n.replace("::", ".") + a
      case ast.Type.CodeType(c) => c.raw.trim

    private def literal(e: ast.Expr): Boolean = e match
      case ast.Expr.TimeExpr(_) | ast.Expr.Lit(_) => true
      case _                                      => false

    private def isTime(t: Option[ast.Type]): Boolean = t.contains(ast.Type.TimeType)

    private def initSource(i: ast.Initializer): String = i match
      case ast.Initializer.Assign(e)  => exprSource(e)
      case ast.Initializer.Braced(xs) => xs.map(exprSource).mkString("{", ", ", "}")
      case ast.Initializer.Paren(xs)  => xs.map(exprSource).mkString("(", ", ", ")")

    /** LF source of an expression, for metadata. */
    private def exprSource(e: ast.Expr): String = e match
      case ast.Expr.Lit(ast.Literal.Int(v))           => v.toString
      case ast.Expr.Lit(ast.Literal.Str(s))           => s
      case ast.Expr.Lit(ast.Literal.Char(s))          => s
      case ast.Expr.Lit(ast.Literal.Float(s))         => s
      case ast.Expr.Lit(b: ast.Literal.Bool)          => b.raw
      case ast.Expr.TimeExpr(ast.Time.Interval(v, u)) => s"$v $u"
      case ast.Expr.TimeExpr(ast.Time.Forever)        => "forever"
      case ast.Expr.TimeExpr(ast.Time.Never)          => "never"
      case ast.Expr.ParamRef(n)                       => n
      case ast.Expr.CodeExpr(c)                       => s"{= ${c.raw.trim} =}"
      case ast.Expr.Braced(xs)                        => xs.map(exprSource).mkString("{", ", ", "}")
      case ast.Expr.Bracket(xs)                       => xs.map(exprSource).mkString("[", ", ", "]")
      case ast.Expr.Paren(xs)                         => xs.map(exprSource).mkString("(", ", ", ")")

    private def widthExpr(w: ast.WidthSpec, pos: ast.Pos, ctx: Scope): (String, String) = w match
      case ast.WidthSpec.Variable =>
        err("inferred widths `[]` are not supported in Scala", pos)
        ("1", "")
      case ast.WidthSpec.Terms(ts) =>
        val parts = ts.map {
          case ast.WidthTerm.Width(n)     => (n.toString, n.toString)
          case ast.WidthTerm.Param(p)     => (ident(p), p)
          case ast.WidthTerm.WidthOf(ref) =>
            (s"${portRef(ref, ctx)}.width", s"widthof(${show(ref)})")
          case ast.WidthTerm.CodeTerm(c) => (c.raw.trim, s"{= ${c.raw.trim} =}")
        }
        (parts.map(_._1).mkString(" + "), parts.map(_._2).mkString(" + "))

    private def show(r: ast.VarRef): String = r.container.fold(r.variable)(c => s"$c.${r.variable}")

    // Scopes

    /** Names visible in one reactor body: which instances are banks, which names are modes, and, in
      * a `federated reactor`, its federates by name (`None` outside a federation).
      */
    private final case class Scope(
        banks: Set[String],
        modes: Set[String],
        timersActions: Set[String],
        federates: Option[Map[String, ast.Instantiation]] = None,
        singles: Map[String, String] = Map.empty
    ):
      def inFederation: Boolean = federates.isDefined

    /** The coordination, computed once (a bad value is reported once). */
    private lazy val coordinationCase: String = coordination

    /** LF target property `coordination` as a `Coordination` case. */
    private def coordination: String =
      prog.model.target.flatMap(_.config).map(_.pairs).getOrElse(Nil).collectFirst {
        case kv if kv.key == "coordination" => kv.value
      } match
        case None                                    => "Coordination.Centralized"
        case Some(ast.Element.Path("decentralized")) => "Coordination.Decentralized"
        case Some(ast.Element.Path("centralized"))   => "Coordination.Centralized"
        case Some(other)                             =>
          err(s"coordination must be centralized or decentralized, not $other", ast.Pos.none)
          "Coordination.Centralized"

    /** LF host `user@address:port` (user ignored) as a `Host`; no port: the default. */
    private def hostExpr(h: String, pos: ast.Pos): String =
      val noUser = h.substring(h.indexOf('@') + 1)
      val (addr, port) =
        if noUser.startsWith("[") then
          val end = noUser.indexOf(']')
          (noUser.substring(1, end), noUser.substring(end + 1).stripPrefix(":"))
        else if noUser.count(_ == ':') == 1 then
          (noUser.takeWhile(_ != ':'), noUser.dropWhile(_ != ':').drop(1))
        else (noUser, "")
      if port.isEmpty then s"Host(${lit(addr)})"
      else
        port.toIntOption match
          case Some(n) => s"Host(${lit(addr)}, $n)"
          case None    =>
            err(s"bad port in host $h", pos)
            s"Host(${lit(addr)})"

    /** `@name(d)` with one time: `forever` gives None. Also `@name(0)`. */
    private def timeAttr(
        attrs: List[ast.Attribute],
        name: String,
        pos: ast.Pos
    ): Option[Option[String]] =
      attrs.find(_.name == name).map { a =>
        a.params match
          case List(ast.AttrParam(_, Some(ast.Time.Forever)))             => None
          case List(ast.AttrParam(_, Some(t: ast.Time)))                  => Some(time(t))
          case List(ast.AttrParam(_, Some(ast.Literal.Int(z)))) if z == 0 => Some("Duration.Zero")
          case _                                                          =>
            err(s"@$name needs one time, e.g. @$name(10 ms) or @$name(forever)", pos)
            None
      }

    private def portRef(ref: ast.VarRef, s: Scope): String =
      val base = ref.container match
        case None                  => ident(ref.variable)
        case Some(c) if s.banks(c) => s"${ident(c)}.ports(_.${ident(ref.variable)})"
        case Some(c)               => s"${ident(c)}.${ident(ref.variable)}"
      if ref.interleaved then s"interleaved($base)" else base

    private def classOf(name: String): Option[ast.Reactor] = classRef(name).map(_.cls)

    private def classRef(name: String): Option[ClassRef] = prog.classesOf(file).get(name)

    /** Text of a type parameter: `T` or target code such as `{= T: Ordering =}`. */
    private def typeParamText(t: ast.TypeParam): String = t match
      case ast.TypeParam.Ids(ids)     => ids.mkString(".")
      case ast.TypeParam.CodeParam(c) => c.raw.trim

    /** The name of a type parameter: its first identifier. */
    private def typeParamName(t: String): String = t.takeWhile(c => c.isLetterOrDigit || c == '_')

    private def typeParamName(t: ast.TypeParam): String = typeParamName(typeParamText(t))

    /** Direct base classes of a class declared in file `f`. */
    private def directBases(r: ast.Reactor, f: String): List[ClassRef] =
      r.superClasses.flatMap { s =>
        val found = prog.classesOf(f).get(s)
        if found.isEmpty then err(s"unknown base class $s", r.pos)
        found
      }

    /** Parameters with bases first; a redeclared parameter keeps its first position and takes the
      * last declaration (its type and default).
      */
    private def allParams(
        r: ast.Reactor,
        f: String,
        seen: Set[String] = Set.empty
    ): List[ast.Parameter] =
      val name = r.name.getOrElse("")
      if seen(name) then
        err(s"cyclic inheritance through $name", r.pos)
        Nil
      else
        val inherited = directBases(r, f).flatMap(b => allParams(b.cls, b.file, seen + name))
        // A redefined parameter keeps the position of the first definition (VectorMap.updated).
        (inherited ++ r.params)
          .foldLeft(scala.collection.immutable.VectorMap.empty[String, ast.Parameter])((m, p) =>
            m.updated(p.name, p)
          )
          .values
          .toList

    /** All classes of the inheritance chain of `r` (declared in `f`), bases first, each once. */
    private def chain(r: ast.Reactor, f: String, seen: Set[String] = Set.empty): List[ClassRef] =
      val name = r.name.getOrElse("")
      if seen(name) then Nil
      else
        (directBases(r, f).flatMap(b => chain(b.cls, b.file, seen + name)) :+ ClassRef(r, f))
          .distinctBy(k => (k.file, k.name))

    /** Members of a class body with their mode: a mode's members follow the mode. */
    private def flatten(ms: List[ast.Member]): List[(Option[String], ast.Member)] =
      ms.flatMap {
        case m: ast.Mode => (None, m) :: m.members.map(x => (Some(m.name.getOrElse("")), x))
        case x           => List((None, x))
      }

    /** `withX`: the update method of state `x` in its record (see `reactors.Rec`). */
    private def withName(n: String): String = ident("with" + n.capitalize)

    private def stateType(st: ast.StateVar): String =
      st.tpe match
        case Some(t) => handles(tpe(t, st.pos))
        case None    =>
          err(s"state ${st.name} needs a type in Scala", st.pos)
          "Any"

    /** Reactor classes in a state type are handles of created reactors, as `Mutation.create` gives
      * them: pure views `C^{}`. Without it, a footprint gives each `C` its own root capability.
      */
    private def handles(t: String): String =
      val names =
        prog.classesOf(file).keys.toList.sortBy(-_.length).map(java.util.regex.Pattern.quote)
      if names.isEmpty then t
      else
        val cls = raw"(?<![A-Za-z0-9_$$.])" + names.mkString("(?:", "|", ")") +
          raw"(?![A-Za-z0-9_$$.])(?:\[[^\[\]]*\])?"
        cls.r.replaceAllIn(
          t,
          m => java.util.regex.Matcher.quoteReplacement(s"${m.matched}^{}")
        )

    /** `x = (init: T)`: the typed initial value of a state variable. */
    private def stateInit(st: ast.StateVar): String =
      val i = st.init match
        case Some(x) => init(x, isTime(st.tpe))
        case None    =>
          err(s"state ${st.name} needs an initial value in Scala", st.pos)
          "???"
      s"($i: ${stateType(st)})"

    private def modeArg(m: Option[String]): Option[String] = m.map(n => s"Some(${ident(n)})")

    private def reactor(r: ast.Reactor): Unit =
      val name = className(r)
      val all = r.members
      val flat = flatten(all)
      flat.foreach {
        case (Some(_), m: ast.Mode) => err("modes cannot nest", m.pos)
        case _                      => ()
      }
      val memberAll = flat.map(_._2)
      val federated = r.kind == ast.ReactorKind.Federated
      val scope = Scope(
        memberAll.collect { case i: ast.Instantiation if i.width.isDefined => i.name }.toSet,
        memberAll.collect { case m: ast.Mode => m.name.getOrElse("") }.toSet,
        memberAll.collect {
          case t: ast.Timer  => t.name
          case a: ast.Action => a.name
        }.toSet,
        Option.when(federated)(all.collect { case i: ast.Instantiation => i.name -> i }.toMap),
        memberAll.collect {
          case i: ast.Instantiation if i.width.isEmpty => i.name -> i.reactorClass
        }.toMap
      )
      if !federated then
        r.host.foreach(_ => warn(reactors.Warning.HostIgnored, "`at host` is ignored", r.pos))
      if federated then
        all.foreach {
          case _: (ast.Instantiation | ast.Connection | ast.Preamble | ast.Method) => ()
          case _                                                                   =>
            err(
              "a federated reactor holds only federates, connections, preambles and methods",
              r.pos
            )
        }
      val tparams = r.typeParams.map(typeParamText)
      val tnames = tparams.map(typeParamName)
      val tp = if tparams.isEmpty then "" else tparams.mkString("[", ", ", "]")
      val tn = if tnames.isEmpty then "" else tnames.mkString("[", ", ", "]")
      val baseRefs = directBases(r, file)
      val inherited = baseRefs.flatMap(b => allParams(b.cls, b.file)).map(_.name).toSet
      val params = allParams(r, file).map { p =>
        val t = p.tpe.map(tpe(_, r.pos))
        val d = p.init.map(i => " = " + init(i, isTime(p.tpe)))
        if t.isEmpty then err(s"parameter ${p.name} needs a type in Scala", r.pos)
        s"val ${ident(p.name)}: ${t.getOrElse("Any")}${d.getOrElse("")}"
      }
      def targsOf(b: ClassRef): List[String] = b.cls.typeParams.map(typeParamName)
      val mixins = baseRefs.map { b =>
        val names = targsOf(b)
        names.filterNot(tnames.contains).foreach { n =>
          err(s"base class ${b.name} has type parameter $n; declare it in ${name} too", r.pos)
        }
        val targs = if names.isEmpty then "" else names.mkString("[", ", ", "]")
        s"${ident(b.name)}.Body$targs"
      }
      val base =
        if federated then
          s"Federation($coordinationCase${r.host.fold("")(h => ", " + hostExpr(h, r.pos))})"
        else "Reactor"
      line(0, "")
      r.comments.foreach(c => line(0, s"// ${c.text}"))
      line(
        0,
        s"class ${ident(name)}$tp(${params.mkString(", ")}) extends ${base}, ${ident(name)}.Body$tn" +
          (if tparams.isEmpty then "" else ":")
      )
      if tparams.nonEmpty then
        line(
          1,
          s"override def typeParams: Vector[String] = Vector(${tnames.map(lit).mkString(", ")})"
        )
      line(0, "")
      line(0, s"object ${ident(name)}:")
      helpers(1, flat)
      // The state record of the class: the shapes of its bases and its own state variables.
      val ownStates = flat.collect { case (m, st: ast.StateVar) => (m, st) }
      if !federated then
        val shapeParams = (tnames :+ "S").mkString("[", ", ", "]")
        val baseShapes = baseRefs.map(b =>
          s"${ident(b.name)}.Shape${(targsOf(b) :+ "S").mkString("[", ", ", "]")}"
        )
        val fields = ownStates.map { (_, st) =>
          val t = stateType(st)
          s"val ${ident(st.name)}: $t; def ${withName(st.name)}(v: $t): S"
        }
        val rec =
          if fields.isEmpty then "reactors.Rec" else fields.mkString("reactors.Rec { ", "; ", " }")
        line(1, s"type Shape$shapeParams = ${(baseShapes :+ rec).mkString(" & ")}")
      val bodyBase = if federated then "Federation" else "Reactor"
      line(1, s"trait Body$tp extends ${(bodyBase +: mixins).mkString(", ")}:")
      val header = out.length
      baseHelperImports(r).foreach(line(2, _))
      if !federated then
        line(2, s"type S <: ${ident(name)}.Shape${(tnames :+ "S").mkString("[", ", ", "]")}")
      r.params.foreach(p => checkName(p.name, r.pos))
      val own = r.params.filterNot(p => inherited(p.name))
      own.foreach { p =>
        line(2, s"val ${ident(p.name)}: ${p.tpe.fold("Any")(tpe(_, r.pos))}")
      }
      val extras = Vector.newBuilder[String]
      own.foreach { p =>
        val src = p.init.fold("")(initSource)
        val lfType = p.tpe.fold("")(TypeText.of)
        extras += s"reactors.LfExtra.Param(${lit(p.name)}, ${lit(lfType)}, ${lit(src)}, ${ident(p.name)})"
      }
      body(2, r, flat, scope, extras)
      if out.length == header then // empty body: drop the ":"
        out.setLength(header - 2)
        out ++= "\n"

    /** The preambles and methods of a class body, in its companion object: a body may call them (a
      * method of the reactor would capture the reactor). An LF method is a function of its
      * arguments; it does not see the parameters or the state.
      */
    private def helpers(ind: Int, ms: List[(Option[String], ast.Member)]): Unit =
      ms.foreach {
        case (_, p: ast.Preamble) => block(ind, p.code.raw)
        case (_, m: ast.Method)   =>
          val args = m.args.map(a => s"${ident(a.name)}: ${a.tpe.fold("Any")(tpe(_, m.pos))}")
          val ret = m.returnType.fold("")(t => s": ${tpe(t, m.pos)}")
          line(ind, s"def ${ident(m.name)}(${args.mkString(", ")})$ret =")
          block(ind + 1, m.code.raw)
        case _ => ()
      }

    /** Names that the preambles and methods of class `c` define (in its companion object). */
    private def helperNames(c: ast.Reactor): Vector[String] =
      val ms = flatten(c.members).map(_._2)
      val pre = preambleNames(ast.Model(None, Nil, ms.collect { case p: ast.Preamble => p }, Nil))
      (pre ++ ms.collect { case m: ast.Method => m.name }).distinct

    /** Imports of the helpers of the base classes of `r` that `r` uses (a subclass sees them, as in
      * LF; an unused import would be a warning).
      */
    private def baseHelperImports(r: ast.Reactor): List[String] =
      lazy val used = word
        .findAllIn(
          ast.Formatter.format(prog.model.copy(imports = Nil, preambles = Nil, reactors = List(r)))
        )
        .toSet
      chain(r, file).init.flatMap { c =>
        val ns = helperNames(c.cls).filter(used)
        Option.when(ns.nonEmpty) {
          val qual = s"${o.packageOf.fold(o.pkg)(_(c.file))}.${ident(c.name)}"
          if ns.sizeIs == 1 then s"import $qual.${ident(ns.head)}"
          else ns.map(ident).mkString(s"import $qual.{", ", ", "}")
        }
      }

    /** `override def m: T = super.m ++ Vector(...)`, if `items` is not empty. */
    private def listed(ind: Int, m: String, t: String, items: Seq[List[String]]): Unit =
      if items.nonEmpty then
        // The element type is explicit: the inferred one would mix the capture sets.
        line(ind, s"override def $m: $t = super.$m ++ $t(")
        items.zipWithIndex.foreach { (ls, i) =>
          val sep = if i < items.size - 1 then "," else ""
          ls.init.foreach(l => line(ind + 1, l))
          line(ind + 1, ls.last + sep)
        }
        line(ind, ")")

    /** The members of a class body: declarations as values, then the lists that the `Reactor`
      * members return.
      */
    private def body(
        ind: Int,
        r: ast.Reactor,
        ms: List[(Option[String], ast.Member)],
        s: Scope,
        extras: collection.mutable.Builder[String, Vector[String]]
    ): Unit =
      val federated = r.kind == ast.ReactorKind.Federated
      // Preambles and methods are in the companion object (`helpers`).
      ms.foreach {
        case (_, p: ast.Preamble) =>
          extras += s"reactors.LfExtra.Preamble(${lit(p.code.raw)})"
        case (mode, m: ast.Method) =>
          val meta = m.args.map(a => s"${lit(a.name)} -> ${lit(a.tpe.fold("")(TypeText.of))}")
          extras += s"reactors.LfExtra.method(${modeArg(mode).getOrElse("None")}, ${lit(m.name)}, Vector(${meta
              .mkString(", ")}), ${m.returnType
              .fold("None")(t => s"Some(${lit(TypeText.of(t))})")}, ${lit(m.code.raw)}, ${m.const})"
        case _ => ()
      }
      val modes = ms.collect { case (_, m: ast.Mode) => m }
      modes.foreach { m =>
        val n = m.name.getOrElse("")
        if reservedNames(n) then err(s"mode name $n clashes with a Reactor member", m.pos)
        val resets = ms.collect { case (Some(`n`), st: ast.StateVar) if st.reset => st }
        val onReset =
          if resets.isEmpty then ""
          else
            ", onReset = (s: S) => s" + resets
              .map(st => s".${withName(st.name)}(${stateInit(st)})")
              .mkString
        line(
          ind,
          s"val ${ident(n)}: reactors.Mode[S] = reactors.Mode.named[S](${lit(n)}, initial = ${m.initial}$onReset)"
        )
      }
      val inputs = Vector.newBuilder[String]
      val outputs = Vector.newBuilder[String]
      val timers = Vector.newBuilder[String]
      val actions = Vector.newBuilder[String]
      ms.foreach {
        case (_, p: ast.Input) =>
          port(ind, p.name, p.tpe, p.width, isInput = true, p.pos, s)
          inputs += ident(p.name)
        case (_, p: ast.Output) =>
          port(ind, p.name, p.tpe, p.width, isInput = false, p.pos, s)
          outputs += ident(p.name)
        case (mode, t: ast.Timer) =>
          checkName(t.name, t.pos)
          val off = t.offset.fold("Duration.Zero")(expr(_, asTime = true))
          val per = t.period.fold("None")(e => s"Some(${expr(e, asTime = true)})")
          val rest = modeArg(mode).map(m => s", mode = $m").toList ++
            srcMap("offset" -> t.offset, "period" -> t.period).map(m => s", lfSources = $m")
          line(
            ind,
            s"val ${ident(t.name)}: reactors.Timer = reactors.Timer.named(${lit(t.name)}, $off, $per${rest.mkString})"
          )
          timers += ident(t.name)
        case (mode, a: ast.Action) if !a.attributes.exists(_.name == SupervisionLf.name) =>
          checkName(a.name, a.pos)
          val t = a.tpe.fold("Unit")(tpe(_, a.pos))
          val physical = a.origin.contains(ast.ActionOrigin.Physical)
          val md = a.minDelay.fold("Duration.Zero")(expr(_, asTime = true))
          val msp = a.minSpacing.fold("None")(e => s"Some(${expr(e, asTime = true)})")
          val pol =
            a.policy.map(_.stripPrefix("\"").stripSuffix("\"")).getOrElse("defer").capitalize
          val rest = modeArg(mode).map(m => s", mode = $m").toList ++
            srcMap("minDelay" -> a.minDelay, "minSpacing" -> a.minSpacing)
              .map(m => s", lfSources = $m")
          line(
            ind,
            s"val ${ident(a.name)}: reactors.Action[$t] = reactors.Action.named[$t](${lit(a.name)}, $physical, $md, $msp, Policy.$pol, ${lit(
                a.tpe
                  .fold("")(TypeText.of)
              )}${rest.mkString})"
          )
          actions += ident(a.name)
        case (_, st: ast.StateVar) =>
          checkName(st.name, st.pos)
          val src = st.init.fold("")(initSource)
          extras += s"reactors.LfExtra.state(${modeArg(ms.collectFirst {
              case (m, x) if x eq st => m
            }.flatten)
              .getOrElse("None")}, ${lit(st.name)}, ${lit(st.tpe.fold("")(TypeText.of))}, ${lit(src)}, ${st.reset})"
        case _ => ()
      }
      // Watchdogs after actions: a handler may schedule them.
      val watchdogs = Vector.newBuilder[String]
      ms.foreach {
        case (mode, w: ast.Watchdog) =>
          checkName(w.name, w.pos)
          val effs = w.effects.map {
            case ast.Effect.Ref(ref) if ref.container.isEmpty => ident(ref.variable)
            case e                                            =>
              err(s"watchdog ${w.name}: effect $e must be an action", w.pos)
              "???"
          }
          val m = modeArg(mode).fold("")(x => s", mode = $x")
          val head =
            s"val ${ident(w.name)}: reactors.Watchdog = reactors.Watchdog.named(${lit(w.name)}, ${expr(w.timeout, asTime = true)}$m)"
          line(ind, head)
          // The handler's effects are its capture set (typed builder); an empty handler with
          // effects is the identity.
          if !w.code.raw.trim.isEmpty || effs.nonEmpty then
            line(ind + 1, ".handler[S]")
            chained("effects", effs).foreach(l => line(ind + 2, l))
            val b = codeBlock(w.code, mutation = false)
            line(ind + 2, s".withCode(${lit(w.code.raw)}) ${b.head}")
            b.tail.foreach(l => line(ind + 2, l))
          if !literal(w.timeout) then
            extras += s"reactors.LfExtra.source(${ident(w.name)}, \"timeout\", ${lit(exprSource(w.timeout))})"
          watchdogs += ident(w.name)
        case _ => ()
      }
      val children = Vector.newBuilder[String]
      ms.foreach {
        case (mode, i: ast.Instantiation) =>
          instance(ind, i, mode, s, extras).foreach(children += _)
        case _ => ()
      }
      // Supervisors after their children.
      val supervisors = Vector.newBuilder[String]
      ms.foreach {
        case (mode, a: ast.Action) =>
          a.attributes
            .find(_.name == SupervisionLf.name)
            .flatMap(supervisor(ind, a, _, s, mode))
            .foreach(supervisors += _)
        case _ => ()
      }
      if !federated then
        val states = chain(r, file).flatMap(c => flatten(c.cls.members)).collect {
          case (m, st: ast.StateVar) => (m, st)
        }
        val fields = states.map((_, st) => s"${ident(st.name)} = ${stateInit(st)}")
        line(ind, s"override def initial: S = reactors.Rec.of[S](${fields.mkString(", ")})")
        val resets = states.collect { case (None, st) if st.reset => st }
        if resets.nonEmpty then
          line(
            ind,
            "override def onReset: S -> S = (s: S) => s" + resets
              .map(st => s".${withName(st.name)}(${stateInit(st)})")
              .mkString
          )
      // State fields and their types, for footprints.
      val fields =
        if federated then Nil
        else
          chain(r, file).flatMap(c => flatten(c.cls.members)).collect {
            case (_, st: ast.StateVar) =>
              st.name -> stateType(st)
          }
      val connections = Vector.newBuilder[List[String]]
      val reactions = Vector.newBuilder[List[String]]
      ms.foreach {
        case (mode, c: ast.Connection) => connection(c, s, mode).foreach(connections += List(_))
        case (mode, x: ast.Reaction)   => reaction(x, s, mode, fields).foreach(reactions += _)
        case _                         => ()
      }
      def one(xs: Vector[String]) = xs.map(List(_))
      listed(ind, "inputs", "Vector[reactors.PortDecl[?]]", one(inputs.result()))
      listed(ind, "outputs", "Vector[reactors.PortDecl[?]]", one(outputs.result()))
      listed(ind, "timers", "Vector[reactors.Timer]", one(timers.result()))
      listed(ind, "actions", "Vector[reactors.Action[?]]", one(actions.result()))
      listed(ind, "watchdogs", "Vector[reactors.Watchdog]", one(watchdogs.result()))
      listed(
        ind,
        "modes",
        "Vector[reactors.Mode[S]]",
        one(modes.map(m => ident(m.name.getOrElse(""))).toVector)
      )
      listed(ind, "children", "Vector[reactors.Child[?]]", one(children.result()))
      listed(ind, "supervisors", "Vector[reactors.Supervisor]", one(supervisors.result()))
      listed(ind, "connections", "Vector[reactors.Connection]", connections.result())
      listed(ind, "reactions", "Vector[reactors.Reaction[S]]", reactions.result())
      listed(ind, "lfExtras", "Vector[reactors.LfExtra]", one(extras.result()))

    /** `, lfSources = Map(...)` content for fields given by non-literal expressions. */
    private def srcMap(fields: (String, Option[ast.Expr])*): Option[String] =
      val kv = fields.collect {
        case (f, Some(e)) if !literal(e) => s"${lit(f)} -> ${lit(exprSource(e))}"
      }
      Option.when(kv.nonEmpty)(kv.mkString("Map(", ", ", ")"))

    /** `.m(a, b, c, d)` calls of at most 4 arguments each (the arities of the typed builder). */
    private def chained(m: String, xs: List[String]): List[String] =
      xs.grouped(4).map(g => s".$m(${g.mkString(", ")})").toList

    private val BankRef = raw"([A-Za-z0-9_$$`]+)\.ports(\(_\..+\))".r

    /** [[chained]] for the elements of a reaction, in order. A bank port `b.p` gets a call of its
      * own, `.m(b)(_.p)`: the body then may use `b(i).p`.
      */
    private def declared(m: String, xs: List[String]): List[String] = xs match
      case Nil                   => Nil
      case BankRef(b, p) :: rest => s".$m($b)$p" :: declared(m, rest)
      case _                     =>
        val (now, later) = xs.span(!BankRef.matches(_))
        chained(m, now) ++ declared(m, later)

    /** `{ code }` as lines. An empty body (`{= =}`) is the identity: the state is unchanged, with
      * no effects (and no changes, for a mutation).
      */
    private def codeBlock(code: ast.Code, mutation: Boolean): List[String] =
      val src =
        if !code.raw.trim.isEmpty then code.raw
        else if mutation then "(s, _) => (s, reactors.Mutation.unit)"
        else "(s, _) => (s, reactors.Effects.none)"
      val lines = reactors.Code.dedent(src).split("\n", -1).toList
      ("{" :: lines.map(l => if l.isEmpty then l else "  " + l)) :+ "}"

    /** The field of the `Child` value of a single child `n` (the field `n` is the child reactor).
      */
    private def childName(n: String): String = ident(s"${n}_child")

    private def checkName(n: String, pos: ast.Pos): Unit =
      if reservedNames(n) then err(s"name $n clashes with a Reactor member", pos)

    private def port(
        ind: Int,
        n: String,
        t: Option[ast.Type],
        w: Option[ast.WidthSpec],
        isInput: Boolean,
        pos: ast.Pos,
        s: Scope
    ): Unit =
      checkName(n, pos)
      val st = t.fold("Unit")(tpe(_, pos))
      val lfT = lit(t.fold("")(TypeText.of))
      w match
        case None =>
          val f = if isInput then "Input" else "Output"
          line(ind, s"val ${ident(n)}: $f[$st] = $f.named[$st](${lit(n)}, $lfT)")
        case Some(ws) =>
          val (e, src) = widthExpr(ws, pos, s)
          line(
            ind,
            s"val ${ident(n)}: reactors.MultiPort[$st] = reactors.MultiPort.named[$st](${lit(n)}, $lfT, $isInput, $e, ${lit(src)})"
          )

    /** Declares a child; returns its name. */
    private def instance(
        ind: Int,
        i: ast.Instantiation,
        mode: Option[String],
        s: Scope,
        extras: collection.mutable.Builder[String, Vector[String]]
    ): Option[String] =
      checkName(i.name, i.pos)
      if !s.inFederation then
        i.host.foreach(_ => warn(reactors.Warning.HostIgnored, "`at host` is ignored", i.pos))
      val cls = classOf(i.reactorClass)
      val generic = cls.forall(_.typeParams.nonEmpty)
      if !generic && i.typeArgs.nonEmpty then
        warn(
          reactors.Warning.TypeArgsIgnored,
          s"${i.reactorClass} is not generic; type arguments are ignored",
          i.pos
        )
      val targs =
        if i.typeArgs.isEmpty || !generic then ""
        else i.typeArgs.map(tpe(_, i.pos)).mkString("[", ", ", "]")
      val clsParams = classRef(i.reactorClass).toList.flatMap(c => allParams(c.cls, c.file))
      val paramTypes = clsParams.map(p => p.name -> isTime(p.tpe)).toMap
      val args = i.args.map(a =>
        s"${ident(a.param)} = ${init(a.init, paramTypes.getOrElse(a.param, false))}"
      )
      val clsType = s"${ident(i.reactorClass)}$targs"
      def argSources(child: String = ident(i.name)): Unit =
        i.args.foreach {
          case ast.Assignment(p, ast.Initializer.Assign(e)) if !literal(e) =>
            extras += s"reactors.LfExtra.source($child, ${lit(s"arg:$p")}, ${lit(exprSource(e))})"
          case _ => ()
        }
      val enclave = i.attributes.exists(_.name == "enclave")
      def maxwait = Elaborator.maxwaitOf(i) match
        case Some(Right(d)) => Some(s"maxwait = Some(Duration.nanos(${d.toNanos}L))")
        case Some(Left(e))  =>
          err(e, i.pos)
          None
        case None => None
      def opts: String =
        (Option.when(enclave)("enclave = true").toList ++ maxwait.toList ++
          modeArg(mode).map(m => s"mode = $m").toList).map(", " + _).mkString
      if !s.inFederation then
        Elaborator.onUnhandledFaultOf(i, federate = false).foreach(_.left.foreach(err(_, i.pos)))
      i.width match
        case None if s.inFederation =>
          if enclave then
            warn(
              reactors.Warning.EnclaveOnFederate,
              "@enclave on a federate is ignored: a federate is one",
              i.pos
            )
          val at = i.host.fold("Host.local")(hostExpr(_, i.pos))
          val fmaxwait =
            timeAttr(i.attributes, "maxwait", i.pos).flatten.fold("None")(d => s"Some($d)")
          val policy = Elaborator.onUnhandledFaultOf(i, federate = true) match
            case Some(Right(p)) if p != reactors.OnUnhandledFault.StopFederation =>
              s", onUnhandledFault = OnUnhandledFault.$p"
            case Some(Left(e)) =>
              err(e, i.pos)
              ""
            case _ => ""
          line(
            ind,
            s"val ${ident(i.name)}: reactors.Federate[$clsType] = reactors.Federate.named(${lit(i.name)}, $clsType(${args.mkString(", ")}), $at, $fmaxwait$policy)"
          )
          argSources()
          Some(ident(i.name))
        case Some(_) if s.inFederation =>
          err("a bank of federates is not supported", i.pos)
          None
        case None =>
          // The child reactor is a field, so that a body names its ports as paths (`c.out`), which
          // capture checking tracks; the `Child` value is `c_child`.
          val child = childName(i.name)
          line(ind, s"val ${ident(i.name)}: $clsType = $clsType(${args.mkString(", ")})")
          line(
            ind,
            s"val $child: reactors.Child.One[$clsType] = reactors.Child.named(${lit(i.name)}, ${ident(i.name)}$opts)"
          )
          argSources(child)
          Some(child)
        case Some(w) =>
          val (e, _) = widthExpr(w, i.pos, Scope(Set.empty, Set.empty, Set.empty))
          val hasIndex = clsParams.exists(_.name == "bank_index")
          val all = (if hasIndex then List("bank_index = bank_index") else Nil) ++ args
          // In target code, `bank_index` is the member's index (as in C).
          val usesIndex = hasIndex || args.exists(a =>
            "\\bbank_index\\b".r.findFirstIn(a.replace("this.bank_index", "")).isDefined
          )
          val param = if usesIndex then "bank_index" else "_"
          line(
            ind,
            s"val ${ident(i.name)}: reactors.Bank[$clsType] = reactors.Bank.named(${lit(i.name)}, $e$opts)($param => $clsType(${all.mkString(", ")}))"
          )
          val widthSrc = w match
            case ast.WidthSpec.Terms(List(ast.WidthTerm.Width(_))) => None
            case _ => Some(widthExpr(w, i.pos, Scope(Set.empty, Set.empty, Set.empty))._2)
          widthSrc.foreach(src =>
            extras += s"reactors.LfExtra.source(${ident(i.name)}, \"width\", ${lit(src)})"
          )
          argSources()
          Some(ident(i.name))

    /** `val sup_supervisor = reactors.Supervisor.named(...)` and `val sup = sup_supervisor.faults`:
      * in LF the action is the supervisor's faults. Returns the supervisor's name.
      */
    private def supervisor(
        ind: Int,
        a: ast.Action,
        at: ast.Attribute,
        s: Scope,
        mode: Option[String]
    ): Option[String] =
      checkName(a.name, a.pos)
      if a.origin.contains(ast.ActionOrigin.Physical) then
        err(s"supervisor ${a.name} must be a logical action", a.pos)
      SupervisionLf.parse(at) match
        case Left(es) =>
          es.foreach(err(_, a.pos))
          None
        case Right(spec) =>
          def dir(d: SupervisionLf.Dir): String = d match
            case SupervisionLf.Dir.Switch(m, h) =>
              s"Directive.switch(${ident(m)}.${if h then "history" else "reset"})"
            case other => s"Directive.$other"
          val children = spec.children
            .map(n => if s.banks(n) then s"${ident(n)}.members" else s"${childName(n)}.members")
            .mkString(" ++ ")
          // `Strategy.watching` keeps pure views of the watchdogs.
          val watched = spec.watch.map { (c, w) =>
            if s.banks(c) then s"${ident(c)}.members.map(_.${ident(w)})*"
            else s"${ident(c)}.${ident(w)}"
          }
          val rules = spec.rules.map((k, d) => s"FaultKind.$k -> ${dir(d)}")
          val base = reactors.Strategy()
          val args = Vector(
            s"RestartScope.${spec.scope}",
            dir(spec.default),
            s"Vector(${rules.mkString(", ")})",
            spec.restartAfter.fold(s"Duration.nanos(${base.restartDelay.toNanos}L)")(time),
            spec.maxRestarts.getOrElse(base.maxRestarts).toString,
            spec.within.fold(s"Duration.nanos(${base.within.toNanos}L)")(time)
          )
          val sv = ident(s"${a.name}_supervisor")
          val m = modeArg(mode).fold("")(x => s", $x")
          line(
            ind,
            s"val $sv: reactors.Supervisor = reactors.Supervisor.named(${lit(a.name)}, $children, reactors.Strategy(${args
                .mkString(", ")})${watched.map(w => s".watching($w)").mkString}$m)"
          )
          line(ind, s"val ${ident(a.name)}: reactors.Action[Vector[reactors.Fault]] = $sv.faults")
          Some(sv)

    private def connection(c: ast.Connection, s: Scope, mode: Option[String]): Option[String] =
      s.federates.fold(Some(localConnection(c, s, mode)))(link(c, _))

    /** A connection between federates: `reactors.Federation.link`, with a `Codec` and
      * `@absent_after`.
      */
    private def link(
        c: ast.Connection,
        federates: Map[String, ast.Instantiation]
    ): Option[String] =
      c.serializer.map(_.stripPrefix("\"").stripSuffix("\"")).foreach { s =>
        if !Set("native", "custom")(s.toLowerCase) then
          err(
            s"serializer $s is not supported: a link uses the Codec in scope (\"native\")",
            c.pos
          )
      }
      val after = c.delay.map(expr(_, asTime = true))
      val absentAttr = c.attributes.find(_.name == "absent_after")
      def side(r: ast.VarRef, dir: String): Option[String] = r match
        case ast.VarRef(Some(f), port, false, None) => Some(s"${ident(f)}.$dir(_.${ident(port)})")
        case _                                      => None
      (c.left, c.right) match
        case (List(l), List(r)) if !c.iterated =>
          (side(l, "out"), side(r, "in")) match
            case (Some(a), Some(b)) if c.physical =>
              if absentAttr.isDefined then
                err(
                  "@absent_after has no effect on a physical link: the receiver does not wait for it",
                  c.pos
                )
              Some(s"reactors.Federation.linkPhysical($a, $b${after.fold("")(d => s", Some($d)")})")
            case (Some(a), Some(b)) =>
              Some(
                s"reactors.Federation.link($a, $b, ${after.fold("None")(d => s"Some($d)")}${absentAfter(c, r, federates)})"
              )
            case _ =>
              err("a link connects an output of one federate to an input of another", c.pos)
              None
        case _ =>
          err("multiports and banks are not supported between federates", c.pos)
          None

    /** The `absentAfter` argument of a link into `dst`. Upstream `FedASTUtils.findMaxSTAA`: the
      * `@absent_after` of the link if it is not zero; else, with decentralized coordination, the
      * largest STP/STAA value of the reactions that react to the port.
      */
    private def absentAfter(
        c: ast.Connection,
        dst: ast.VarRef,
        federates: Map[String, ast.Instantiation]
    ): String =
      val zero = (p: ast.AttrParam) =>
        p.value match
          case Some(ast.Time.Interval(0, _)) => true
          case Some(ast.Literal.Int(z))      => z == 0
          case _                             => false
      val explicit = c.attributes.find(_.name == "absent_after").filterNot(_.params.forall(zero))
      explicit match
        case Some(_) =>
          timeAttr(c.attributes, "absent_after", c.pos) match
            case None          => ""
            case Some(None)    => ", absentAfter = Duration.Forever"
            case Some(Some(d)) => s", absentAfter = $d"
        case None if coordinationCase == "Coordination.Decentralized" =>
          val stp = dst.container.flatMap(federates.get).fold(0L)(i => maxStp(i, dst.variable))
          if stp > 0 then s", absentAfter = Duration.nanos(${stp}L)" else ""
        case None => ""

    /** The largest STP/STAA value, in ns, of the reactions of instance `i` that trigger on or read
      * its input `port`, and of the reactions of the children that `port` feeds (one level, as
      * upstream). A parameter takes the instance's argument, else its default.
      */
    private def maxStp(i: ast.Instantiation, port: String): Long =
      def nanos(e: ast.Expr, i: ast.Instantiation, cls: ClassRef): Option[Long] = e match
        case ast.Expr.TimeExpr(ast.Time.Interval(v, u)) => reactors.Duration.units.get(u).map(_ * v)
        case ast.Expr.Lit(ast.Literal.Int(z)) if z == 0 => Some(0L)
        case ast.Expr.ParamRef(p)                       =>
          val arg = i.args.collectFirst { case ast.Assignment(`p`, ast.Initializer.Assign(a)) =>
            a
          }
          val dflt = allParams(cls.cls, cls.file).find(_.name == p).flatMap(_.init).collect {
            case ast.Initializer.Assign(a) => a
          }
          arg.orElse(dflt).flatMap {
            case ast.Expr.ParamRef(_) => None
            case a                    => nanos(a, i, cls)
          }
        case _ => None
      def members(cls: ClassRef): List[ast.Member] =
        val own = cls.cls.members ++ cls.cls.members.collect { case m: ast.Mode =>
          m.members
        }.flatten
        directBases(cls.cls, cls.file).flatMap(members) ++ own
      def stps(i: ast.Instantiation, p: String): List[Long] =
        classRef(i.reactorClass).toList.flatMap { cls =>
          val ref = ast.VarRef(None, p, false, None)()
          members(cls)
            .collect {
              case r: ast.Reaction
                  if r.triggers.contains(ast.Trigger.Ref(ref)) || r.sources.contains(ref) =>
                r.lateness
            }
            .flatMap {
              case Some(ast.Lateness.Stp(_, v, _)) => nanos(v, i, cls)
              case _                               => None
            }
        }
      val own = stps(i, port)
      val children = classRef(i.reactorClass).toList.flatMap { cls =>
        val insts = members(cls).collect { case c: ast.Instantiation => c.name -> c }.toMap
        members(cls)
          .collect {
            case c: ast.Connection
                if c.left.exists(l => l.container.isEmpty && l.variable == port) =>
              c.right.headOption
          }
          .flatten
          .flatMap(r => r.container.flatMap(insts.get).toList.flatMap(stps(_, r.variable)))
      }
      (own ++ children).foldLeft(0L)(math.max)

    private def localConnection(c: ast.Connection, s: Scope, mode: Option[String]): String =
      c.serializer.foreach(_ =>
        warn(reactors.Warning.SerializerIgnored, "serializers are ignored", c.pos)
      )
      val l = c.left.map(portRef(_, s))
      val r = c.right.map(portRef(_, s))
      val after = c.delay.map(expr(_, asTime = true))
      val delaySrc = c.delay.filterNot(literal).map(exprSource)
      // `@allow` of assembly kinds: the runtime's `allow` (generator kinds end here).
      val kinds = Allows.assemblyKinds(c)
      val base = (l, r) match
        case (List(a), List(b)) => s"($a ~> $b)"
        case _ => s"reactors.Connection.of(${l.mkString(", ")})(${r.mkString(", ")})"
      val mods = after.map(d => s".after($d)").toList ++
        Option.when(c.physical)(".asPhysical") ++
        Option.when(c.iterated)(".asBroadcast") ++
        Option.when(kinds.nonEmpty)(
          kinds.map(k => s"Warning.$k").mkString(".allowing(", ", ", ")")
        ) ++
        mode.map(m => s".within(${ident(m)})") ++
        delaySrc.map(src => s".withLfSource(\"delay\", ${lit(src)})")
      base + mods.mkString

    private def reaction(
        r: ast.Reaction,
        s: Scope,
        mode: Option[String],
        fields: List[(String, String)]
    ): Option[List[String]] =
      val tardy = r.lateness.flatMap {
        case ast.Lateness.Tardy(Some(code)) => Some(code)
        case ast.Lateness.Tardy(None)       =>
          warn(reactors.Warning.TardyWithoutBody, "a tardy clause without a body is ignored", r.pos)
          None
        // STP and STAA (upstream, for backward compatibility): the handler is the tardy handler;
        // the value is the `absentAfter` of links into the ports the reaction reads (`link`).
        case ast.Lateness.Stp(_, _, code) => Some(code)
      }
      val trig = r.triggers.map {
        case ast.Trigger.Startup  => "startup"
        case ast.Trigger.Shutdown => "shutdown"
        case ast.Trigger.Reset    => "reset"
        case ast.Trigger.Ref(ref) => portRef(ref, s)
      }
      val src = r.sources.map(portRef(_, s))
      val eff = r.effects.map {
        case ast.Effect.Ref(ref) if ref.container.isEmpty && s.modes(ref.variable) =>
          s"${ident(ref.variable)}.reset"
        case ast.Effect.Ref(ref)                                  => portRef(ref, s)
        case ast.Effect.Transition(ast.TransitionKind.Reset, m)   => s"${ident(m)}.reset"
        case ast.Effect.Transition(ast.TransitionKind.History, m) => s"${ident(m)}.history"
      }
      // The typed builder: triggers, sources and effects are the capture set of the body.
      val head = "reactors.Reaction[S]" :: (declared("on", trig) ++ declared("uses", src) ++
        declared("effects", eff) ++ r.name.map(n => s".named(${lit(n)})") ++
        mode.map(m => s".inMode(${ident(m)})")).map("  " + _)
      val dl = r.deadline.map(d => (expr(d.delay, asTime = true), d.code))
      val dlSrc = r.deadline
        .map(_.delay)
        .filterNot(literal)
        .map(e => s".withLfSource(\"deadline\", ${lit(exprSource(e))})")
        .toList ++ wcetSource(r).map(w => s".withLfSource(\"wcet\", ${lit(w)})")
      // `.m(raw) {` handler `}`, indented under the reaction.
      def withCode(m: String, raw: ast.Code, mutation: Boolean): List[String] =
        val b = codeBlock(raw, mutation)
        (s"  $m ${b.head}" :: b.tail.map("  " + _))
      r.code match
        case None if r.mutation =>
          err("a mutation needs a body", r.pos)
          None
        case None =>
          dl.flatMap(_._2).foreach(_ => err("deadline handler on a reaction without a body", r.pos))
          tardy.foreach(_ => err("tardy handler on a reaction without a body", r.pos))
          Some(
            head ++ dl.map((d, _) => s"  .deadlineHint($d)") ++ List("  .declared") ++
              dlSrc.map("  " + _)
          )
        case Some(code) =>
          val fp = footprint(code.raw, fields).map(f => s"  .state[$f]").toList
          val dlLines = dl match
            case None => Nil
            case Some((d, None)) if r.attributes.exists(_.name == SupervisionLf.deadlineFault) =>
              List(s"  .deadlineFault($d)")
            case Some((d, None))    => List(s"  .deadlineHint($d)")
            case Some((d, Some(h))) =>
              withCode(s".deadlineWithCode($d, ${lit(h.raw)})", h, mutation = false)
          val tardyLines = tardy.toList.flatMap { h =>
            withCode(s".tardyWithCode(${lit(h.raw)})", h, mutation = false)
          }
          val m = if r.mutation then "mutationWithCode" else "withCode"
          val main = withCode(s".$m(${lit(code.raw)})", code, r.mutation)
          val connects =
            if r.mutation then chained("connects", childPorts(code.raw, s)).map("  " + _) else Nil
          val deletes =
            if r.mutation then deletedChildren(code.raw, s).map(c => s"  .deletes($c)") else Nil
          Some(
            head ++ fp ++ dlLines ++ tardyLines ++ deletes ++ connects ++ main ++
              dlSrc.map("  " + _)
          )

    /** The single children `c` that a mutation body deletes (`Mutation.delete(c)`). */
    private def deletedChildren(code: String, s: Scope): List[String] =
      s.singles.keys.toList.sorted
        .filter { c =>
          (raw"\.\s*delete\s*\(\s*" + java.util.regex.Pattern.quote(c) + raw"\s*\)").r
            .findFirstIn(code)
            .isDefined
        }
        .map(ident)

    /** The ports `c.p` of single children that a mutation body names: it may connect and disconnect
      * them without declaring them (feature 012), so they join only its capture set.
      */
    private def childPorts(code: String, s: Scope): List[String] =
      s.singles.toList.sortBy(_._1).flatMap { (c, cls) =>
        classRef(cls).toList
          .flatMap(k => chain(k.cls, k.file))
          .flatMap(k => flatten(k.cls.members).map(_._2))
          .collect {
            case p: ast.Input  => p.name
            case p: ast.Output => p.name
          }
          .distinct
          .filter { p =>
            val q = java.util.regex.Pattern.quote
            (raw"(?<![A-Za-z0-9_$$.])" + q(c) + raw"\s*\.\s*" + q(p) + raw"(?![A-Za-z0-9_$$])").r
              .findFirstIn(code)
              .isDefined
          }
          .map(p => s"${ident(c)}.${ident(p)}")
      }

    /** The footprint of a reaction body (E4): the state fields that LF code `(s, v) => ...` reads
      * (`s.x`) and writes (`s.withX(...)`), as a type constructor over `reactors.Rec` for `.state`.
      * A body may also return `s` unchanged (`(s, effects)`). A syntactic over-approximation. None
      * (the footprint is all of `S`) when the head is not such a lambda, when the code uses `s`
      * otherwise (passes it on, names a member that is not a field), or when it uses no field.
      */
    private def footprint(code: String, fields: List[(String, String)]): Option[String] =
      val head = raw"^\s*\(\s*([A-Za-z_][A-Za-z0-9_]*)\s*,\s*[A-Za-z_][A-Za-z0-9_]*\s*\)\s*=>".r
      head.findPrefixMatchOf(code).map(m => m -> m.group(1).nn).filter(_._2 != "_").flatMap {
        (m, p) =>
          val rest = code.substring(m.end)
          // A use of `p` (not a member `x.p`, not an interpolator `p"..."`), with the member after it.
          val use = (raw"(?<![A-Za-z0-9_$$.])" + java.util.regex.Pattern.quote(p) +
            raw"""(?![A-Za-z0-9_$$"])(\s*\.\s*([A-Za-z_][A-Za-z0-9_]*))?""").r
          val reads = fields.map(_._1).toSet
          val writes = fields.map((f, _) => withName(f) -> f).toMap
          // `(s, ...)`: the unchanged state in a result, not the arguments of a call `f(s, ...)`.
          val opensTuple = raw"(^|[^A-Za-z0-9_$$\])\s]|\b(then|else|yield)|=>|\n)\s*\(\s*$$".r
          def unchanged(x: scala.util.matching.Regex.Match): Boolean =
            rest.substring(x.end).trim.startsWith(",") &&
              opensTuple.findFirstIn(rest.substring(0, x.start)).isDefined
          val uses =
            use.findAllMatchIn(rest).filterNot(x => (x.group(1) eq null) && unchanged(x)).toList
          val found = uses.map(x => Option(x.group(2))).map {
            case Some(n) if reads(n)           => Some(Left(n))
            case Some(n) if writes.contains(n) => Some(Right(writes(n)))
            case _                             => None
          }
          // `s.withX(..).withY(..)` writes `y` too: any `.withY(` in the body counts.
          val chained = writes.collect {
            case (w, f)
                if (raw"\.\s*" + java.util.regex.Pattern
                  .quote(w) + raw"\s*\(").r.findFirstIn(rest).isDefined =>
              f
          }.toSet
          Option
            .when(found.forall(_.isDefined)) {
              val rs = found.flatten.collect { case Left(n) => n }.toSet
              val ws = found.flatten.collect { case Right(n) => n }.toSet ++ chained
              (rs, ws)
            }
            .filter((rs, ws) => rs.nonEmpty || ws.nonEmpty)
            .map { (rs, ws) =>
              val parts = fields.flatMap { (f, t) =>
                Option.when(rs(f))(s"val ${ident(f)}: $t").toList ++
                  Option.when(ws(f))(s"def ${withName(f)}(v: $t): S")
              }
              parts.mkString("[S] =>> reactors.Rec { ", "; ", " }")
            }
      }

    private def actions(ms: List[ast.Member]): List[ast.Action] = ms.flatMap {
      case a: ast.Action => List(a)
      case m: ast.Mode   => actions(m.members)
      case _             => Nil
    }

    /** LF `@wcet(t)` or `@wcet(param)` on a reaction: its LF source. */
    private def wcetSource(r: ast.Reaction): Option[String] =
      r.attributes.find(_.name == Wcet).flatMap { a =>
        a.params match
          case List(ast.AttrParam(_, Some(ast.Time.Interval(v, u)))) => Some(s"$v $u")
          case List(ast.AttrParam(Some(n), None))                    => Some(n)
          case _                                                     =>
            err(s"@$Wcet needs one time or time parameter, e.g. @$Wcet(5 ms)", r.pos)
            None
      }

    /** Reactions of a class body, also in modes. */
    private def reactionsOf(c: ast.Reactor): List[ast.Reaction] = flatten(c.members).collect {
      case (_, x: ast.Reaction) => x
    }

    /** The cases of `wcet` in the main object: `(definition, @wcet source) => execution time`, for
      * the classes visible in this file. A parameter is read from the instance.
      */
    private def wcetCases: List[String] =
      prog
        .classesOf(file)
        .toList
        .sortBy(_._1)
        .flatMap { (local, c) =>
          val params = allParams(c.cls, c.file).map(p => p.name -> p).toMap
          reactionsOf(c.cls).flatMap(x => wcetSource(x).map(x -> _)).map { (x, w) =>
            x.attributes.find(_.name == Wcet).map(_.params) match
              case Some(List(ast.AttrParam(Some(n), None))) =>
                if !params.get(n).exists(p => isTime(p.tpe)) then
                  err(s"@$Wcet($n): $n is not a time parameter of $local", x.pos)
                s"case (x: ${ident(local)}.Body, ${lit(w)}) => x.${ident(n)}"
              case Some(List(ast.AttrParam(_, Some(t: ast.Time.Interval)))) =>
                s"case (_: ${ident(local)}.Body, ${lit(w)}) => ${time(t)}"
              case _ => s"case (_: ${ident(local)}.Body, ${lit(w)}) => Duration.Zero"
          }
        }
        .distinct

    private def mainObject(m: ast.Model, r: ast.Reactor): Unit =
      val name = className(r)
      val props = m.target.flatMap(_.config).map(_.pairs).getOrElse(Nil)
      val federated = r.kind == ast.ReactorKind.Federated
      val cfg = props.flatMap { kv =>
        (kv.key, kv.value) match
          // lfc FedGenerator: a federated program always runs with keepalive = true.
          case ("keepalive", _) if federated                  => None
          case ("timeout", ast.Element.TimeValue(t))          => Some(s"timeout = Some(${time(t)})")
          case ("fast", ast.Element.Lit(b: ast.Literal.Bool)) =>
            Some(s"fast = ${b.raw.toLowerCase}")
          case ("keepalive", ast.Element.Lit(b: ast.Literal.Bool)) =>
            Some(s"keepalive = ${b.raw.toLowerCase}")
          case ("workers", ast.Element.Lit(ast.Literal.Int(n)))           => Some(s"workers = $n")
          case ("coordination", _) if r.kind == ast.ReactorKind.Federated => None
          case (k, _)                                                     =>
            warn(
              reactors.Warning.TargetPropertyIgnored,
              s"target property $k is ignored",
              m.target.get.pos
            )
            None
      }
      // lfc (GeneratorUtils.accommodatePhysicalActionsIfPresent, C/Python/TS targets): a physical
      // action in the program and no `keepalive` property set keepalive, with a notice (info).
      val auto = Option
        .unless(federated || props.exists(_.key == "keepalive"))(
          (m +: prog.imported.values.toVector).iterator
            .flatMap(_.reactors)
            .flatMap(r => actions(r.members))
            .find(_.origin.contains(ast.ActionOrigin.Physical))
        )
        .flatten
      auto.foreach(a =>
        info(s"Setting keepalive to true because of the physical action ${a.name}.", a.pos)
      )
      val run = if federated then "runFederation" else "run"
      // Parameters that the command line can set: a type of LfOptions.ParamKind and a default.
      val cli = allParams(r, file).flatMap { p =>
        for
          t <- p.tpe.map(tpe(_, r.pos))
          k <- reactors.LfOptions.ParamKind.of(t)
          i <- p.init
        yield (p.name, t, k, init(i, isTime(p.tpe)))
      }
      val widths = widthParams(ClassRef(r, file), cli.map(_._1).toSet)
      val wcet = wcetCases
      // Its own file, outside safe mode: an entry point runs the program on a runtime.
      line(
        0,
        s"// Generated from ${java.nio.file.Path.of(file).getFileName} by reactors-lf. Do not edit."
      )
      line(0, s"package ${o.pkg}")
      line(0, "")
      line(0, "import reactors.*")
      // Imported classes that the `@wcet` cases name.
      val named =
        wcet.flatMap(c => word.findFirstIn(c.stripPrefix("case (x: ").stripPrefix("case (_: ")))
      m.imports
        .flatMap(_.reactors)
        .filter(ir => named.contains(ident(ir.alias.getOrElse(ir.name))))
        .flatMap(importLine)
        .foreach(line(0, _))
      // Classes of this file, imported by name: the wildcard `reactors.*` would hide them (for
      // example a class `Source`).
      val own = (name +: named.filter(n => m.reactors.exists(c => className(c) == n))).distinct
      line(
        0,
        if own.sizeIs == 1 then s"import ${o.pkg}.${ident(own.head)}"
        else own.map(ident).mkString(s"import ${o.pkg}.{", ", ", "}")
      )
      line(0, "")
      line(0, s"object ${name}Main:")
      auto.foreach(a =>
        line(1, s"// keepalive = true because of the physical action ${a.name} (as lfc)")
      )
      if federated then line(1, "// keepalive = true for a federated program (as lfc)")
      val keep = Option.when(federated || auto.isDefined)("keepalive = true")
      line(1, s"val config: RunConfig = RunConfig(${(cfg ++ keep).mkString(", ")})")
      if wcet.nonEmpty then
        line(1, "/** LF `@wcet`: the execution time of reaction bodies, a cost of the platform")
        line(1, "  * (`BodyTime.Virtual`), not code in the bodies.")
        line(1, "  */")
        line(1, "def cost(main: Reactor): (String, Tag) => Duration =")
        line(2, "val asm = Assembly.of(main)")
        line(2, "val byFqn = asm.reactions.flatMap { ri =>")
        line(3, "val d = asm.instances(ri.owner).definition")
        line(3, "ri.reaction.lfSources.get(\"wcet\").map(w => ri.fqn -> wcet(d, w))")
        line(2, "}.toMap")
        line(2, "(fqn, _) => byFqn.getOrElse(fqn, Duration.Zero)")
        line(1, "private def wcet(r: Reactor, w: String): Duration = (r, w) match")
        wcet.foreach(c => line(2, c))
        line(2, "case _ => Duration.Zero")
      val timed = Option.when(wcet.nonEmpty)("p => BodyTime.Virtual(cost(p))")
      if cli.isEmpty then
        line(1, s"def program(): ${ident(name)} = ${ident(name)}()")
        timed match
          case None =>
            line(
              1,
              s"def main(args: Array[String]): Unit = ${o.runtime}.LfMain.$run(program(), config, args)"
            )
          case Some(_) =>
            line(1, "def main(args: Array[String]): Unit =")
            line(2, "val p = program()")
            line(2, s"${o.runtime}.LfMain.$run(p, config, args, BodyTime.Virtual(cost(p)))")
      else
        line(1, "val params: Vector[LfOptions.Param] = Vector(")
        cli.zipWithIndex.foreach { case ((n, _, k, _), j) =>
          val w = if widths(n) then ", width = true" else ""
          val sep = if j < cli.size - 1 then "," else ""
          line(2, s"LfOptions.Param(${lit(n)}, LfOptions.ParamKind.$k$w)$sep")
        }
        line(1, ")")
        line(1, s"def program(): ${ident(name)} = program(LfOptions.Overrides.none)")
        line(1, s"def program(o: LfOptions.Overrides): ${ident(name)} =")
        val args = cli.map((n, t, _, d) => s"${ident(n)} = o.get[$t](${lit(n)}, $d)")
        line(2, s"${ident(name)}(${args.mkString(", ")})")
        val extra = timed.fold("")(t => s", $t")
        line(
          1,
          s"def main(args: Array[String]): Unit =\n    ${o.runtime}.LfMain.$run(params, o => program(o), config, args$extra)"
        )

    /** Main parameters that set a port or bank width, also through parameters passed down unchanged
      * (upstream CMainFunctionGenerator.findWidthParams).
      */
    private def widthParams(main: ClassRef, names: Set[String]): Set[String] =
      // Local accumulator of the walk below (a tool, not the model); only an immutable set leaves.
      val result = scala.collection.mutable.Set.empty[String]
      def terms(w: Option[ast.WidthSpec]): List[ast.WidthTerm] = w match
        case Some(ast.WidthSpec.Terms(ts)) => ts
        case _                             => Nil
      def chain(c: ClassRef, seen: Set[String]): List[ClassRef] =
        if seen(c.name) then Nil
        else
          c.cls.superClasses
            .flatMap(b => prog.classesOf(c.file).get(b))
            .flatMap(chain(_, seen + c.name))
            .distinctBy(k => (k.file, k.name)) :+ c
      def go(c: ClassRef, toMain: Map[String, String], stack: Set[(String, String)]): Unit =
        val key = (c.file, c.name)
        if !stack(key) then
          def mark(ts: List[ast.WidthTerm]): Unit = ts.foreach {
            case ast.WidthTerm.Param(n) => toMain.get(n).foreach(result += _)
            case _                      => ()
          }
          chain(c, Set.empty).distinctBy(k => (k.file, k.name)).foreach { k =>
            val ms = k.cls.members.flatMap {
              case m: ast.Mode => m.members
              case x           => List(x)
            }
            ms.foreach {
              case p: ast.Input         => mark(terms(p.width))
              case p: ast.Output        => mark(terms(p.width))
              case i: ast.Instantiation =>
                mark(terms(i.width))
                prog.classesOf(k.file).get(i.reactorClass).foreach { child =>
                  val down = i.args.collect {
                    case ast.Assignment(lhs, ast.Initializer.Assign(ast.Expr.ParamRef(src)))
                        if toMain.contains(src) =>
                      lhs -> toMain(src)
                  }.toMap
                  if down.nonEmpty then go(child, down, stack + key)
                }
              case _ => ()
            }
          }
      go(main, names.map(n => n -> n).toMap, Set.empty)
      result.toSet
