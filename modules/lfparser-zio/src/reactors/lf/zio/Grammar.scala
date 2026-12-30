package reactors.lf.zio

import language.experimental.captureChecking

import reactors.lf.*
import scala.annotation.tailrec
import scala.util.boundary.break

/** Recursive-descent productions, one per rule of the cats-parse grammar in `lfparser-typelevel`,
  * with the same choices, commits and positions. See [[Cursor]] for the failure protocol.
  */
private[zio] final class Grammar(text: String) extends Cursor(text):
  private type K[A] = (List[Comment], Pos) -> A
  private type MemberK = K[Member]
  private type AttrMemberK = List[Attribute] -> MemberK

  // ------------------------------------------------------------ tokens

  def sym(s: String)(using Fail): Unit =
    val _ = token(s"'$s'")(j => if text.startsWith(s, j) then j + s.length else -1)

  def kw(k: String)(using Fail): Unit =
    val _ = token(s"'$k'") { j =>
      val e = identEnd(j)
      if e - j == k.length && text.startsWith(k, j) then e else -1
    }

  def has(k: String)(using Fail): Boolean = opt(kw(k)).isDefined
  def kwAs[A](k: String, a: A)(using Fail): Option[A] = opt(kw(k)).map(_ => a)

  def ident()(using Fail): String =
    val j = token("identifier") { j =>
      val e = identEnd(j)
      if e >= 0 && !isKeyword(j, e) then e else -1
    }
    text.substring(j, i)

  /** Identifier, keywords included. */
  def anyIdent()(using Fail): String =
    val j = token("identifier")(identEnd)
    text.substring(j, i)

  def lbrace()(using Fail): Unit =
    val _ = token("'{'") { j =>
      if j < n && text(j) == '{' && !text.startsWith("=", j + 1) then j + 1 else -1
    }
  def rbrace()(using Fail): Unit = sym("}")
  def comma()(using Fail): Unit = sym(",")
  def semi()(using Fail): Unit = sym(";")

  def parens[A](p: Fail ?=> A)(using Fail): A =
    sym("(")
    val a = p
    sym(")")
    a

  /** `open p, p, ... ,? close` */
  def list[A](opening: Fail ?=> Unit, close: String)(p: Fail ?=> A)(using Fail): List[A] =
    opening
    val as = sepBy0(p, comma())
    val _ = opt(comma())
    sym(close)
    as

  /** Digits as an `Int`; too large a value commits. */
  def smallInt()(using Fail): Int =
    val j = token("digit")(digitsEnd)
    val v = BigInt(text.substring(j, i))
    if v.isValidInt then v.toInt else fail("smaller number", j)

  def stringLit()(using Fail): String =
    val j = token("string")(stringEnd)
    text.substring(j, i)

  /** Host after `at`, verbatim (`user@host:port`, `10.0.0.1`, `[::1]:80`). */
  def host()(using Fail): String =
    val j = token("host")(charsEnd(_)(c => isIdChar(c) || "._-@:%[]".contains(c)))
    text.substring(j, i)

  // ------------------------------------------------------------ literals

  def float()(using Fail): Literal =
    val j = token("number")(floatEnd)
    Literal.Float(text.substring(j, i))

  def int()(using Fail): Literal =
    val j = token("number")(intEnd)
    Literal.Int(BigInt(text.substring(j, i)))

  /** `INT ID` is a time unless the ID starts the next member (`s = new ...`, `s.x -> ...`). */
  def time()(using Fail): Time =
    val j = skipSp(i)
    val d = digitsEnd(j)
    val u = if d < 0 then -1 else skipSp(d)
    val e = if d < 0 then -1 else identEnd(u)
    if e >= 0 && !isKeyword(u, e) && !unitFollows(e) then
      val v = BigInt(text.substring(j, d))
      if !v.isValidLong then
        i = d
        fail("smaller time value", j)
      i = e
      Time.Interval(v.toLong, text.substring(u, e))
    else kwAs("forever", Time.Forever).getOrElse { kw("never"); Time.Never }

  private def unitFollows(e: Int): Boolean =
    val k = skipSp(e)
    k < n && (text(k) == '=' || text(k) == '.') || text.startsWith("->", k) ||
    text.startsWith("~>", k)

  /** Literal, but not a number. */
  def literalNoNumber()(using Fail): Literal =
    val j = skipSp(i)
    val s = stringEnd(j)
    val c = charEnd(j)
    val b = identEnd(j)
    if s >= 0 then
      i = s
      Literal.Str(text.substring(j, s))
    else if c >= 0 then
      i = c
      Literal.Char(text.substring(j, c))
    else if b >= 0 && Grammar.bools(text.substring(j, b)) then
      i = b
      Literal.Bool(text.substring(j, b))
    else fail("literal", j)

  def literalOrTime()(using Fail): Literal | Time =
    (opt(float()): Option[Literal | Time])
      .orElse(opt(time()))
      .orElse(opt(int()))
      .getOrElse(literalNoNumber())

  // ------------------------------------------------------------ code

  def code()(using Fail): Code =
    val j = skipSp(i)
    if !text.startsWith("{=", j) then fail("'{='", j)
    val e = codeEnd(j + 2)
    if e >= n then
      i = n
      fail("'=}'", n)
    i = e + 2
    Code(text.substring(j + 2, e))

  // ------------------------------------------------------------ expressions and types

  def expr()(using Fail): Expr = nested {
    (opt(float()).map(Expr.Lit(_)): Option[Expr])
      .orElse(opt(time()).map(Expr.TimeExpr(_)))
      .orElse(opt(int()).map(Expr.Lit(_)))
      .orElse(opt(literalNoNumber()).map(Expr.Lit(_)))
      .orElse(opt(code()).map(Expr.CodeExpr(_)))
      .orElse(opt(list(lbrace(), "}")(expr())).map(Expr.Braced(_)))
      .orElse(opt(list(sym("["), "]")(expr())).map(Expr.Bracket(_)))
      .orElse(opt(list(sym("("), ")")(expr())).map(Expr.Paren(_)))
      .getOrElse(Expr.ParamRef(ident()))
  }

  /** `a.b::c`, no blanks inside, the first part not a keyword. */
  def dottedName()(using Fail): String =
    @tailrec def rest(e: Int): Int =
      val sep = if text.startsWith("::", e) then 2 else if e < n && text(e) == '.' then 1 else 0
      val next = if sep == 0 then -1 else identEnd(e + sep)
      if next < 0 then e else rest(next)
    val j = token("identifier") { j =>
      val e = identEnd(j)
      if e < 0 || isKeyword(j, e) then -1 else rest(e)
    }
    text.substring(j, i)

  def arraySpec()(using Fail): ArraySpec =
    sym("[")
    if opt(sym("]")).isDefined then ArraySpec(None)
    else
      val len = smallInt()
      sym("]")
      ArraySpec(Some(len))

  def tpe()(using Fail): Type = nested {
    if has("time") then Type.TimeType
    else
      opt(code()).map(Type.CodeType(_)).getOrElse {
        val name = dottedName()
        val args = opt {
          sym("<")
          val ts = sepBy1(tpe(), comma())
          sym(">")
          ts
        }
        val stars = many(sym("*")).size
        Type.Named(name, args.getOrElse(Nil), stars, opt(arraySpec()))
      }
  }

  def typeSuffix()(using Fail): Option[Type] = opt { sym(":"); tpe() }

  def initializer()(using Fail): Initializer =
    (opt { sym("="); expr() }.map(Initializer.Assign(_)): Option[Initializer])
      .orElse(opt(list(lbrace(), "}")(expr())).map(Initializer.Braced(_)))
      .getOrElse(Initializer.Paren(list(sym("("), ")")(expr())))

  // ------------------------------------------------------------ references

  private def varRefCore()(using Fail): (Option[String], String) =
    val a = ident()
    opt { sym("."); ident() } match
      case Some(v) => (Some(a), v)
      case None    => (None, a)

  def varRef()(using Fail): VarRef =
    val at = pos(skipSp(i))
    val ((c, v), il) = opt { kw("interleaved"); parens(varRefCore()) }
      .map((_, true))
      .getOrElse((varRefCore(), false))
    val alias = opt { kw("as"); ident() }
    VarRef(c, v, il, alias)(at)

  def trigger()(using Fail): Trigger =
    kwAs("startup", Trigger.Startup)
      .orElse(kwAs("shutdown", Trigger.Shutdown))
      .orElse(kwAs("reset", Trigger.Reset))
      .getOrElse(Trigger.Ref(varRef()))

  def effect()(using Fail): Effect =
    kwAs("reset", TransitionKind.Reset).orElse(kwAs("history", TransitionKind.History)) match
      case Some(k) => Effect.Transition(k, parens(ident()))
      case None    => Effect.Ref(varRef())

  /** The upstream terminal `widthof(`, one token. */
  private def widthofOpen()(using Fail): Unit =
    val _ = token("'widthof('") { j =>
      val e = identEnd(j)
      if e - j == 7 && text.startsWith("widthof", j) && e < n && text(e) == '(' then e + 1
      else -1
    }

  def widthSpec()(using Fail): WidthSpec =
    def term()(using Fail): WidthTerm =
      (opt(smallInt()).map(WidthTerm.Width(_)): Option[WidthTerm])
        // Upstream terminal 'widthof(': no space before the parenthesis.
        .orElse(opt { widthofOpen(); val r = varRef(); sym(")"); r }.map(WidthTerm.WidthOf(_)))
        .orElse(opt(code()).map(WidthTerm.CodeTerm(_)))
        .getOrElse(WidthTerm.Param(ident()))
    sym("[")
    if opt(sym("]")).isDefined then WidthSpec.Variable
    else
      val ts = sepBy1(term(), sym("+"))
      sym("]")
      WidthSpec.Terms(ts)

  // ------------------------------------------------------------ attributes, parameters

  def attribute()(using Fail): Attribute =
    def param()(using Fail): AttrParam =
      opt(soft(ident()) { sym("="); literalOrTime() })
        .map((n, v) => AttrParam(Some(n), Some(v)))
        .orElse(opt(literalOrTime()).map(v => AttrParam(None, Some(v))))
        .getOrElse(AttrParam(Some(ident()), None))
    sym("@")
    val name = anyIdent()
    val ps = opt(parens { val ps = sepBy0(param(), comma()); val _ = opt(comma()); ps })
    Attribute(name, ps.getOrElse(Nil))

  def attributes()(using Fail): List[Attribute] = many(attribute())

  def parameter()(using Fail): Parameter =
    val as = attributes()
    val name = ident()
    val t = typeSuffix()
    Parameter(as, name, t, opt(initializer()))

  // ------------------------------------------------------------ members

  def preamble()(using Fail): K[Preamble] =
    val v = kwAs("private", Visibility.Private).orElse(kwAs("public", Visibility.Public))
    kw("preamble")
    val c = code()
    (cs, p) => Preamble(v, c, cs)(p)

  def method()(using Fail): MemberK =
    val const = has("const")
    kw("method")
    val name = ident()
    val args = parens(sepBy0(MethodArg(ident(), typeSuffix()), comma()))
    val ret = typeSuffix()
    val body = code()
    (cs, p) => Method(const, name, args, ret, body, cs)(p)

  def stateVar()(using Fail): AttrMemberK =
    val reset = has("reset")
    kw("state")
    val name = ident()
    val t = typeSuffix()
    val init = opt(initializer())
    as => (cs, p) => StateVar(as, reset, name, t, init, cs)(p)

  def input()(using Fail): AttrMemberK =
    val mutable = has("mutable")
    kw("input")
    val w = opt(widthSpec())
    val name = ident()
    val t = typeSuffix()
    as => (cs, p) => Input(as, mutable, w, name, t, cs)(p)

  def output()(using Fail): AttrMemberK =
    kw("output")
    val w = opt(widthSpec())
    val name = ident()
    val t = typeSuffix()
    as => (cs, p) => Output(as, w, name, t, cs)(p)

  def timer()(using Fail): AttrMemberK =
    kw("timer")
    val name = ident()
    val args = opt(parens { val o = expr(); (o, opt { comma(); expr() }) })
    as => (cs, p) => Timer(as, name, args.map(_._1), args.flatMap(_._2), cs)(p)

  def action()(using Fail): AttrMemberK =
    val origin =
      kwAs("logical", ActionOrigin.Logical).orElse(kwAs("physical", ActionOrigin.Physical))
    kw("action")
    val name = ident()
    val args = opt(parens {
      val minDelay = expr()
      (minDelay, opt { comma(); val s = expr(); (s, opt { comma(); stringLit() }) })
    })
    val t = typeSuffix()
    val minSpacing = args.flatMap(_._2).map(_._1)
    val policy = args.flatMap(_._2).flatMap(_._2)
    as => (cs, p) => Action(as, origin, name, args.map(_._1), minSpacing, policy, t, cs)(p)

  private def effects()(using Fail): List[Effect] =
    opt { sym("->"); sepBy1(effect(), comma()) }.getOrElse(Nil)

  def watchdog()(using Fail): AttrMemberK =
    kw("watchdog")
    val name = ident()
    val timeout = parens(expr())
    val es = effects()
    val c = code()
    as => (cs, p) => Watchdog(as, name, timeout, es, c, cs)(p)

  def lateness()(using Fail): Lateness =
    kwAs("STP", false).orElse(kwAs("STAA", true)) match
      case Some(staa) =>
        val v = parens(expr())
        Lateness.Stp(staa, v, code())
      case None =>
        kw("tardy")
        Lateness.Tardy(opt(code()))

  def deadline()(using Fail): Deadline =
    kw("deadline")
    val d = parens(expr())
    Deadline(d, opt(code()))

  def reaction()(using Fail): AttrMemberK =
    val mutation = kwAs("reaction", false).getOrElse { kw("mutation"); true }
    val name = opt(ident())
    val ts = parens(sepBy0(trigger(), comma()))
    val ss = sepBy0(varRef(), comma())
    val es = effects()
    val c = opt(code())
    val l = opt(lateness())
    val d = opt(deadline())
    as => (cs, p) => Reaction(as, mutation, name, ts, ss, es, c, l, d, cs)(p)

  def instantiation()(using Fail): AttrMemberK =
    val (name, _) = soft(ident()) { sym("="); kw("new") }
    val w = opt(widthSpec())
    val cls = ident()
    val targs = opt {
      sym("<")
      val ts = sepBy1(tpe(), comma())
      sym(">")
      ts
    }
    val args = parens(sepBy0({ val p = ident(); Assignment(p, initializer()) }, comma()))
    val h = opt { kw("at"); val h = host(); semi(); h }
    as => (cs, p) => Instantiation(as, name, w, cls, targs.getOrElse(Nil), args, h, cs)(p)

  def connection()(using Fail): AttrMemberK =
    val (left, iterated) = opt {
      val l = parens(sepBy1(varRef(), comma()))
      (l, opt(sym("+")).isDefined)
    }.getOrElse((sepBy1(varRef(), comma()), false))
    val physical = opt(sym("->")).map(_ => false).getOrElse { sym("~>"); true }
    val right = sepBy1(varRef(), comma())
    val delay = opt { kw("after"); expr() }
    val serializer = opt { kw("serializer"); stringLit() }
    as => (cs, p) => Connection(as, left, iterated, physical, right, delay, serializer, cs)(p)

  /** A comment after an element on the same line. */
  private def sameLineComment(): Option[Comment] =
    val k = charsEnd(i)(c => c == ' ' || c == '\t').max(i)
    commentEnd(k) match
      case -1 => None
      case e  =>
        i = e
        Some(Comment(text.substring(k, e).trim, trailing = true))

  /** Whitespace and comments, keeping the comments. */
  def trivia(): List[Comment] =
    @tailrec def loop(acc: List[Comment]): List[Comment] =
      if i < n && Cursor.isWs(text(i)) then
        i += 1
        loop(acc)
      else
        commentEnd(i) match
          case -1 => acc.reverse
          case e  =>
            val c = Comment(text.substring(i, e).trim)
            i = e
            loop(c :: acc)
    loop(Nil)

  /** Element with its leading comments, position and same-line trailing comment. */
  def element[A](p: Fail ?=> K[A])(using Fail): A =
    val start = i
    val cs = trivia()
    val mid = i
    attempt(p) match
      case None =>
        if i == mid then i = start
        break(None)
      case Some(k) =>
        val _ = opt(semi())
        val t = sameLineComment()
        k(cs ++ t, pos(mid))

  def items[A](p: Fail ?=> K[A])(using Fail): List[A] = many(element(p))

  /** `{ members }`, returning members and trailing comments. */
  def body(member: Fail ?=> MemberK)(using Fail): (List[Member], List[Comment]) =
    lbrace()
    val ms = items(member)
    val tc = trivia()
    rbrace()
    (ms, tc)

  private def modeMember()(using Fail): MemberK =
    val as = attributes()
    (opt(stateVar()): Option[AttrMemberK])
      .orElse(opt(timer()))
      .orElse(opt(action()))
      .orElse(opt(watchdog()))
      .orElse(opt(reaction()))
      .orElse(opt(instantiation()))
      .getOrElse(connection())(as)

  def mode()(using Fail): MemberK =
    val initial = has("initial")
    kw("mode")
    val name = opt(ident())
    val (ms, tc) = body(modeMember())
    (cs, p) => Mode(initial, name, ms, cs, tc)(p)

  def member()(using Fail): MemberK =
    (opt(preamble()): Option[MemberK]).orElse(opt(method())).orElse(opt(mode())).getOrElse {
      val as = attributes()
      (opt(stateVar()): Option[AttrMemberK])
        .orElse(opt(input()))
        .orElse(opt(output()))
        .orElse(opt(timer()))
        .orElse(opt(action()))
        .orElse(opt(watchdog()))
        .orElse(opt(reaction()))
        .orElse(opt(instantiation()))
        .getOrElse(connection())(as)
    }

  // ------------------------------------------------------------ top level

  def reactor()(using Fail): K[Reactor] =
    def kind()(using Fail): Option[ReactorKind] =
      kwAs("main", ReactorKind.Main).orElse(kwAs("federated", ReactorKind.Federated))
    def typeParam()(using Fail): TypeParam =
      opt(code()).map(TypeParam.CodeParam(_)).getOrElse(TypeParam.Ids(ident() :: many(ident())))
    val as = attributes()
    val (k, rt) = kind() match
      case Some(kd) => (kd, has("realtime"))
      case None     =>
        if has("realtime") then (kind().getOrElse(ReactorKind.Plain), true)
        else (ReactorKind.Plain, false)
    kw("reactor")
    val name = opt(ident())
    val tps = opt {
      sym("<")
      val ts = sepBy1(typeParam(), comma())
      sym(">")
      ts
    }
    val ps = opt(parens(sepBy1(parameter(), comma())))
    val h = opt { kw("at"); host() }
    val ext = opt { kw("extends"); sepBy1(ident(), comma()) }
    val (ms, tc) = body(member())
    (cs, p) =>
      Reactor(
        as,
        k,
        rt,
        name,
        tps.getOrElse(Nil),
        ps.getOrElse(Nil),
        h,
        ext.getOrElse(Nil),
        ms,
        cs,
        tc
      )(p)

  def keyValues()(using Fail): KeyValues =
    def kebab()(using Fail): String =
      @tailrec def rest(e: Int): Int =
        if e < n && text(e) == '-' then
          identEnd(e + 1) match
            case -1 =>
              i = e + 1
              fail("identifier", e + 1)
            case next => rest(next)
        else e
      val j = token("identifier")(identEnd)
      i = rest(i)
      text.substring(j, i)
    def pair()(using Fail): KeyValue =
      val key = opt(kebab()).getOrElse(stringLit())
      sym(":")
      KeyValue(key, kvElement())
    lbrace()
    val ps = sepBy0(pair(), comma())
    val _ = opt(comma())
    rbrace()
    KeyValues(ps)

  private def kvElement()(using Fail): Element = nested {
    def path()(using Fail): String =
      @tailrec def loop(k: Int): Int =
        if k < n && Grammar.isPathChar(text(k)) then loop(k + 1)
        else if text.startsWith(":\\", k) then loop(k + 2)
        else k
      val j = token("path")(j => loop(j) match { case e if e > j => e; case _ => -1 })
      text.substring(j, i)
    (opt(keyValues()).map(Element.Pairs(_)): Option[Element])
      .orElse(opt(list(sym("["), "]")(kvElement())).map(Element.Array(_)))
      .orElse(opt(float()).map(Element.Lit(_)))
      .orElse(opt(time()).map(Element.TimeValue(_)))
      .orElse(opt(int()).map(Element.Lit(_)))
      .orElse(opt(literalNoNumber()).map(Element.Lit(_)))
      .getOrElse(Element.Path(path()))
  }

  // Attributes on `target` and `import` (own extension): soft, as in the cats-parse parser.
  def target()(using Fail): K[TargetDecl] =
    val (as, _) = soft(attributes())(kw("target"))
    val name = ident()
    val config = opt(keyValues())
    (cs, p) => TargetDecl(name, config, cs, as)(p)

  def importDecl()(using Fail): K[Import] =
    def imported()(using Fail): ImportedReactor =
      val name = ident()
      ImportedReactor(name, opt { kw("as"); ident() })
    def source()(using Fail): ImportSource =
      opt(stringLit()).map(s => ImportSource.File(s.substring(1, s.length - 1))).getOrElse {
        sym("<")
        val j = token("path")(charsEnd(_)(c => c != '>' && !c.isWhitespace))
        val path = text.substring(j, i)
        sym(">")
        ImportSource.Package(path)
      }
    val (as, _) = soft(attributes())(kw("import"))
    val rs = sepBy1(imported(), comma())
    kw("from")
    val s = source()
    (cs, p) => Import(rs, s, cs, as)(p)

  def model()(using Fail): Model =
    val t = opt(element(target()))
    val is = items(importDecl())
    val ps = items(preamble())
    val rs = items(reactor())
    // Upstream Model: `(reactors+=Reactor)+`; parsing one more gives the error.
    if rs.isEmpty then
      val _ = trivia()
      val _ = reactor()
    val tc = trivia()
    if i < n then fail("end of input", i)
    Model(t, is, ps, rs, tc)

private object Grammar:
  val bools: Set[String] = Set("true", "True", "false", "False")

  def isPathChar(c: Char): Boolean =
    c.isLetterOrDigit && c < 128 || "_.-/\\".contains(c)
