package reactors.lf

import language.experimental.safe

/** Canonical Lingua Franca pretty printer.
  *
  * Layout: 2-space indent, one member per line, a blank line around multi-line members, a blank
  * line between top-level sections and reactors. Code bodies are re-indented: a short body written
  * on one line stays inline as `{= body =}`, other bodies go on their own lines. Long lists and
  * instantiation arguments wrap. Leading comments are re-emitted on their own lines. `;` is emitted
  * only where the next member would otherwise be parsed as a continuation.
  *
  * Laws: `Parser.parse(format(m)) == Right(m)` for every parsed `m`, and `format` is idempotent.
  */
object Formatter:

  private val maxInline = 80
  private val maxLine = 100

  def format(m: Model): String =
    val target = m.target.map(t => withComments(t.comments, 0, targetDecl(t))).toList
    val imports = m.imports.map(i => withComments(i.comments, 0, importDecl(i)))
    val preambles = m.preambles.map(p => member(p, 0, semi = false))
    val sections = List(target, imports, preambles).filter(_.nonEmpty).map(_.mkString("\n"))
    val reactors = m.reactors.map(reactor)
    val trailing = m.trailingComments.map(_.text)
    val blocks =
      sections ++ reactors ++ (if trailing.isEmpty then Nil else List(trailing.mkString("\n")))
    blocks.mkString("", "\n\n", "\n")

  private def ind(level: Int): String = "  " * level

  /** Leading comments, `text`, an optional `;`, then the same-line trailing comment. */
  private def withComments(cs: List[Comment], level: Int, text: String, semi: Boolean = false) =
    val (trailing, leading) = cs.partition(_.trailing)
    val last = text + (if semi then ";" else "") + trailing.map("  " + _.text).mkString
    (leading.map(c => ind(level) + c.text) :+ last).mkString("\n")

  // ------------------------------------------------------------ top level

  private def targetDecl(t: TargetDecl): String =
    (t.attributes.map(attribute) :+
      (s"target ${t.name}" + t.config.fold("")(c => " " + keyValues(c, 0)))).mkString("\n")

  private def keyValues(kvs: KeyValues, level: Int): String =
    if kvs.pairs.isEmpty then "{}"
    else
      val pairs = kvs.pairs.map(p => s"${ind(level + 1)}${p.key}: ${element(p.value, level + 1)}")
      pairs.mkString("{\n", ",\n", s"\n${ind(level)}}")

  private def element(e: Element, level: Int): String = e match
    case Element.Pairs(kv)       => keyValues(kv, level)
    case Element.Array(es)       => es.map(element(_, level)).mkString("[", ", ", "]")
    case Element.Lit(l)          => literal(l)
    case Element.TimeValue(time) => timeValue(time)
    case Element.Path(p)         => p

  private def importDecl(i: Import): String =
    val rs = i.reactors.map(r => r.name + r.alias.fold("")(a => s" as $a")).mkString(", ")
    val src = i.source match
      case ImportSource.File(p)    => s"\"$p\""
      case ImportSource.Package(p) => s"<$p>"
    (i.attributes.map(attribute) :+ s"import $rs from $src").mkString("\n")

  private def reactor(r: Reactor): String =
    val mods = (r.kind match
      case ReactorKind.Plain     => Nil
      case ReactorKind.Main      => List("main")
      case ReactorKind.Federated => List("federated")
    ) ++ (if r.realtime then List("realtime") else Nil)
    val name = r.name.fold("")(n => s" $n")
    val tps =
      if r.typeParams.isEmpty then ""
      else r.typeParams.map(typeParam).mkString("<", ", ", ">")
    val tail = r.host.fold("")(h => s" at $h") +
      (if r.superClasses.isEmpty then "" else r.superClasses.mkString(" extends ", ", ", ""))
    val head = (mods :+ "reactor").mkString(" ") + name + tps
    val ps = r.params.map(parameter(_, 0))
    val oneLine = head + (if ps.isEmpty then "" else ps.mkString("(", ", ", ")")) + tail
    val header =
      if ps.isEmpty || oneLine.length <= maxLine && !oneLine.contains('\n') then oneLine
      else head + ps.map("    " + _).mkString("(\n", ",\n", "\n)") + tail
    val lines = r.attributes.map(attribute) :+ header
    withComments(r.comments, 0, lines.mkString("\n") + block(r.members, r.trailingComments, 0))

  /** ` {`, members and trailing comments, then the closing brace at `level`. */
  private def block(ms: List[Member], trailing: List[Comment], level: Int): String =
    val rendered = ms.zipWithIndex.map { (m, i) =>
      val semi = ms.lift(i + 1).exists(needsSemi(m, _))
      member(m, level + 1, semi)
    }
    val joined = rendered.zipWithIndex.map { (text, i) =>
      val sep =
        if i == 0 then ""
        else if isBlock(ms(i - 1), rendered(i - 1)) || isBlock(ms(i), text) then "\n\n"
        else "\n"
      sep + text
    }.mkString
    val tc = trailing.map(c => ind(level + 1) + c.text).mkString("\n")
    val inner = List(joined, tc).filter(_.nonEmpty).mkString("\n")
    if inner.isEmpty then " {}" else s" {\n$inner\n${ind(level)}}"

  private def isBlock(m: Member, text: String): Boolean = m match
    case _: Reaction | _: Mode | _: Method | _: Watchdog | _: Preamble => true
    case _                                                             => text.contains('\n')

  /** `cur` ends where `next` could continue it (time unit, sources, parenthesized initializer). */
  private def needsSemi(cur: Member, next: Member): Boolean =
    val nextId = next match
      case i: Instantiation => i.attributes.isEmpty
      case c: Connection    => c.attributes.isEmpty && !c.iterated
      case _                => false
    // `0 x, y -> z` or `0 x as y -> z` would read `0 x` as a time.
    val nextUnit = next match
      case c: Connection =>
        c.attributes.isEmpty && !c.iterated && c.left.headOption.exists(r =>
          r.container.isEmpty && !r.interleaved && (c.left.size > 1 || r.alias.isDefined)
        )
      case _ => false
    val nextParen = next match
      case c: Connection => c.attributes.isEmpty && c.iterated
      case _             => false
    def intExpr(e: Option[Expr]) = e.exists {
      case Expr.Lit(Literal.Int(_)) => true
      case _                        => false
    }
    cur match
      case r: Reaction   => r.code.isEmpty && r.lateness.isEmpty && r.deadline.isEmpty && nextId
      case c: Connection => intExpr(c.delay) && nextUnit
      case s: StateVar   =>
        s.init match
          case None                        => nextParen
          case Some(Initializer.Assign(e)) => intExpr(Some(e)) && nextUnit
          case Some(_)                     => false
      case t: Timer  => t.offset.isEmpty && nextParen
      case a: Action => a.minDelay.isEmpty && a.tpe.isEmpty && nextParen
      case _         => false

  // ------------------------------------------------------------ members

  /** `parenLast`: write `@a()` for a last attribute without parameters, so that a following `(` (an
    * iterated connection) is not read as its parameter list.
    */
  private def attrLines(as: List[Attribute], level: Int, parenLast: Boolean): List[String] =
    as.zipWithIndex.map { (a, k) =>
      val empty = parenLast && k == as.size - 1 && a.params.isEmpty
      ind(level) + attribute(a) + (if empty then "()" else "")
    }

  private def member(m: Member, level: Int, semi: Boolean): String =
    val i = ind(level)
    val (attrs, text) = m match
      case p: Preamble =>
        (Nil, p.visibility.fold("")(v => visibility(v) + " ") + "preamble " + code(p.code, level))
      case s: StateVar =>
        val head = (if s.reset then "reset " else "") + s"state ${s.name}"
        (s.attributes, head + typed(s.tpe, level) + s.init.fold("")(initializer(_, level)))
      case m: Method =>
        val args = m.args.map(a => a.name + typed(a.tpe, level)).mkString(", ")
        val head = (if m.const then "const " else "") + s"method ${m.name}($args)"
        (Nil, head + typed(m.returnType, level) + " " + code(m.code, level))
      case p: Input =>
        val head = (if p.mutable then "mutable " else "") + "input" + width(p.width, level)
        (p.attributes, s"$head ${p.name}" + typed(p.tpe, level))
      case p: Output =>
        (p.attributes, s"output${width(p.width, level)} ${p.name}" + typed(p.tpe, level))
      case t: Timer =>
        val args = (t.offset.toList ++ t.period.toList).map(expr(_, level))
        (
          t.attributes,
          s"timer ${t.name}" + (if args.isEmpty then "" else args.mkString("(", ", ", ")"))
        )
      case a: Action =>
        val origin = a.origin.fold("") {
          case ActionOrigin.Logical  => "logical "
          case ActionOrigin.Physical => "physical "
        }
        val args = a.minDelay.map(expr(_, level)).toList ++ a.minSpacing.map(expr(_, level)) ++
          a.policy
        val argText = if args.isEmpty then "" else args.mkString("(", ", ", ")")
        (a.attributes, s"${origin}action ${a.name}$argText" + typed(a.tpe, level))
      case w: Watchdog =>
        val head = s"watchdog ${w.name}(${expr(w.timeout, level)})" + effects(w.effects)
        (w.attributes, head + " " + code(w.code, level))
      case n: Instantiation =>
        val targs =
          if n.typeArgs.isEmpty then "" else n.typeArgs.map(tpe(_, level)).mkString("<", ", ", ">")
        def args(l: Int) = n.args.map(a => a.param + initializer(a.init, l))
        val host = n.host.fold("")(h => s" at $h;")
        val head = s"${n.name} = new${width(n.width, level)} ${n.reactorClass}$targs"
        val flat = head + args(level).mkString("(", ", ", ")") + host
        val text =
          if (i + flat).length <= maxLine || n.args.isEmpty then flat
          else
            head + args(level + 1).map(ind(level + 1) + _).mkString("(\n", ",\n", s"\n$i)") + host
        (n.attributes, text)
      case c: Connection =>
        val left = c.left.map(varRef).mkString(", ")
        val l = if c.iterated then s"($left)+" else left
        val arrow = if c.physical then " ~> " else " -> "
        val text = l + arrow + c.right.map(varRef).mkString(", ") +
          c.delay.fold("")(d => " after " + expr(d, level)) +
          c.serializer.fold("")(s => s" serializer $s")
        (c.attributes, text)
      case r: Reaction =>
        val head = (if r.mutation then "mutation" else "reaction") + r.name.fold("")(n => s" $n") +
          r.triggers.map(trigger).mkString("(", ", ", ")") +
          (if r.sources.isEmpty then "" else r.sources.map(varRef).mkString(" ", ", ", "")) +
          effects(r.effects)
        val late = r.lateness.fold("") {
          case Lateness.Stp(staa, v, c) =>
            s" ${if staa then "STAA" else "STP"}(${expr(v, level)}) ${code(c, level)}"
          case Lateness.Tardy(c) => " tardy" + c.fold("")(" " + code(_, level))
        }
        val dl = r.deadline.fold("")(d =>
          s" deadline(${expr(d.delay, level)})" + d.code.fold("")(" " + code(_, level))
        )
        (r.attributes, head + r.code.fold("")(" " + code(_, level)) + late + dl)
      case m: Mode =>
        val head = (if m.initial then "initial " else "") + "mode" + m.name.fold("")(n => s" $n")
        (Nil, head + block(m.members, m.trailingComments, level))
    val parenLast = m match
      case c: Connection => c.iterated
      case _             => false
    val lines = attrLines(attrs, level, parenLast) :+ (i + text)
    withComments(m.comments, level, lines.mkString("\n"), semi)

  private def visibility(v: Visibility): String = v match
    case Visibility.Private => "private"
    case Visibility.Public  => "public"

  private def effects(es: List[Effect]): String =
    if es.isEmpty then ""
    else
      es.map {
        case Effect.Ref(r)                                => varRef(r)
        case Effect.Transition(TransitionKind.Reset, m)   => s"reset($m)"
        case Effect.Transition(TransitionKind.History, m) => s"history($m)"
      }.mkString(" -> ", ", ", "")

  private def trigger(t: Trigger): String = t match
    case Trigger.Startup  => "startup"
    case Trigger.Shutdown => "shutdown"
    case Trigger.Reset    => "reset"
    case Trigger.Ref(r)   => varRef(r)

  private def varRef(r: VarRef): String =
    val base = r.container.fold(r.variable)(c => s"$c.${r.variable}")
    (if r.interleaved then s"interleaved($base)" else base) + r.alias.fold("")(a => s" as $a")

  // ------------------------------------------------------------ pieces

  private def attribute(a: Attribute): String =
    def value(v: Literal | Time): String = v match
      case l: Literal => literal(l)
      case t: Time    => timeValue(t)
    val ps = a.params.map {
      case AttrParam(Some(n), Some(v)) => s"$n = ${value(v)}"
      case AttrParam(None, Some(v))    => value(v)
      case AttrParam(n, None)          => n.getOrElse("")
    }
    "@" + a.name + (if ps.isEmpty then "" else ps.mkString("(", ", ", ")"))

  private def parameter(p: Parameter, level: Int): String =
    p.attributes.map(attribute(_) + " ").mkString + p.name + typed(p.tpe, level) +
      p.init.fold("")(initializer(_, level))

  private def typeParam(t: TypeParam): String = t match
    case TypeParam.Ids(ids)     => ids.mkString(" ")
    case TypeParam.CodeParam(c) => code(c, 0)

  private def typed(t: Option[Type], level: Int): String = t.fold("")(": " + tpe(_, level))

  private def tpe(t: Type, level: Int): String = t match
    case Type.TimeType                   => "time"
    case Type.Named(n, args, stars, arr) =>
      n + (if args.isEmpty then "" else args.map(tpe(_, level)).mkString("<", ", ", ">")) +
        "*" * stars + arr.fold("")(a => "[" + a.length.fold("")(_.toString) + "]")
    case Type.CodeType(c) => code(c, level)

  private def width(w: Option[WidthSpec], level: Int): String = w.fold("") {
    case WidthSpec.Variable  => "[]"
    case WidthSpec.Terms(ts) =>
      ts.map {
        case WidthTerm.Width(n)    => n.toString
        case WidthTerm.Param(n)    => n
        case WidthTerm.WidthOf(r)  => s"widthof(${varRef(r)})"
        case WidthTerm.CodeTerm(c) => code(c, level)
      }.mkString("[", " + ", "]")
  }

  private def initializer(i: Initializer, level: Int): String = i match
    case Initializer.Assign(e)  => " = " + expr(e, level)
    case Initializer.Braced(es) => list(es.map(expr(_, level)), "{", "}", level)
    case Initializer.Paren(es)  => list(es.map(expr(_, level)), "(", ")", level)

  private def expr(e: Expr, level: Int): String = e match
    case Expr.Lit(l)      => literal(l)
    case Expr.TimeExpr(t) => timeValue(t)
    case Expr.ParamRef(n) => n
    case Expr.CodeExpr(c) => code(c, level)
    case Expr.Braced(es)  => list(es.map(expr(_, level + 1)), "{", "}", level)
    case Expr.Bracket(es) => list(es.map(expr(_, level + 1)), "[", "]", level)
    case Expr.Paren(es)   => list(es.map(expr(_, level + 1)), "(", ")", level)

  /** Inline list, or for a long one, items packed into lines of at most `maxLine` columns. */
  private def list(items: List[String], open: String, close: String, level: Int): String =
    val flat = items.mkString(open, ", ", close)
    if flat.length <= maxInline || items.exists(_.contains('\n')) then flat
    else
      val pad = ind(level + 1)
      val rows = items.foldLeft(List.empty[String]) {
        case (row :: done, it) if pad.length + row.length + it.length + 3 <= maxLine =>
          s"$row, $it" :: done
        case (done, it) => it :: done
      }
      rows.reverse.map(pad + _).mkString(s"$open\n", ",\n", s"\n${ind(level)}$close")

  private def literal(l: Literal): String = l match
    case Literal.Str(raw)   => raw
    case Literal.Char(raw)  => raw
    case Literal.Int(v)     => v.toString
    case Literal.Float(raw) => raw
    case Literal.Bool(raw)  => raw

  private def timeValue(t: Time): String = t match
    case Time.Interval(v, u) => s"$v $u"
    case Time.Forever        => "forever"
    case Time.Never          => "never"

  /** `{= body =}` for short single-line bodies, else the body on its own lines at `level + 1`. */
  private def code(c: Code, level: Int): String =
    val n = c.normalized
    val unsafeInline = List("//", "#", "/*", "'''").exists(n.contains)
    if n.isEmpty then "{= =}"
    else if !c.raw.contains('\n') && n.length <= maxInline && !unsafeInline then s"{= $n =}"
    else
      val body = n.split("\n", -1).map(l => if l.isEmpty then l else ind(level + 1) + l)
      body.mkString("{=\n", "\n", s"\n${ind(level)}=}")
