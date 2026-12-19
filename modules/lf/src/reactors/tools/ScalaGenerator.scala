package reactors.tools

import reactors.lf as ast

/** LF (`target Scala`) to Scala source, on top of the capability DSL (`reactors.cap`).
  *
  * Conventions for target code: bodies are Scala; ports, actions, timers and state variables are in
  * scope by their LF names; use `x.get`, `x.isPresent`, `y.set(v)`, `a.schedule(v, d)`,
  * `s.get`/`s.set(v)`, `setMode(M)`, `requestStop()`; multiports and the ports of a bank `b.p` by
  * channel: `m.get(i)`, `m.isPresent(i)`, `m.set(i, v)`. A reaction with `@pure` has a pure body:
  * it returns the effects (`out := v`).
  *
  * The generator declares what LF leaves implicit: the state a reaction reads or writes (from the
  * names its code uses), `uses[Io]`/`uses[Rng]`, and one view per bank port (`` `b.p` ``).
  * Preambles and methods of a reactor go to its companion object: a body cannot call a method of
  * its own reactor.
  */
object ScalaGenerator:

  private val word = raw"[A-Za-z_][A-Za-z0-9_]*".r

  /** Effect capabilities (feature 034) that a reaction body names, as `Io.println(...)` or
    * `Rng.nextInt(...)`: the generator declares them with `uses[C]`. A body that reaches them only
    * through a helper does not compile (the error asks for `uses[C]`).
    */
  def capabilitiesOf(code: String): List[String] =
    List("Io", "Rng").filter(k => raw"(?<![\w.$$])$k\s*\.".r.findFirstIn(code).isDefined)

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
            .filter(mm => d == 0 && mm.group(1).length == base)
            .map(_.group(2))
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

  /** Names of `Reactor` members that a declaration must not shadow. */
  val reservedNames: Set[String] = Set(
    "startup",
    "shutdown",
    "reset",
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

  /** Generates one Scala file for one LF file. A warning (of the generator or of the validator)
    * that no `@allow` allows fails it.
    */
  def generate(prog: LfProgram, o: Options): Either[Vector[Diagnostic], String] =
    generateWithWarnings(prog, o).flatMap((src, ds) =>
      if ds.exists(_.isWarning) then Left(ds) else Right(src)
    )

  /** As [[generate]], with the infos and the warnings (that no `@allow` allows) of a successful
    * generation.
    */
  def generateWithWarnings(
      prog: LfProgram,
      o: Options
  ): Either[Vector[Diagnostic], (String, Vector[Diagnostic])] =
    Gen(prog, o).run()

  private final class Gen(prog: LfProgram, o: Options):
    private val file = prog.file
    private val diags = Vector.newBuilder[Diagnostic]
    private val out = StringBuilder()
    private def err(m: String, p: ast.Pos) = diags += Diagnostic(Severity.Error, m, file, p)
    private def warn(k: reactors.Warning, m: String, p: ast.Pos) =
      diags += Diagnostic.warning(k, m, file, p)
    private def info(m: String, p: ast.Pos) = diags += Diagnostic(Severity.Info, m, file, p)
    private def line(indent: Int, s: String): Unit =
      if s.isEmpty then out ++= "\n" else out ++= ("  " * indent) + s + "\n"
    private def block(indent: Int, code: String): Unit =
      reactors.Code.dedent(code).split("\n", -1).foreach(l => line(indent, l))

    def run(): Either[Vector[Diagnostic], (String, Vector[Diagnostic])] =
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
        m.reactors.find(_.kind != ast.ReactorKind.Plain).foreach(mainObject(m, _))
        // The validator's warnings fail generation too (as lfc validates before it generates).
        // Its errors do not (generation never depended on them); with them, the validator may
        // have skipped the checks that use an allow, so only the generator's kinds are checked.
        val v = Validator.all(prog)
        val checked = if v.exists(_.isError) then kinds else kinds ++ Validator.kinds
        val all =
          Allows(prog, (diags.result() ++ v.filter(_.isWarning)).distinct, checked, Set(file))
        if all.exists(_.isError) then Left(all) else Right(out.result() -> all)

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
      // Safe mode (implies capture checking): no casts, no I/O, no hidden mutable state, and a body
      // that keeps its context does not compile.
      line(0, "import language.experimental.safe")
      // Separation checking: a received message is read-only; `take` copies, `give` consumes.
      line(0, "import language.experimental.separationChecking")
      // Checked exceptions: a body may throw one only with `CanThrow` (not from LF: no `throws`).
      line(0, "import language.experimental.saferExceptions")
      line(0, "import reactors.cap.*")
      m.imports.foreach { imp =>
        imp.reactors.foreach { ir =>
          val local = ir.alias.getOrElse(ir.name)
          val pkg = (o.packageOf, prog.classes.get(local)) match
            case (Some(f), Some(c)) => f(c.file)
            case _                  => o.pkg
          (pkg == o.pkg, ir.alias) match
            case (true, None)     => ()
            case (true, Some(a))  => line(0, s"import $pkg.{${ir.name} as $a}")
            case (false, None)    => line(0, s"import $pkg.${ir.name}")
            case (false, Some(a)) => line(0, s"import $pkg.{${ir.name} as $a}")
        }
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

    /** `lfSource(...)` lines for non-literal expressions, so LF export keeps them. */
    private def sources(ind: Int, target: String, fields: (String, Option[ast.Expr])*): Unit =
      fields.foreach {
        case (f, Some(e)) if !literal(e) =>
          line(ind, s"lfSource($target, ${lit(f)}, ${lit(exprSource(e))})")
        case _ => ()
      }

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

    /** Names visible in one reactor body: which instances are banks, which names are modes. */
    private final case class Scope(
        banks: Set[String],
        modes: Set[String],
        timersActions: Set[String],
        bankInsts: Map[String, ast.Instantiation] = Map.empty
    )

    /** State variables of the reactor being generated (with inherited ones). */
    private var stateNames = Set.empty[String]

    /** Bank port views declared so far in the reactor being generated, and those to declare before
      * the next statement.
      */
    private val views = scala.collection.mutable.Set.empty[String]
    private val pendingViews = scala.collection.mutable.ArrayBuffer.empty[String]
    private def flushViews(ind: Int): Unit =
      pendingViews.foreach(line(ind, _))
      pendingViews.clear()

    /** The view of port `port` of bank `b`: `` `b.port` ``, declared once before its first use. */
    private def bankView(b: String, port: String, s: Scope): String =
      val v = s"`$b.$port`"
      if views.add(v) then
        s.bankInsts.get(b).flatMap(i => memberPort(i, port)) match
          case Some((cls, input, t, _)) =>
            val (ty, m) =
              if input then ("MultiInput", "inputsNamed") else ("MultiOutput", "outputsNamed")
            pendingViews += s"val $v: $ty[$t]^ = ${ident(b)}.$m[$t](${lit(cls)}, ${lit(port)})"
          case None =>
            err(s"bank $b has no port $port", ast.Pos.none)
      v

    /** The class, direction, Scala value type and multiport-ness of port `port` of instance `i`'s
      * class.
      */
    private def memberPort(
        i: ast.Instantiation,
        port: String
    ): Option[(String, Boolean, String, Boolean)] =
      classRef(i.reactorClass).flatMap { c =>
        def find(k: ClassRef, seen: Set[String]): Option[(Boolean, Option[ast.Type], Boolean)] =
          if seen(k.name) then None
          else
            val ms = k.cls.members ++ k.cls.members.collect { case m: ast.Mode =>
              m.members
            }.flatten
            ms.collectFirst {
              case p: ast.Input if p.name == port  => (true, p.tpe, p.width.isDefined)
              case p: ast.Output if p.name == port => (false, p.tpe, p.width.isDefined)
            }.orElse(
              directBases(k.cls, k.file).iterator.flatMap(b => find(b, seen + k.name)).nextOption()
            )
        find(c, Set.empty).map { (input, t, multi) =>
          val raw = t.fold("Unit")(tpe(_, i.pos))
          val names = c.cls.typeParams.map(typeParamName)
          val args = i.typeArgs.map(tpe(_, i.pos))
          val sub = names.zip(args).foldLeft(raw) { case (acc, (n, a)) =>
            acc.replaceAll(
              raw"\b" + java.util.regex.Pattern.quote(n) + raw"\b",
              java.util.regex.Matcher.quoteReplacement(a)
            )
          }
          (className(c.cls), input, sub, multi)
        }
      }

    /** LF channel access in target code, in the capability DSL. A channel view (`x(i)`) is
      * read-only, so writes go through the multiport: `x(i).set(v)` to `x.set(i, v)`. Bank members:
      * `b(i).p.set(v)` to `` `b.p`.set(i, v) ``, `b(i).p(j).set(v)` to `` `b.p`.set(i, j, v) ``,
      * and reads `b(i).p` to `` `b.p`(i) `` (or `` `b.p`.member(i) `` for a multiport `p`).
      */
    private def channels(code: String, s: Scope): String =
      def multi(b: String, p: String): Option[Boolean] =
        s.bankInsts.get(b).flatMap(memberPort(_, p)).map(_._4)
      val out = StringBuilder()
      val n = code.length
      def isId(c: Char) = c.isLetterOrDigit || c == '_'
      def idEnd(at: Int): Int =
        var j = at
        while j < n && isId(code(j)) do j += 1
        j
      // The end (exclusive) of the balanced parentheses that open at `at`, or -1.
      def close(at: Int): Int =
        var depth = 0
        var j = at
        while j < n do
          code(j) match
            case '(' => depth += 1
            case ')' =>
              depth -= 1
              if depth == 0 then return j + 1
            case _ => ()
          j += 1
        -1
      def setAt(at: Int): Option[(Int, Boolean)] =
        if code.startsWith(".set(", at) then
          val e = close(at + 4)
          if e < 0 then None else Some((at + 5, code.substring(at + 5, e - 1).trim.isEmpty))
        else None
      def args(from: Int, to: Int): String = channels(code.substring(from + 1, to - 1), s)
      def value(empty: Boolean): String = if empty then "()" else ""
      var i = 0
      while i < n do
        val c = code(i)
        val starts =
          (c.isLetter || c == '_') && (i == 0 || !(isId(code(i - 1)) || code(i - 1) == '.' ||
            code(i - 1) == '`'))
        if !starts then
          out += c
          i += 1
        else
          // A path `a.b.c`, then `(args)`.
          var e = idEnd(i)
          while e + 1 < n && code(e) == '.' && (code(e + 1).isLetter || code(e + 1) == '_') do
            e = idEnd(e + 1)
          val path0 = code.substring(i, e)
          // `b.width` of a bank: a plain Int val, so the body need not capture the bank.
          val path = path0.split('.').toList match
            case b :: "width" :: rest if s.banks(b) =>
              val v = s"`$b#width`"
              if views.add(v) then pendingViews += s"val $v: Int = ${ident(b)}.width"
              (v :: rest).mkString(".")
            case _ => path0
          val a = if e < n && code(e) == '(' then close(e) else -1
          if a < 0 then
            out ++= path
            i = e
          else if s.banks(path) && a + 1 < n && code(a) == '.' && (code(a + 1).isLetter || code(
              a + 1
            ) == '_')
          then
            val pe = idEnd(a + 1)
            val p = code.substring(a + 1, pe)
            val v = s"`$path.$p`"
            val ai = args(e, a)
            if multi(path, p).contains(true) && pe < n && code(pe) == '(' && close(pe) > 0 then
              val b = close(pe)
              val bi = args(pe, b)
              setAt(b) match
                case Some((k, empty)) =>
                  out ++= s"$v.set($ai, $bi, ${value(empty)}"
                  i = k
                case None =>
                  out ++= s"$v.member($ai)($bi)"
                  i = b
            else
              setAt(pe) match
                case Some((k, empty)) if !multi(path, p).contains(true) =>
                  out ++= s"$v.set($ai, ${value(empty)}"
                  i = k
                case _ =>
                  out ++= (if multi(path, p).contains(true) then s"$v.member($ai)" else s"$v($ai)")
                  i = pe
          else
            setAt(a) match
              case Some((k, empty)) =>
                out ++= s"$path.set(${args(e, a)}, ${value(empty)}"
                i = k
              case None =>
                out ++= path + "(" + args(e, a) + ")"
                i = a
      out.toString

    /** True while generating the body of a `federated reactor`. */
    private var inFederation = false

    /** Type parameters of the reactor being generated: they may shadow a DSL type (`In`). */
    private var typeNames = Set.empty[String]

    /** The DSL type `name[t]^` (`Input`, `LogicalAction`, ...) of a field, qualified if a type
      * parameter shadows `name`.
      */
    private def dsl(name: String, t: String): String = s"${q(name)}[$t]^"

    /** A DSL name, qualified when a type parameter or a reactor class of the file shadows it. */
    private def q(name: String): String =
      if typeNames(name) || prog.classesOf(file).contains(name) then s"reactors.cap.$name" else name

    /** The type of a state field of the trait `Body`. */
    private def stateType(t: String): String =
      s"${q("State")}.Of[$t, this.type]^"

    /** The federates of the `federated reactor` being generated, by name. */
    private var federates = Map.empty[String, ast.Instantiation]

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
        case Some(c) if s.banks(c) => bankView(c, ref.variable, s)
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
        val merged = scala.collection.mutable.LinkedHashMap.empty[String, ast.Parameter]
        (inherited ++ r.params).foreach(p => merged(p.name) = p)
        merged.values.toList

    /** The base classes of `r`, transitively, each once, farthest first. */
    private def ancestors(
        r: ast.Reactor,
        f: String,
        seen: Set[String] = Set.empty
    ): List[ClassRef] =
      val n = r.name.getOrElse("")
      if seen(n) then Nil
      else
        directBases(r, f)
          .flatMap(b => ancestors(b.cls, b.file, seen + n) :+ b)
          .distinctBy(k => (k.file, k.name))

    private def membersOf(r: ast.Reactor): List[ast.Member] =
      r.members ++ r.members.collect { case m: ast.Mode => m.members }.flatten

    private def statesOf(r: ast.Reactor): List[String] =
      membersOf(r).collect { case st: ast.StateVar => st.name }

    /** Names that the preambles and methods of `r` define (for a subclass's import). */
    private def helperNames(r: ast.Reactor): Vector[String] =
      val pre = membersOf(r).collect { case p: ast.Preamble => p }
      val fromPre = preambleNames(ast.Model(None, Nil, pre, Nil))
      (fromPre ++ membersOf(r).collect { case m: ast.Method => m.name }).distinct.sorted

    private def reactor(r: ast.Reactor): Unit =
      val name = className(r)
      val all = r.members
      val modes = all.collect { case m: ast.Mode => m }
      val memberAll = all ++ modes.flatMap(_.members)
      val bankInsts = memberAll.collect {
        case i: ast.Instantiation if i.width.isDefined => i.name -> i
      }.toMap
      val scope = Scope(
        bankInsts.keySet,
        modes.flatMap(_.name).toSet,
        memberAll.collect {
          case t: ast.Timer  => t.name
          case a: ast.Action => a.name
        }.toSet,
        bankInsts
      )
      views.clear()
      pendingViews.clear()
      stateNames = ancestors(r, file).flatMap(k => statesOf(k.cls)).toSet ++ statesOf(r)
      val federated = r.kind == ast.ReactorKind.Federated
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
      typeNames = tnames.toSet
      val baseRefs = directBases(r, file)
      val inherited = baseRefs.flatMap(b => allParams(b.cls, b.file)).map(_.name).toSet
      val params = allParams(r, file).map { p =>
        val t = p.tpe.map(tpe(_, r.pos))
        val d = p.init.map(i => " = " + init(i, isTime(p.tpe)))
        if t.isEmpty then err(s"parameter ${p.name} needs a type in Scala", r.pos)
        s"val ${ident(p.name)}: ${t.getOrElse("Any")}${d.getOrElse("")}"
      }
      val mixins = baseRefs.map { b =>
        val names = b.cls.typeParams.map(typeParamName)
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
      // Preambles and methods of the reactor: a body cannot call a method of its reactor, so they
      // live here (in scope in `Body`); a subclass imports the names it uses.
      val used = word
        .findAllIn(
          ast.Formatter.format(prog.model.copy(reactors = List(r), imports = Nil, preambles = Nil))
        )
        .toSet
      ancestors(r, file).foreach { k =>
        val ns = helperNames(k.cls).filter(used)
        if ns.nonEmpty then
          line(
            1,
            if ns.sizeIs == 1 then s"import ${ident(k.name)}.${ns.head}"
            else ns.mkString(s"import ${ident(k.name)}.{", ", ", "}")
          )
      }
      memberAll.foreach {
        case p: ast.Preamble => block(1, p.code.raw)
        case m: ast.Method   =>
          val args = m.args.map(a => s"${ident(a.name)}: ${a.tpe.fold("Any")(tpe(_, m.pos))}")
          val ret = m.returnType.fold("")(t => s": ${tpe(t, m.pos)}")
          line(1, s"def ${ident(m.name)}(${args.mkString(", ")})$ret =")
          block(2, m.code.raw)
        case _ => ()
      }
      val bodyBase = if federated then "Federation" else "Reactor"
      line(1, s"trait Body$tp extends ${(bodyBase +: mixins).mkString(", ")}:")
      val header = out.length
      r.params.foreach(p => checkName(p.name, r.pos))
      val own = r.params.filterNot(p => inherited(p.name))
      own.foreach { p =>
        line(2, s"val ${ident(p.name)}: ${p.tpe.fold("Any")(tpe(_, r.pos))}")
      }
      own.foreach { p =>
        val src = p.init.fold("")(initSource)
        val lfType = p.tpe.fold("")(TypeText.of)
        line(2, s"paramNamed(${lit(p.name)}, ${lit(lfType)}, ${ident(p.name)}, ${lit(src)})")
      }
      inFederation = federated
      federates =
        if federated then all.collect { case i: ast.Instantiation => i.name -> i }.toMap
        else Map.empty
      body(2, all, scope, inMode = false)
      inFederation = false
      federates = Map.empty
      if out.length == header then // empty body: drop the ":"
        out.setLength(header - 2)
        out ++= "\n"

    /** Members of a reactor or mode body. Declarations first, then statements in order. */
    private def body(ind: Int, ms: List[ast.Member], s: Scope, inMode: Boolean): Unit =
      ms.foreach {
        case p: ast.Preamble =>
          line(ind, s"preamble(${lit(p.code.raw)})")
        case m: ast.Method =>
          val meta = m.args.map(a => s"${lit(a.name)} -> ${lit(a.tpe.fold("")(TypeText.of))}")
          line(
            ind,
            s"method(${lit(m.name)}, Vector(${meta.mkString(", ")}), ${m.returnType
                .fold("None")(t => s"Some(${lit(TypeText.of(t))})")}, ${lit(m.code.raw)}, ${m.const})"
          )
        case _ => ()
      }
      ms.foreach {
        case m: ast.Mode =>
          val n = m.name.getOrElse("")
          if reservedNames(n) then err(s"mode name $n clashes with a Reactor member", m.pos)
          line(ind, s"val ${ident(n)}: Mode^ = modeNamed(${lit(n)}, initial = ${m.initial})")
        case _ => ()
      }
      ms.foreach {
        case p: ast.Input  => port(ind, p.name, p.tpe, p.width, isInput = true, p.pos, s)
        case p: ast.Output => port(ind, p.name, p.tpe, p.width, isInput = false, p.pos, s)
        case t: ast.Timer  =>
          checkName(t.name, t.pos)
          val off = t.offset.fold("Duration.Zero")(expr(_, asTime = true))
          val per = t.period.fold("None")(e => s"Some(${expr(e, asTime = true)})")
          line(
            ind,
            s"val ${ident(t.name)}: ${q("Timer")}^ = timerNamed(${lit(t.name)}, $off, $per)"
          )
          sources(ind, ident(t.name), "offset" -> t.offset, "period" -> t.period)
        case a: ast.Action if !a.attributes.exists(_.name == SupervisionLf.name) =>
          checkName(a.name, a.pos)
          val t = a.tpe.fold("Unit")(tpe(_, a.pos))
          val physical = a.origin.contains(ast.ActionOrigin.Physical)
          val md = a.minDelay.fold("Duration.Zero")(expr(_, asTime = true))
          val msp = a.minSpacing.fold("None")(e => s"Some(${expr(e, asTime = true)})")
          val pol =
            a.policy.map(_.stripPrefix("\"").stripSuffix("\"")).getOrElse("defer").capitalize
          val kind = if physical then "PhysicalAction" else "LogicalAction"
          val mk = if physical then "physicalActionNamed" else "logicalActionNamed"
          line(
            ind,
            s"val ${ident(a.name)}: ${dsl(kind, t)} = $mk[$t](${lit(a.name)}, $md, $msp, Policy.$pol, ${lit(a.tpe.fold("")(TypeText.of))})"
          )
          sources(ind, ident(a.name), "minDelay" -> a.minDelay, "minSpacing" -> a.minSpacing)
        case st: ast.StateVar =>
          checkName(st.name, st.pos)
          val t = st.tpe.map(tpe(_, st.pos))
          val i = st.init match
            case Some(x) => init(x, isTime(st.tpe))
            case None    =>
              err(s"state ${st.name} needs an initial value in Scala", st.pos)
              "???"
          val targ = t.fold("")(x => s"[$x]")
          // Explicit field types: safe mode cannot infer some (for example with `Vector`).
          val ann = t.fold("")(x => s": ${stateType(x)}")
          val src = st.init.fold("")(initSource)
          line(
            ind,
            s"val ${ident(st.name)}$ann = stateNamed$targ(${lit(st.name)}, () => $i, ${st.reset}, ${lit(st.tpe.fold("")(TypeText.of))}, ${lit(src)})"
          )
        case _ => ()
      }
      // Watchdogs after actions: a handler may schedule them.
      ms.foreach {
        case w: ast.Watchdog =>
          checkName(w.name, w.pos)
          val effs = w.effects.map {
            case ast.Effect.Ref(ref) if ref.container.isEmpty => ident(ref.variable)
            case e                                            =>
              err(s"watchdog ${w.name}: effect $e must be an action", w.pos)
              "???"
          }
          val (rd, wr) = stateUse(List(w.code.raw))
          val head = s"watchdogNamed(${lit(w.name)}, ${expr(w.timeout, asTime = true)})" +
            chunks("effects", effs) + chunks("reads", rd) + chunks("writes", wr)
          line(ind, s"val ${ident(w.name)}: ${q("Watchdog")}^ = $head {")
          block(ind + 1, w.code.raw)
          line(ind, "}")
          sources(ind, ident(w.name), "timeout" -> Some(w.timeout))
        case _ => ()
      }
      ms.foreach {
        case i: ast.Instantiation => instance(ind, i)
        case _                    => ()
      }
      // Supervisors after their children.
      ms.foreach {
        case a: ast.Action =>
          a.attributes.find(_.name == SupervisionLf.name).foreach(supervisor(ind, a, _, s))
        case _ => ()
      }
      ms.foreach {
        case c: ast.Connection => connection(ind, c, s)
        case r: ast.Reaction   => reaction(ind, r, s)
        case m: ast.Mode       =>
          if inMode then err("modes cannot nest", m.pos)
          val inner = m.members
          val s2 = s.copy(
            banks =
              s.banks ++ inner.collect { case i: ast.Instantiation if i.width.isDefined => i.name },
            bankInsts = s.bankInsts ++ inner.collect {
              case i: ast.Instantiation if i.width.isDefined => i.name -> i
            },
            timersActions = s.timersActions ++ inner.collect {
              case t: ast.Timer  => t.name
              case a: ast.Action => a.name
            }
          )
          line(ind, s"inMode(${ident(m.name.getOrElse(""))})")
          body(ind, inner, s2, inMode = true)
          line(ind, "noMode()")
        case _ => ()
      }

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
          val f = if isInput then "inputNamed" else "outputNamed"
          val ft = dsl(if isInput then "Input" else "Output", st)
          line(ind, s"val ${ident(n)}: $ft = $f[$st](${lit(n)}, $lfT)")
        case Some(ws) =>
          val (e, src) = widthExpr(ws, pos, s)
          val (ft, f) =
            if isInput then ("MultiInput", "multiInputNamed")
            else ("MultiOutput", "multiOutputNamed")
          line(
            ind,
            s"val ${ident(n)}: ${dsl(ft, st)} = $f[$st](${lit(n)}, $lfT, $e, ${lit(src)})"
          )

    private def instance(ind: Int, i: ast.Instantiation): Unit =
      checkName(i.name, i.pos)
      if !inFederation then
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
      val argSources = i.args.collect { case ast.Assignment(p, ast.Initializer.Assign(e)) =>
        s"arg:$p" -> Some(e)
      }
      val enclave = i.attributes.exists(_.name == "enclave")
      def maxwait = Elaborator.maxwaitOf(i) match
        case Some(Right(d)) => s", Some(Duration.nanos(${d.toNanos}L))"
        case Some(Left(e))  =>
          err(e, i.pos)
          ""
        case None => ""
      if !inFederation then
        Elaborator.onUnhandledFaultOf(i, federate = false).foreach(_.left.foreach(err(_, i.pos)))
      i.width match
        case None if inFederation =>
          if enclave then
            warn(
              reactors.Warning.EnclaveOnFederate,
              "@enclave on a federate is ignored: a federate is one",
              i.pos
            )
          val at = i.host.fold("Host.local")(hostExpr(_, i.pos))
          val maxwait =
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
            s"val ${ident(i.name)}: ${q("Federate")}[${ident(i.reactorClass)}$targs] = federateNamed[${ident(i.reactorClass)}$targs](${lit(i.name)}, ${ident(i.reactorClass)}$targs(${args.mkString(", ")}), $at, $maxwait$policy)"
          )
          sources(ind, ident(i.name), argSources*)
        case Some(_) if inFederation => err("a bank of federates is not supported", i.pos)
        case None                    =>
          val make = if enclave then "enclaveNamed" else "childNamed"
          line(
            ind,
            s"val ${ident(i.name)}: ${ident(i.reactorClass)}$targs^ = $make(${lit(i.name)}, ${ident(i.reactorClass)}$targs(${args.mkString(", ")})$maxwait)"
          )
          sources(ind, ident(i.name), argSources*)
        case Some(w) =>
          val (e, _) = widthExpr(w, i.pos, Scope(Set.empty, Set.empty, Set.empty))
          val hasIndex = clsParams.exists(_.name == "bank_index")
          val all = (if hasIndex then List("bank_index = bank_index") else Nil) ++ args
          // In target code, `bank_index` is the member's index (as in C).
          val usesIndex = hasIndex || args.exists(a =>
            "\\bbank_index\\b".r.findFirstIn(a.replace("this.bank_index", "")).isDefined
          )
          val param = if usesIndex then "bank_index" else "_"
          val make = if enclave then "enclaveBankNamed" else "bankNamed"
          line(
            ind,
            s"val ${ident(i.name)}: ${q("Bank")}^ = $make(${lit(i.name)}, $e$maxwait)($param => ${ident(i.reactorClass)}$targs(${all.mkString(", ")}))"
          )
          val widthSrc = w match
            case ast.WidthSpec.Terms(List(ast.WidthTerm.Width(_))) => None
            case _ => Some(widthExpr(w, i.pos, Scope(Set.empty, Set.empty, Set.empty))._2)
          widthSrc.foreach(src => line(ind, s"lfSource(${ident(i.name)}, \"width\", ${lit(src)})"))
          sources(ind, ident(i.name), argSources*)

    /** `val sup = superviseNamed(...).faults`: in LF the action is the supervisor's faults. */
    private def supervisor(ind: Int, a: ast.Action, at: ast.Attribute, s: Scope): Unit =
      checkName(a.name, a.pos)
      if a.origin.contains(ast.ActionOrigin.Physical) then
        err(s"supervisor ${a.name} must be a logical action", a.pos)
      SupervisionLf.parse(at) match
        case Left(es)    => es.foreach(err(_, a.pos))
        case Right(spec) =>
          def members(n: String) =
            if s.banks(n) then s"${ident(n)}.members" else s"Vector(${ident(n)})"
          def dir(d: SupervisionLf.Dir): String = d match
            case SupervisionLf.Dir.Switch(m, h) =>
              s"Directive.Switch(${ident(m)}.${if h then "history" else "reset"})"
            case other => s"Directive.$other"
          val children = spec.children.map(members).mkString(" ++ ")
          val watched = spec.watch.map { (c, w) =>
            if s.banks(c) then s"${ident(c)}.watchdogsNamed(${lit(w)})"
            else s"Vector(${ident(c)}.${ident(w)})"
          }
          val rules = spec.rules.map((k, d) => s"FaultKind.$k -> ${dir(d)}")
          val base = reactors.Strategy()
          val args = Vector(
            s"RestartScope.${spec.scope}",
            dir(spec.default),
            s"Vector(${rules.mkString(", ")})",
            spec.restartAfter.fold(s"Duration.nanos(${base.restartDelay.toNanos}L)")(time),
            spec.maxRestarts.getOrElse(base.maxRestarts).toString,
            spec.within.fold(s"Duration.nanos(${base.within.toNanos}L)")(time),
            if watched.isEmpty then "Vector()" else watched.mkString(" ++ ")
          )
          line(
            ind,
            s"val ${ident(a.name)}: ${dsl("LogicalAction", "Vector[Fault]")} = superviseNamed(${lit(a.name)}, $children, Strategy(${args.mkString(", ")})).faults"
          )

    private def connection(ind: Int, c: ast.Connection, s: Scope): Unit =
      if inFederation then link(ind, c) else localConnection(ind, c, s)

    /** A connection between federates: `link`, with a `Codec` and `@absent_after`. */
    private def link(ind: Int, c: ast.Connection): Unit =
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
              line(ind, s"linkPhysical($a, $b${after.fold("")(d => s", Some($d)")})")
            case (Some(a), Some(b)) =>
              line(
                ind,
                s"link($a, $b, ${after.fold("None")(d => s"Some($d)")}${absentAfter(c, r)})"
              )
            case _ =>
              err("a link connects an output of one federate to an input of another", c.pos)
        case _ => err("multiports and banks are not supported between federates", c.pos)

    /** The `absentAfter` argument of a link into `dst`. Upstream `FedASTUtils.findMaxSTAA`: the
      * `@absent_after` of the link if it is not zero; else, with decentralized coordination, the
      * largest STP/STAA value of the reactions that react to the port.
      */
    private def absentAfter(c: ast.Connection, dst: ast.VarRef): String =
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

    private def localConnection(ind: Int, c: ast.Connection, s: Scope): Unit =
      c.serializer.foreach(_ =>
        warn(reactors.Warning.SerializerIgnored, "serializers are ignored", c.pos)
      )
      val l = c.left.map(portRef(_, s))
      val r = c.right.map(portRef(_, s))
      flushViews(ind)
      val after = c.delay.map(expr(_, asTime = true))
      val delaySrc = c.delay.filterNot(literal).map(exprSource)
      val start = out.length
      // `@allow` of assembly kinds: the runtime's `allow` (generator kinds end here).
      val kinds = Allows.assemblyKinds(c)
      val allow =
        if kinds.isEmpty then ""
        else kinds.map(k => s"Warning.$k").mkString(", allow = Set(", ", ", ")")
      (l, r) match
        case (List(a), List(b)) if !c.iterated && !c.physical =>
          after match
            case Some(d) => line(ind, s"connect($a, $b, $d$allow)")
            case None    => line(ind, s"connect($a, $b$allow)")
        case (List(a), List(b)) if c.physical && after.isEmpty =>
          line(ind, s"connectPhysical($a, $b$allow)")
        case (List(a), List(b)) if c.iterated && !c.physical && after.isEmpty =>
          line(ind, s"broadcast($a, $b$allow)")
        case _ =>
          line(
            ind,
            s"connectAll(Vector(${l.mkString(", ")}), Vector(${r.mkString(", ")}), ${c.iterated}, ${after
                .fold("None")(d => s"Some($d)")}, ${c.physical}$allow)"
          )
      delaySrc.foreach { src =>
        val stmt = out.substring(start).trim
        out.setLength(start)
        line(ind, s"lfSource($stmt, \"delay\", ${lit(src)})")
      }

    /** `.name(a, b, c, d)` calls of at most four arguments each (the builders' arities). */
    private def chunks(name: String, xs: List[String]): String =
      // The same field of two children (`r1.in, r2.in`) is reported as overlapping when both are
      // arguments of one call (a false positive of the separation checker): one call each then.
      val last = xs.map(_.split('.').last)
      val size = if last.distinct.size < last.size then 1 else 4
      xs.grouped(size).map(g => s".$name(${g.mkString(", ")})").mkString

    /** The state variables that `codes` read and write. A write is `s.set`, `s.update`, `s.modify`
      * or `s :=`; any other use of the name is a read. Over-approximate: a local that shadows a
      * state name counts.
      */
    private def stateUse(codes: List[String]): (List[String], List[String]) =
      val text = codes.mkString("\n")
      val names = stateNames.toList.sorted
      def q(n: String) = java.util.regex.Pattern.quote(n)
      val writes = names.filter(n =>
        raw"(?<![\w.$$`])${q(n)}\s*(\.\s*(set|update|modify)\b|:=)".r.findFirstIn(text).isDefined
      )
      val reads = names.filter(n =>
        !writes.contains(n) && raw"(?<![\w.$$`])${q(n)}(?![\w`])".r.findFirstIn(text).isDefined
      )
      (reads.map(ident), writes.map(ident))

    /** Target code with the generator's rewrites: `setMode(M)` becomes the declared transition
      * (`M.reset.set()` or `M.history.set()`), and `b.p` of a bank becomes its view.
      */
    private def rewrite(
        code: String,
        history: Set[String],
        bankPorts: List[(String, String)]
    ): String =
      val modes = raw"(?<![\w.])setMode\(\s*([A-Za-z_][A-Za-z0-9_]*)\s*\)".r.replaceAllIn(
        code,
        m =>
          val n = m.group(1)
          java.util.regex.Matcher.quoteReplacement(
            s"${n}.${if history(n) then "history" else "reset"}.set()"
          )
      )
      bankPorts.distinct.foldLeft(modes) { case (acc, (b, p)) =>
        acc.replaceAll(
          raw"(?<![\w.`])" + java.util.regex.Pattern.quote(b) + raw"\s*\.\s*" +
            java.util.regex.Pattern.quote(p) + raw"(?![\w`])",
          java.util.regex.Matcher.quoteReplacement(s"`$b.$p`")
        )
      }

    private def reaction(ind: Int, r: ast.Reaction, s: Scope): Unit =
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
      val history = r.effects.collect { case ast.Effect.Transition(ast.TransitionKind.History, m) =>
        m
      }.toSet
      val refs = r.triggers.collect { case ast.Trigger.Ref(ref) => ref } ++ r.sources ++
        r.effects.collect { case ast.Effect.Ref(ref) => ref }
      val bankPorts = refs.collect {
        case ast.VarRef(Some(b), p, _, _) if s.banks(b) => (b, p)
      }
      def code(c: ast.Code): String = rewrite(channels(c.raw, s), history, bankPorts)
      val codes = (r.code.toList ++ r.deadline.flatMap(_.code).toList ++ tardy.toList).map(code)
      val (rd, wr) = stateUse(codes)
      flushViews(ind)
      val head = StringBuilder()
      if r.mutation then
        // A mutation is dynamic: what it creates and connects is known at run time only, so the
        // engine checks its accesses (a dynamic reaction of the capability DSL).
        // One call per element: a `Vector` of fields fails the separation checker.
        head ++= "dynamicReaction()"
        trig.foreach(t => head ++= s".trigger($t)")
        src.foreach(x => head ++= s".source($x)")
        eff.foreach(x => head ++= s".effect($x)")
        rd.foreach(x => head ++= s".read($x)")
        wr.foreach(x => head ++= s".write($x)")
        r.name.foreach(n => head ++= s".named(${lit(n)})")
      else
        head ++= s"reaction(${trig.take(4).mkString(", ")})"
        head ++= chunks("triggers", trig.drop(4))
        head ++= chunks("sources", src)
        head ++= chunks("effects", eff)
        head ++= chunks("reads", rd)
        head ++= chunks("writes", wr)
        r.name.foreach(n => head ++= s".named(${lit(n)})")
        // `@physical`: the body may read physical time (opt-in; a deviation from upstream LF).
        if r.attributes.exists(_.name == "physical") then head ++= ".withPhysicalTime"
      val pure = r.attributes.exists(_.name == "pure")
      // Feature 034: LF has no effect annotations; a body that names `Io` or `Rng` declares it.
      if !pure && !r.mutation then
        r.code.foreach(c => capabilitiesOf(c.raw).foreach(k => head ++= s".uses[$k]"))
      val dl = r.deadline.map(d => (expr(d.delay, asTime = true), d.code))
      val dlSrc = r.deadline
        .map(_.delay)
        .filterNot(literal)
        .map(e => s".withLfSource(\"deadline\", ${lit(exprSource(e))})")
        .getOrElse("")
      r.code match
        case None if r.mutation => err("a mutation needs a body", r.pos)
        case None               =>
          line(ind, s"$head.declared" + dl.fold("")((d, _) => s".deadlineHint($d)") + dlSrc)
          dl.flatMap(_._2).foreach(_ => err("deadline handler on a reaction without a body", r.pos))
          tardy.foreach(_ => err("tardy handler on a reaction without a body", r.pos))
        case Some(c) =>
          // The LF code, when the DSL needs other text (`setMode`, channel writes, bank views):
          // LF export gives back the LF code.
          def orig(field: String, k: ast.Code): String =
            if code(k) == k.raw then ""
            else s".withLfSource(${lit(field)}, ${lit(k.raw)})"
          val srcs = orig("code", c) + dl.flatMap(_._2).fold("")(orig("deadlineCode", _)) +
            tardy.fold("")(orig("tardyCode", _))
          val kind = if r.mutation then ".mutation" else if pure then ".pure" else ""
          line(ind, s"$head$kind {")
          block(ind + 1, code(c))
          val close = dl match
            case None => "}"
            case Some((d, None)) if r.attributes.exists(_.name == SupervisionLf.deadlineFault) =>
              s"}.deadlineFault($d)$dlSrc"
            case Some((d, None))    => s"}.deadlineHint($d)$dlSrc"
            case Some((d, Some(h))) =>
              line(ind, s"}.deadline($d) {")
              block(ind + 1, code(h))
              s"}$dlSrc"
          tardy match
            case None    => line(ind, close + srcs)
            case Some(h) =>
              line(ind, s"$close.tardy {")
              block(ind + 1, code(h))
              line(ind, "}" + srcs)

    private def actions(ms: List[ast.Member]): List[ast.Action] = ms.flatMap {
      case a: ast.Action => List(a)
      case m: ast.Mode   => actions(m.members)
      case _             => Nil
    }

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
          case ("workers", ast.Element.Lit(ast.Literal.Int(n))) => Some(s"workers = $n")
          case ("seed", ast.Element.Lit(ast.Literal.Int(n))) if n.isValidLong =>
            Some(s"seed = ${n}L")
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
      line(0, "")
      line(0, s"object ${name}Main:")
      auto.foreach(a =>
        line(1, s"// keepalive = true because of the physical action ${a.name} (as lfc)")
      )
      if federated then line(1, "// keepalive = true for a federated program (as lfc)")
      val keep = Option.when(federated || auto.isDefined)("keepalive = true")
      line(1, s"val config: RunConfig = RunConfig(${(cfg ++ keep).mkString(", ")})")
      if cli.isEmpty then
        line(1, s"def program(): ${ident(name)} = ${ident(name)}()")
        line(
          1,
          s"def main(args: Array[String]): Unit = ${o.runtime}.LfMain.$run(program(), config, args.toList)"
        )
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
        line(
          1,
          s"def main(args: Array[String]): Unit =\n    ${o.runtime}.LfMain.$run(params, o => program(o), config, args.toList)"
        )

    /** Main parameters that set a port or bank width, also through parameters passed down unchanged
      * (upstream CMainFunctionGenerator.findWidthParams).
      */
    private def widthParams(main: ClassRef, names: Set[String]): Set[String] =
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
