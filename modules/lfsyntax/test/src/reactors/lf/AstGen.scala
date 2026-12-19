package reactors.lf

import org.scalacheck.{Gen, Shrink}

/** ScalaCheck generators for the LF AST. They produce ASTs that LF source can express: shapes the
  * parser cannot produce (for example an action policy without a min spacing) are not generated.
  */
object AstGen:

  // ------------------------------------------------------------ lexical

  private val words =
    List("x", "y", "foo", "bar", "count", "out", "in", "Sensor", "c", "_tmp", "v2", "ms", "sec")

  val ident: Gen[String] = Gen
    .frequency(
      4 -> Gen.oneOf(words),
      1 -> (for
        h <- Gen.oneOf(('a' to 'z') ++ ('A' to 'Z') :+ '_')
        t <- Gen.listOfN(4, Gen.oneOf(('a' to 'z') ++ ('0' to '9') :+ '_'))
      yield (h :: t).mkString)
    )
    .filter(s => !LfParser.keywords(s))

  private def smallList[A](g: Gen[A], max: Int = 3): Gen[List[A]] =
    Gen.choose(0, max).flatMap(Gen.listOfN(_, g))
  private def nonEmpty[A](g: Gen[A], max: Int = 3): Gen[List[A]] =
    Gen.choose(1, max).flatMap(Gen.listOfN(_, g))

  private val word: Gen[String] = Gen.oneOf("alpha", "beta", "x1", "TODO", "a-b", "42", "é?")

  /** Comment text is trimmed by the parser, so none is generated with outer blanks. */
  val comment: Gen[Comment] = for
    ws <- nonEmpty(word)
    t = ws.mkString(" ")
    text <- Gen.oneOf(s"// $t", s"# $t", s"/* $t */", s"''' $t '''", s"/* $t\n   $t */")
  yield Comment(text)

  val trailingComment: Gen[Comment] =
    comment.map(c => c.copy(trailing = true))

  /** Leading comments, then at most one same-line comment (the parser's order). */
  val comments: Gen[List[Comment]] = Gen.frequency(
    5 -> Gen.const(Nil),
    1 -> (for
      l <- smallList(comment, 2)
      t <- Gen.option(trailingComment)
    yield l ++ t)
  )

  val blockComments: Gen[List[Comment]] =
    Gen.frequency(4 -> Gen.const(Nil), 1 -> nonEmpty(comment, 2))

  // ------------------------------------------------------------ code

  private val codeToken: Gen[String] = Gen.oneOf(
    Gen.oneOf(words),
    Gen.oneOf("=", "==", "+", "-", "*", "(", ")", "{", "}", ";", ".", ",", "<", ">", "[", "]"),
    Gen.choose(0, 999).map(_.toString),
    // `=}` inside strings, characters and block comments does not end a body.
    Gen.oneOf("\"a =} b\"", "'}'", "/* =} */", "\"\"", "R\"(x)\"")
  )

  private val codeLine: Gen[String] = for
    indent <- Gen.choose(0, 3)
    ts <- nonEmpty(codeToken, 5)
    cmt <- Gen.frequency(6 -> Gen.const(""), 1 -> Gen.const(" // note"))
  yield "  " * indent + ts.mkString(" ") + cmt

  /** Tokens are joined by blanks, so `=}` appears only inside strings and comments. */
  val code: Gen[Code] = Gen.frequency(
    1 -> Gen.const(Code("")),
    4 -> codeLine.map(l => Code(s" ${l.trim} ")),
    3 -> nonEmpty(Gen.frequency(5 -> codeLine, 1 -> Gen.const("")), 4).map(ls =>
      Code(ls.mkString("\n", "\n", "\n"))
    )
  )

  // ------------------------------------------------------------ literals, time

  private val strChar: Gen[String] =
    Gen.frequency(
      8 -> Gen.alphaNumChar.map(_.toString),
      1 -> Gen.const(" "),
      1 -> Gen.oneOf("\\n", "\\\"", "\\\\", "é", "=}")
    )

  val literal: Gen[Literal] = Gen.oneOf(
    smallList(strChar, 6).map(cs => Literal.Str("\"" + cs.mkString + "\"")),
    smallList(Gen.alphaNumChar, 6).map(cs => Literal.Str("\"\"\"" + cs.mkString + "\"\"\"")),
    Gen
      .oneOf(Gen.alphaNumChar.map(_.toString), Gen.oneOf("\\n", "\\'", "\\\\"))
      .map(c => Literal.Char(s"'$c'")),
    Gen
      .oneOf(
        Gen.choose(-1000L, 1000L).map(BigInt(_)),
        Gen.choose(Long.MinValue, Long.MaxValue).map(BigInt(_) * 1000)
      )
      .map(Literal.Int(_)),
    for
      neg <- Gen.oneOf("", "-")
      a <- Gen.oneOf("", "0", "12")
      b <- Gen.oneOf("5", "25", "0")
      e <- Gen.oneOf("", "e3", "E-2", "e+10")
    yield Literal.Float(s"$neg$a.$b$e"),
    Gen.oneOf("true", "True", "false", "False").map(Literal.Bool(_))
  )

  private val unit: Gen[String] = Gen.frequency(
    5 -> Gen.oneOf("ns", "us", "ms", "msec", "s", "sec", "min", "h", "d", "weeks"),
    1 -> ident
  )

  val time: Gen[Time] = Gen.frequency(
    8 -> (for v <- Gen.choose(0L, 1000000000000L); u <- unit yield Time.Interval(v, u)),
    1 -> Gen.const(Time.Forever),
    1 -> Gen.const(Time.Never)
  )

  // ------------------------------------------------------------ expressions, types

  def expr(depth: Int): Gen[Expr] =
    val leaf = Gen.frequency(
      3 -> literal.map(Expr.Lit(_)),
      3 -> time.map(Expr.TimeExpr(_)),
      2 -> ident.map(Expr.ParamRef(_)),
      1 -> code.map(Expr.CodeExpr(_))
    )
    if depth <= 0 then leaf
    else
      val items = smallList(expr(depth - 1), 3)
      Gen.frequency(
        6 -> leaf,
        1 -> items.map(Expr.Braced(_)),
        1 -> items.map(Expr.Bracket(_)),
        1 -> items.map(Expr.Paren(_))
      )

  val anExpr: Gen[Expr] = expr(2)

  /** A long list, to exercise wrapping. */
  val longExpr: Gen[Expr] =
    Gen.listOfN(30, Gen.choose(0, 99999).map(n => Expr.Lit(Literal.Int(n)))).map(Expr.Braced(_))

  val initializer: Gen[Initializer] = Gen.frequency(
    4 -> anExpr.map(Initializer.Assign(_)),
    1 -> longExpr.map(Initializer.Assign(_)),
    1 -> smallList(anExpr).map(Initializer.Braced(_)),
    1 -> smallList(anExpr).map(Initializer.Paren(_))
  )

  private val dotted: Gen[String] = for
    h <- ident
    t <- smallList(Gen.zip(Gen.oneOf(".", "::"), ident), 2)
  yield h + t.map(_ + _).mkString

  def tpe(depth: Int): Gen[Type] =
    val named = for
      n <- dotted
      args <- if depth <= 0 then Gen.const(Nil) else smallList(tpe(depth - 1), 2)
      stars <- Gen.frequency(4 -> Gen.const(0), 1 -> Gen.choose(1, 2))
      arr <- Gen.frequency(
        4 -> Gen.const(None),
        1 -> Gen.option(Gen.choose(0, 9)).map(l => Some(ArraySpec(l)))
      )
    yield Type.Named(n, args, stars, arr)
    Gen.frequency(1 -> Gen.const(Type.TimeType), 6 -> named, 1 -> code.map(Type.CodeType(_)))

  val aType: Gen[Type] = tpe(1)

  // ------------------------------------------------------------ references

  val varRef: Gen[VarRef] = for
    c <- Gen.option(ident)
    v <- ident
    il <- Gen.frequency(5 -> false, 1 -> true)
    alias <- Gen.frequency(5 -> Gen.const(None), 1 -> ident.map(Some(_)))
  yield VarRef(c, v, il, alias)()

  val widthSpec: Gen[WidthSpec] = Gen.frequency(
    1 -> Gen.const(WidthSpec.Variable),
    3 -> nonEmpty(
      Gen.oneOf(
        Gen.choose(0, 64).map(WidthTerm.Width(_)),
        ident.map(WidthTerm.Param(_)),
        varRef.map(WidthTerm.WidthOf(_)),
        code.map(WidthTerm.CodeTerm(_))
      )
    ).map(WidthSpec.Terms(_))
  )

  private val hostGen: Gen[String] =
    Gen.oneOf("localhost", "10.0.0.1", "user@host:1234", "[::1]:80", "a-b.example.com")

  // ------------------------------------------------------------ attributes, parameters

  val attribute: Gen[Attribute] = for
    n <- Gen.oneOf(Gen.oneOf("label", "icon", "sparse", "enclave"), ident)
    ps <- smallList(
      Gen.oneOf(
        Gen
          .zip(ident, Gen.oneOf[Literal | Time](literal, time))
          .map((n, v) => AttrParam(Some(n), Some(v))),
        Gen.oneOf[Literal | Time](literal, time).map(v => AttrParam(None, Some(v))),
        ident.map(n => AttrParam(Some(n), None))
      ),
      2
    )
  yield Attribute(n, ps)

  val attributes: Gen[List[Attribute]] =
    Gen.frequency(5 -> Gen.const(Nil), 1 -> nonEmpty(attribute, 2))

  val parameter: Gen[Parameter] = for
    as <- attributes
    n <- ident
    t <- Gen.option(aType)
    i <- Gen.option(initializer)
  yield Parameter(as, n, t, i)

  // ------------------------------------------------------------ members

  val preamble: Gen[Preamble] = for
    v <- Gen.option(Gen.oneOf(Visibility.Private, Visibility.Public))
    c <- code
    cs <- comments
  yield Preamble(v, c, cs)()

  val stateVar: Gen[StateVar] = for
    as <- attributes
    r <- Gen.frequency(4 -> false, 1 -> true)
    n <- ident
    t <- Gen.option(aType)
    i <- Gen.option(initializer)
    cs <- comments
  yield StateVar(as, r, n, t, i, cs)()

  val method: Gen[Method] = for
    c <- Gen.oneOf(false, true)
    n <- ident
    args <- smallList(Gen.zip(ident, Gen.option(aType)).map(MethodArg(_, _)))
    r <- Gen.option(aType)
    b <- code
    cs <- comments
  yield Method(c, n, args, r, b, cs)()

  val input: Gen[Input] = for
    as <- attributes
    m <- Gen.frequency(4 -> false, 1 -> true)
    w <- Gen.frequency(3 -> Gen.const(None), 1 -> widthSpec.map(Some(_)))
    n <- ident
    t <- Gen.option(aType)
    cs <- comments
  yield Input(as, m, w, n, t, cs)()

  val output: Gen[Output] = for
    as <- attributes
    w <- Gen.frequency(3 -> Gen.const(None), 1 -> widthSpec.map(Some(_)))
    n <- ident
    t <- Gen.option(aType)
    cs <- comments
  yield Output(as, w, n, t, cs)()

  /** `period` needs `offset`: the grammar is `timer t(offset, period)`. */
  val timer: Gen[Timer] = for
    as <- attributes
    n <- ident
    args <- Gen.oneOf(
      Gen.const((None, None)),
      anExpr.map(o => (Some(o), None)),
      Gen.zip(anExpr, anExpr).map((o, p) => (Some(o), Some(p)))
    )
    cs <- comments
  yield Timer(as, n, args._1, args._2, cs)()

  /** Positional arguments: min spacing needs min delay, policy needs min spacing. */
  val action: Gen[Action] = for
    as <- attributes
    o <- Gen.option(Gen.oneOf(ActionOrigin.Logical, ActionOrigin.Physical))
    n <- ident
    k <- Gen.choose(0, 3)
    d <- anExpr
    s <- anExpr
    p <- Gen.oneOf("\"defer\"", "\"drop\"", "\"replace\"", "\"update\"")
    t <- Gen.option(aType)
    cs <- comments
  yield Action(
    as,
    o,
    n,
    Option.when(k >= 1)(d),
    Option.when(k >= 2)(s),
    Option.when(k >= 3)(p),
    t,
    cs
  )()

  val effect: Gen[Effect] = Gen.frequency(
    4 -> varRef.map(Effect.Ref(_)),
    1 -> Gen
      .zip(Gen.oneOf(TransitionKind.Reset, TransitionKind.History), ident)
      .map(Effect.Transition(_, _))
  )

  val watchdog: Gen[Watchdog] = for
    as <- attributes
    n <- ident
    t <- anExpr
    es <- smallList(effect, 2)
    c <- code
    cs <- comments
  yield Watchdog(as, n, t, es, c, cs)()

  val instantiation: Gen[Instantiation] = for
    as <- attributes
    n <- ident
    w <- Gen.frequency(4 -> Gen.const(None), 1 -> widthSpec.map(Some(_)))
    cls <- ident
    targs <- Gen.frequency(4 -> Gen.const(Nil), 1 -> nonEmpty(aType, 2))
    args <- Gen.frequency(
      6 -> smallList(Gen.zip(ident, initializer).map(Assignment(_, _))),
      1 -> Gen.listOfN(8, Gen.zip(ident, initializer).map(Assignment(_, _)))
    )
    h <- Gen.frequency(5 -> Gen.const(None), 1 -> hostGen.map(Some(_)))
    cs <- comments
  yield Instantiation(as, n, w, cls, targs, args, h, cs)()

  val connection: Gen[Connection] = for
    as <- attributes
    l <- nonEmpty(varRef)
    it <- Gen.frequency(5 -> false, 1 -> true)
    ph <- Gen.frequency(5 -> false, 1 -> true)
    r <- nonEmpty(varRef)
    d <- Gen.frequency(3 -> Gen.const(None), 1 -> anExpr.map(Some(_)))
    s <- Gen.frequency(5 -> Gen.const(None), 1 -> Gen.const(Some("\"json\"")))
    cs <- comments
  yield Connection(as, l, it, ph, r, d, s, cs)()

  val trigger: Gen[Trigger] = Gen.frequency(
    1 -> Gen.oneOf(Trigger.Startup, Trigger.Shutdown, Trigger.Reset),
    4 -> varRef.map(Trigger.Ref(_))
  )

  val lateness: Gen[Lateness] = Gen.oneOf(
    Gen.zip(Gen.oneOf(false, true), anExpr, code).map(Lateness.Stp(_, _, _)),
    Gen.option(code).map(Lateness.Tardy(_))
  )

  val reaction: Gen[Reaction] = for
    as <- attributes
    m <- Gen.frequency(6 -> false, 1 -> true)
    n <- Gen.frequency(4 -> Gen.const(None), 1 -> ident.map(Some(_)))
    ts <- smallList(trigger)
    ss <- smallList(varRef, 2)
    es <- smallList(effect)
    c <- Gen.frequency(5 -> code.map(Some(_)), 1 -> Gen.const(None))
    l <- Gen.frequency(5 -> Gen.const(None), 1 -> lateness.map(Some(_)))
    d <- Gen.frequency(
      4 -> Gen.const(None),
      1 -> Gen.zip(anExpr, Gen.option(code)).map((e, c) => Some(Deadline(e, c)))
    )
    cs <- comments
  yield Reaction(as, m, n, ts, ss, es, c, l, d, cs)()

  /** Members allowed inside a mode (the grammar excludes ports, methods, preambles and modes). */
  val modeMember: Gen[Member] =
    Gen.oneOf(stateVar, timer, action, watchdog, reaction, instantiation, connection)

  val mode: Gen[Mode] = for
    i <- Gen.oneOf(false, true)
    n <- Gen.option(ident)
    ms <- smallList(modeMember, 4)
    cs <- comments
    tc <- blockComments
  yield Mode(i, n, ms, cs, tc)()

  val member: Gen[Member] = Gen.frequency(
    1 -> preamble,
    3 -> stateVar,
    1 -> method,
    3 -> input,
    3 -> output,
    2 -> timer,
    2 -> action,
    1 -> watchdog,
    3 -> instantiation,
    3 -> connection,
    4 -> reaction,
    1 -> mode
  )

  // ------------------------------------------------------------ top level

  val typeParam: Gen[TypeParam] = Gen.frequency(
    4 -> nonEmpty(ident, 2).map(TypeParam.Ids(_)),
    1 -> code.map(TypeParam.CodeParam(_))
  )

  val reactor: Gen[Reactor] = for
    as <- attributes
    k <- Gen.frequency(4 -> ReactorKind.Plain, 1 -> ReactorKind.Main, 1 -> ReactorKind.Federated)
    rt <- Gen.frequency(5 -> false, 1 -> true)
    n <- Gen.frequency(6 -> ident.map(Some(_)), 1 -> Gen.const(None))
    tps <- Gen.frequency(4 -> Gen.const(Nil), 1 -> nonEmpty(typeParam, 2))
    ps <- Gen.frequency(3 -> smallList(parameter), 1 -> Gen.listOfN(6, parameter))
    h <- Gen.frequency(5 -> Gen.const(None), 1 -> hostGen.map(Some(_)))
    ext <- Gen.frequency(5 -> Gen.const(Nil), 1 -> nonEmpty(ident, 2))
    ms <- smallList(member, 7)
    cs <- comments
    tc <- blockComments
  yield Reactor(as, k, rt, n, tps, ps, h, ext, ms, cs, tc)()

  private val kebab: Gen[String] = nonEmpty(Gen.oneOf("build", "type", "fast", "x", "logging"), 3)
    .map(_.mkString("-"))

  /** Paths start with a letter: a leading digit would read as a number. */
  private val path: Gen[String] = for
    h <- ident
    t <- smallList(Gen.zip(Gen.oneOf("/", ".", "-"), ident), 2)
  yield h + t.map(_ + _).mkString

  def element(depth: Int): Gen[Element] =
    val leaf = Gen.oneOf(
      literal.map(Element.Lit(_)),
      time.map(Element.TimeValue(_)),
      path.map(Element.Path(_))
    )
    if depth <= 0 then leaf
    else
      Gen.frequency(
        5 -> leaf,
        1 -> smallList(element(depth - 1)).map(Element.Array(_)),
        1 -> keyValues(depth - 1).map(Element.Pairs(_))
      )

  def keyValues(depth: Int): Gen[KeyValues] = smallList(
    Gen.zip(Gen.oneOf(kebab, ident.map(s => s"\"$s\"")), element(depth)).map(KeyValue(_, _)),
    4
  ).map(KeyValues(_))

  val target: Gen[TargetDecl] = for
    n <- Gen.oneOf("C", "Cpp", "Python", "Rust", "TypeScript", "Scala")
    c <- Gen.option(keyValues(2))
    cs <- comments
    as <- attributes
  yield TargetDecl(n, c, cs, as)()

  val importDecl: Gen[Import] = for
    rs <- nonEmpty(Gen.zip(ident, Gen.option(ident)).map(ImportedReactor(_, _)), 2)
    src <- Gen.oneOf(
      path.map(p => ImportSource.File(p + ".lf")),
      path.map(ImportSource.Package(_))
    )
    cs <- comments
    as <- attributes
  yield Import(rs, src, cs, as)()

  val model: Gen[Model] = for
    t <- Gen.frequency(5 -> target.map(Some(_)), 1 -> Gen.const(None))
    is <- smallList(importDecl, 2)
    ps <- smallList(preamble, 2)
    // Upstream Model: `(reactors+=Reactor)+`.
    r <- reactor
    rs <- smallList(reactor, 2)
    tc <- blockComments
  yield Model(t, is, ps, r :: rs, tc)

  // ------------------------------------------------------------ shrinking

  private def dropEach[A](as: List[A]): LazyList[List[A]] =
    LazyList.from(as.indices).map(i => as.patch(i, Nil, 1))

  private def shrinkMembers(ms: List[Member]): LazyList[List[Member]] =
    dropEach(ms) #::: LazyList.from(ms.indices).flatMap { i =>
      ms(i) match
        case m: Mode => shrinkMembers(m.members).map(s => ms.updated(i, m.copy(members = s)(m.pos)))
        case _       => LazyList.empty
    }

  private def shrinkReactor(r: Reactor): LazyList[Reactor] =
    shrinkMembers(r.members).map(ms => r.copy(members = ms)(r.pos)) #:::
      LazyList(
        r.copy(params = Nil)(r.pos),
        r.copy(attributes = Nil, comments = Nil, trailingComments = Nil)(r.pos)
      ).filter(_ != r)

  /** Drop top-level elements, reactors and members, one at a time. */
  given Shrink[Model] = Shrink.withLazyList { m =>
    LazyList(m.copy(target = None), m.copy(trailingComments = Nil)).filter(_ != m) #:::
      dropEach(m.imports).map(is => m.copy(imports = is)) #:::
      dropEach(m.preambles).map(ps => m.copy(preambles = ps)) #:::
      dropEach(m.reactors).filter(_.nonEmpty).map(rs => m.copy(reactors = rs)) #:::
      LazyList
        .from(m.reactors.indices)
        .flatMap(i =>
          shrinkReactor(m.reactors(i)).map(r => m.copy(reactors = m.reactors.updated(i, r)))
        )
  }
