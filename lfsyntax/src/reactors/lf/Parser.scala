package reactors.lf

import cats.parse.{Caret, LocationMap, Parser as P, Parser0 as P0}

/** A parse failure: 1-based line and column, message and the offending source line. */
final case class ParseError(line: Int, column: Int, message: String, lineText: String):
  def show: String = s"$line:$column: $message\n$lineText\n${" " * (column - 1)}^"

/** Lingua Franca parser (cats-parse), after `LinguaFranca.xtext`.
  *
  * Every token skips leading whitespace and comments. Comments directly before a top-level element
  * or a reactor/mode member are kept as its `comments`; other comments are dropped.
  */
object Parser:

  def parse(text: String): Either[ParseError, Model] =
    Grammar.model.parseAll(text).left.map(toError(text, _))

  private def toError(text: String, e: P.Error): ParseError =
    val lm = LocationMap(text)
    // Tokens skip leading whitespace softly, so failures point before it; point at the token.
    val offset = text.indexWhere(c => !c.isWhitespace, e.failedAtOffset) match
      case -1 => text.length
      case i  => i
    val (line, col) = lm.toLineCol(offset).getOrElse((0, 0))
    val lineText = lm.getLine(line).getOrElse("")
    val expected = e.expected.toList.flatMap(describe).distinct.sorted
    val message =
      if expected.isEmpty then "syntax error"
      else s"expected ${expected.take(16).mkString(", ")}"
    ParseError(line + 1, col + 1, message, lineText)

  private def describe(x: P.Expectation): List[String] =
    import P.Expectation.*
    x match
      case OneOfStr(_, strs) => strs.map(s => s"'$s'")
      case InRange(_, l, u)  =>
        (l to u).toList.map {
          case c if c.isLetter || c == '_' => "identifier"
          case c if c.isDigit              => "digit"
          case c                           => s"'$c'"
        }
      case EndOfString(_, _)   => List("end of input")
      case FailWith(_, m)      => List(m)
      case WithContext(ctx, _) => List(ctx)
      case _                   => Nil

private object Grammar:
  type MemberK = (List[Comment], Pos) => Member

  val keywords: Set[String] = Set(
    "target",
    "import",
    "main",
    "realtime",
    "reactor",
    "state",
    "time",
    "mutable",
    "input",
    "output",
    "timer",
    "action",
    "reaction",
    "startup",
    "shutdown",
    "after",
    "deadline",
    "mutation",
    "preamble",
    "new",
    "federated",
    "at",
    "as",
    "from",
    "widthof",
    "const",
    "method",
    "interleaved",
    "mode",
    "initial",
    "reset",
    "history",
    "watchdog",
    "extends",
    "forever",
    "never",
    "tardy",
    "logical",
    "physical",
    "private",
    "public",
    "STP",
    "STAA",
    "serializer",
    "true",
    "True",
    "false",
    "False"
  )

  // ------------------------------------------------------------ lexical

  private val idStart = P.charWhere(c => c.isLetter && c < 128 || c == '_')
  private val idChar = P.charWhere(c => c.isLetterOrDigit && c < 128 || c == '_')
  val identRaw: P[String] = (idStart ~ idChar.rep0).string
  val digits: P[String] = P.charsWhile(_.isDigit)

  private val notNewline: Char => Boolean = c => c != '\n' && c != '\r'
  val lineComment: P[String] =
    ((P.string("//") | P.char('#')) ~ P.charsWhile0(notNewline)).string
  private def delimited(open: String, close: String): P[String] =
    (P.string(open) ~ P.until0(P.string(close)) ~ P.string(close)).string.backtrack
  val blockComment: P[String] = delimited("/*", "*/")
  val pyComment: P[String] = delimited("'''", "'''")
  val comment: P[String] = lineComment | blockComment | pyComment

  private val ws: P[Unit] = P.charsWhile(c => c == ' ' || c == '\t' || c == '\r' || c == '\n').void
  val sp: P0[Unit] = (ws | comment.void).rep0.void

  /** Whitespace and comments, keeping the comments. */
  val trivia: P0[List[Comment]] =
    (ws.as(None) | comment.map(c => Some(Comment(c.trim)))).rep0.map(_.flatten)

  def tok[A](p: P[A]): P[A] = sp.soft.with1 *> p
  def sym(s: String): P[Unit] = tok(P.string(s))
  def kw(k: String): P[Unit] = tok(identRaw.filter(_ == k).backtrack).void.withContext(s"'$k'")
  val ident: P[String] =
    tok(identRaw.filter(s => !keywords(s)).backtrack).withContext("identifier")
  val lbrace: P[Unit] = tok((P.char('{') <* P.not(P.char('='))).backtrack)
  val rbrace: P[Unit] = sym("}")
  val comma: P[Unit] = sym(",")
  val semi: P[Unit] = sym(";")

  private def toPos(c: Caret): Pos = Pos(c.line + 1, c.col + 1)
  val pos: P0[Pos] = P.caret.map(toPos)

  /** Position of the first token of `p`, after skipping whitespace. */
  def withPos[A](p: P[A]): P[(Pos, A)] = sp.soft.with1 *> (pos.with1 ~ p)

  def sepBy1[A](p: P[A], sep: P[Unit]): P[List[A]] =
    (p ~ (sep.soft *> p).rep0).map(_ :: _)
  def sepBy0[A](p: P[A], sep: P[Unit]): P0[List[A]] = sepBy1(p, sep).?.map(_.getOrElse(Nil))
  def parens[A](p: P0[A]): P[A] = sym("(") *> p <* sym(")")

  // ------------------------------------------------------------ literals

  private def quoted(q: Char): P[String] =
    val bad = s"\\$q\t\r\n"
    (P.char(q) ~ ((P.char('\\') ~ P.anyChar).void | P.charWhere(c => !bad.contains(c)).void).rep0 ~
      P.char(q)).string
  val tripleString: P[String] = delimited("\"\"\"", "\"\"\"")
  val stringRaw: P[String] = tripleString | quoted('"').backtrack
  val charRaw: P[String] =
    (P.char('\'') ~ ((P
      .char('\\') ~ P.anyChar).void | P.charWhere(c => !"\\'\t\r\n".contains(c)).void) ~
      P.char('\'')).string.backtrack
  val floatRaw: P[String] =
    ((P.char('-').? ~ P.charsWhile0(_.isDigit)).with1 ~ P.char('.') ~ digits ~
      (P.charIn('e', 'E') ~ P.charIn('+', '-').? ~ digits).?).string.backtrack
  val intRaw: P[String] = (P.char('-').?.with1 ~ digits).string.backtrack
  private val boolRaw: P[String] =
    identRaw.filter(Set("true", "True", "false", "False")).backtrack

  /** After `INT ID`, these mean the ID starts the next member (`s = new ...`, `s.x -> ...`). */
  private val notUnitFollower: P0[Unit] =
    P.not(sp.with1 *> (P.char('=') | P.char('.') | P.string("->") | P.string("~>")))

  val time: P[Time] = tok(
    (digits ~ tok(identRaw.filter(s => !keywords(s))) <* notUnitFollower).backtrack.map((v, u) =>
      Time.Interval(v.toLong, u)
    ) |
      kw("forever").as(Time.Forever) | kw("never").as(Time.Never)
  )

  /** Literal, but not a time; `time` must be tried after `float` and before `int`. */
  val literalNoNumber: P[Literal] = tok(
    stringRaw.map(Literal.Str(_)) | charRaw.map(Literal.Char(_)) | boolRaw.map(Literal.Bool(_))
  )
  val float: P[Literal] = tok(floatRaw).map(Literal.Float(_))
  val int: P[Literal] = tok(intRaw).map(s => Literal.Int(BigInt(s)))
  val literal: P[Literal] = float | int | literalNoNumber
  val literalOrTime: P[Literal | Time] =
    P.oneOf[Literal | Time](List(float, time, int, literalNoNumber))

  // ------------------------------------------------------------ code

  /** Target code body, tokenized like the Xtext lexer: strings, character literals and comments may
    * contain `=}`; the body ends at the first other `=}`.
    */
  private val bodyChunk: P[Unit] = P.oneOf(
    List(
      lineComment.void,
      blockComment.void,
      pyComment.void,
      stringRaw.void,
      charRaw.void,
      (P.string("R\"") ~ P.until0(P.char('"')) ~ P.char('"')).backtrack.void,
      identRaw.void,
      (P.not(P.string("=}")).with1 *> P.anyChar).void
    )
  )
  val codeBody: P0[String] = bodyChunk.rep0.string
  val code: P[Code] =
    tok(P.string("{=") *> codeBody <* P.string("=}")).map(Code(_)).withContext("'{='")

  // ------------------------------------------------------------ expressions and types

  val expr: P[Expr] = P.recursive[Expr] { e =>
    def list(open: P[Unit], close: String): P[List[Expr]] =
      open *> sepBy0(e, comma) <* comma.? <* sym(close)
    P.oneOf(
      List(
        float.map(Expr.Lit(_)),
        time.map(Expr.TimeExpr(_)),
        int.map(Expr.Lit(_)),
        literalNoNumber.map(Expr.Lit(_)),
        code.map(Expr.CodeExpr(_)),
        list(lbrace, "}").map(Expr.Braced(_)),
        list(sym("["), "]").map(Expr.Bracket(_)),
        list(sym("("), ")").map(Expr.Paren(_)),
        ident.map(Expr.ParamRef(_))
      )
    )
  }

  private val dottedName: P[String] =
    tok(
      (identRaw.filter(s => !keywords(s)) ~
        ((P.string("::") | P.char('.')).soft ~ identRaw).rep0).string.backtrack
    )

  val arraySpec: P[ArraySpec] =
    sym("[") *> (sym("]").as(Option.empty[Int]) | (tok(digits).map(n => Some(n.toInt)) <* sym("]")))
      .map(ArraySpec(_))

  val tpe: P[Type] = P.recursive[Type] { t =>
    kw("time").as(Type.TimeType) |
      code.map(Type.CodeType(_)) |
      (dottedName ~ (sym("<") *> sepBy1(t, comma) <* sym(">")).? ~ sym("*").rep0 ~ arraySpec.?)
        .map { case (((n, args), stars), arr) =>
          Type.Named(n, args.getOrElse(Nil), stars.size, arr)
        }
  }

  val initializer: P[Initializer] =
    def list(open: P[Unit], close: String): P[List[Expr]] =
      open *> sepBy0(expr, comma) <* comma.? <* sym(close)
    (sym("=") *> expr).map(Initializer.Assign(_)) |
      list(lbrace, "}").map(Initializer.Braced(_)) |
      list(sym("("), ")").map(Initializer.Paren(_))

  // ------------------------------------------------------------ references

  private val varRefCore: P[(Option[String], String)] =
    (ident ~ (sym(".") *> ident).?).map {
      case (c, Some(v)) => (Some(c), v)
      case (v, None)    => (None, v)
    }

  val varRef: P[VarRef] =
    (withPos(
      (kw("interleaved") *> parens(varRefCore)).map((_, true)) | varRefCore.map((_, false))
    ) ~ (kw("as") *> ident).?).map { case ((p, ((c, v), il)), alias) =>
      VarRef(c, v, il, alias)(p)
    }

  val trigger: P[Trigger] =
    kw("startup").as(Trigger.Startup) | kw("shutdown").as(Trigger.Shutdown) |
      kw("reset").as(Trigger.Reset) | varRef.map(Trigger.Ref(_))

  val effect: P[Effect] =
    ((kw("reset").as(TransitionKind.Reset) | kw("history").as(TransitionKind.History)) ~
      parens(ident)).map(Effect.Transition(_, _)) | varRef.map(Effect.Ref(_))

  val widthSpec: P[WidthSpec] =
    val term: P[WidthTerm] =
      tok(digits).map(n => WidthTerm.Width(n.toInt)) |
        (kw("widthof") *> parens(varRef)).map(WidthTerm.WidthOf(_)) |
        code.map(WidthTerm.CodeTerm(_)) |
        ident.map(WidthTerm.Param(_))
    sym("[") *> (sym("]").as(WidthSpec.Variable) |
      (sepBy1(term, sym("+")) <* sym("]")).map(WidthSpec.Terms(_)))

  /** Host after `at`, verbatim (`user@host:port`, `10.0.0.1`, `[::1]:80`). */
  val host: P[String] =
    tok(P.charsWhile(c => c.isLetterOrDigit && c < 128 || "._-@:%[]".contains(c)))

  // ------------------------------------------------------------ attributes, parameters

  val attribute: P[Attribute] =
    val param: P[AttrParam] =
      (ident.soft ~ (sym("=") *> literalOrTime)).map((n, v) => AttrParam(Some(n), Some(v))) |
        literalOrTime.map(v => AttrParam(None, Some(v))) |
        ident.map(n => AttrParam(Some(n), None))
    (sym("@") *> tok(identRaw) ~ parens(sepBy0(param, comma) <* comma.?).?).map((n, ps) =>
      Attribute(n, ps.getOrElse(Nil))
    )
  val attributes: P0[List[Attribute]] = attribute.rep0

  val parameter: P[Parameter] =
    (attributes.with1 ~ ident ~ (sym(":") *> tpe).? ~ initializer.?).map { case (((as, n), t), i) =>
      Parameter(as, n, t, i)
    }

  // ------------------------------------------------------------ members

  val preamble: P[(List[Comment], Pos) => Preamble] =
    ((kw("private").as(Visibility.Private) | kw("public").as(Visibility.Public)).?.with1 ~
      (kw("preamble") *> code)).map((v, c) => (cs, p) => Preamble(v, c, cs)(p))

  val method: P[MemberK] =
    val arg = (ident ~ (sym(":") *> tpe).?).map(MethodArg(_, _))
    (kw("const").?.with1 ~ (kw("method") *> ident) ~ parens(sepBy0(arg, comma)) ~
      (sym(":") *> tpe).? ~ code).map { case ((((c, n), as), r), b) =>
      (cs, p) => Method(c.isDefined, n, as, r, b, cs)(p)
    }

  type AttrMemberK = List[Attribute] => MemberK

  val stateVar: P[AttrMemberK] =
    (kw("reset").?.with1 ~ (kw("state") *> ident) ~ (sym(":") *> tpe).? ~ initializer.?).map {
      case (((r, n), t), i) => as => (cs, p) => StateVar(as, r.isDefined, n, t, i, cs)(p)
    }

  val input: P[AttrMemberK] =
    (kw("mutable").?.with1 ~ (kw("input") *> widthSpec.?) ~ ident ~ (sym(":") *> tpe).?).map {
      case (((m, w), n), t) => as => (cs, p) => Input(as, m.isDefined, w, n, t, cs)(p)
    }

  val output: P[AttrMemberK] =
    ((kw("output") *> widthSpec.?) ~ ident ~ (sym(":") *> tpe).?).map { case ((w, n), t) =>
      as => (cs, p) => Output(as, w, n, t, cs)(p)
    }

  val timer: P[AttrMemberK] =
    ((kw("timer") *> ident) ~ parens(expr ~ (comma *> expr).?).?).map {
      (n, args) => as => (cs, p) => Timer(as, n, args.map(_._1), args.flatMap(_._2), cs)(p)
    }

  val action: P[AttrMemberK] =
    val origin = kw("logical").as(ActionOrigin.Logical) | kw("physical").as(ActionOrigin.Physical)
    val args = parens(expr ~ (comma *> expr ~ (comma *> tok(stringRaw)).?).?)
    (origin.?.with1 ~ (kw("action") *> ident) ~ args.? ~ (sym(":") *> tpe).?).map {
      case (((o, n), a), t) =>
        as =>
          (cs, p) =>
            val minDelay = a.map(_._1)
            val minSpacing = a.flatMap(_._2).map(_._1)
            val policy = a.flatMap(_._2).flatMap(_._2)
            Action(as, o, n, minDelay, minSpacing, policy, t, cs)(p)
    }

  private val effects: P0[List[Effect]] =
    (sym("->") *> sepBy1(effect, comma)).?.map(_.getOrElse(Nil))

  val watchdog: P[AttrMemberK] =
    ((kw("watchdog") *> ident) ~ parens(expr) ~ effects ~ code).map { case (((n, t), es), c) =>
      as => (cs, p) => Watchdog(as, n, t, es, c, cs)(p)
    }

  val lateness: P[Lateness] =
    ((kw("STP").as(false) | kw("STAA").as(true)) ~ parens(expr) ~ code).map { case ((s, v), c) =>
      Lateness.Stp(s, v, c)
    } | (kw("tardy") *> code.?).map(Lateness.Tardy(_))

  val deadline: P[Deadline] = ((kw("deadline") *> parens(expr)) ~ code.?).map(Deadline(_, _))

  val reaction: P[AttrMemberK] =
    ((kw("reaction").as(false) | kw("mutation").as(true)) ~ ident.? ~
      parens(sepBy0(trigger, comma)) ~ sepBy0(varRef, comma) ~ effects ~ code.? ~ lateness.? ~
      deadline.?).map { case (((((((m, n), ts), ss), es), c), l), d) =>
      as => (cs, p) => Reaction(as, m, n, ts, ss, es, c, l, d, cs)(p)
    }

  val instantiation: P[AttrMemberK] =
    val assignment = (ident ~ initializer).map(Assignment(_, _))
    ((ident.soft <* (sym("=") ~ kw("new"))) ~ widthSpec.? ~ ident ~
      (sym("<") *> sepBy1(tpe, comma) <* sym(">")).? ~ parens(sepBy0(assignment, comma)) ~
      (kw("at") *> host <* semi).?).map { case (((((n, w), c), ta), args), h) =>
      as => (cs, p) => Instantiation(as, n, w, c, ta.getOrElse(Nil), args, h, cs)(p)
    }

  val connection: P[AttrMemberK] =
    val left =
      (parens(sepBy1(varRef, comma)) ~ sym("+").?).map((l, it) => (l, it.isDefined)) |
        sepBy1(varRef, comma).map((_, false))
    (left ~ (sym("->").as(false) | sym("~>").as(true)) ~ sepBy1(varRef, comma) ~
      (kw("after") *> expr).? ~ (kw("serializer") *> tok(stringRaw)).?).map {
      case (((((l, it), ph), r), d), s) =>
        as => (cs, p) => Connection(as, l, it, ph, r, d, s, cs)(p)
    }

  private def attributed(alts: List[P[AttrMemberK]]): P[MemberK] =
    (attributes.with1 ~ P.oneOf(alts)).map((as, k) => k(as))

  /** A comment after an element on the same line. */
  private val sameLineComment: P0[Option[Comment]] =
    (P.charsWhile0(c => c == ' ' || c == '\t').with1 *> comment).backtrack
      .map(c => Comment(c.trim, trailing = true))
      .?

  /** Element with its leading comments, position and same-line trailing comment. */
  private def element[A](p: P[(List[Comment], Pos) => A]): P[A] =
    ((trivia ~ pos).soft.with1 ~ (p <* semi.?) ~ sameLineComment).map { case (((cs, ps), k), t) =>
      k(cs ++ t, ps)
    }

  private def items[A](p: P[(List[Comment], Pos) => A]): P0[List[A]] = element(p).rep0

  /** `{ members }`, returning members and trailing comments. */
  private def body(member: P[MemberK]): P[(List[Member], List[Comment])] =
    lbrace *> (items(member) ~ trivia) <* rbrace

  private val modeMember: P[MemberK] =
    attributed(List(stateVar, timer, action, watchdog, reaction, instantiation, connection))

  val mode: P[MemberK] =
    (kw("initial").?.with1 ~ (kw("mode") *> ident.?) ~ body(modeMember)).map {
      case ((i, n), (ms, tc)) => (cs, p) => Mode(i.isDefined, n, ms, cs, tc)(p)
    }

  val member: P[MemberK] =
    preamble | method | mode |
      attributed(
        List(
          stateVar,
          input,
          output,
          timer,
          action,
          watchdog,
          reaction,
          instantiation,
          connection
        )
      )

  // ------------------------------------------------------------ top level

  val reactor: P[(List[Comment], Pos) => Reactor] =
    val kind = kw("main").as(ReactorKind.Main) | kw("federated").as(ReactorKind.Federated)
    val modifiers: P0[(ReactorKind, Boolean)] =
      ((kind ~ kw("realtime").?).map((k, r) => (k, r.isDefined)) |
        (kw("realtime") *> kind.?).map(k => (k.getOrElse(ReactorKind.Plain), true))).?.map(
        _.getOrElse((ReactorKind.Plain, false))
      )
    val typeParam: P[TypeParam] =
      code.map(TypeParam.CodeParam(_)) | ident.rep.map(ids => TypeParam.Ids(ids.toList))
    (attributes.with1 ~ (modifiers.with1 <* kw("reactor")) ~ ident.? ~
      (sym("<") *> sepBy1(typeParam, comma) <* sym(">")).? ~
      parens(sepBy1(parameter, comma)).? ~ (kw("at") *> host).? ~
      (kw("extends") *> sepBy1(ident, comma)).? ~ body(member)).map {
      case (((((((as, (k, rt)), n), tps), ps), h), ext), (ms, tc)) =>
        (cs, p) =>
          Reactor(
            as,
            k,
            rt,
            n,
            tps.getOrElse(Nil),
            ps.getOrElse(Nil),
            h,
            ext.getOrElse(Nil),
            ms,
            cs,
            tc
          )(p)
    }

  val keyValues: P[KeyValues] = P.recursive[KeyValues] { kvs =>
    val pathChar: Char => Boolean = c => c.isLetterOrDigit && c < 128 || "_.-/\\".contains(c)
    val path = tok((P.charWhere(pathChar) | P.string(":\\")).rep.string)
    val element: P[Element] = P.recursive[Element] { el =>
      P.oneOf(
        List(
          kvs.map(Element.Pairs(_)),
          (sym("[") *> sepBy0(el, comma) <* comma.? <* sym("]")).map(Element.Array(_)),
          float.map(Element.Lit(_)),
          time.map(Element.TimeValue(_)),
          int.map(Element.Lit(_)),
          literalNoNumber.map(Element.Lit(_)),
          path.map(Element.Path(_))
        )
      )
    }
    val kebab = (identRaw ~ (P.char('-') ~ identRaw).rep0).string
    val pair = ((tok(kebab) | tok(stringRaw)) ~ (sym(":") *> element)).map(KeyValue(_, _))
    (lbrace *> sepBy0(pair, comma) <* comma.? <* rbrace).map(KeyValues(_))
  }

  val target: P[(List[Comment], Pos) => TargetDecl] =
    ((kw("target") *> ident) ~ keyValues.?).map((n, c) => (cs, p) => TargetDecl(n, c, cs)(p))

  val importDecl: P[(List[Comment], Pos) => Import] =
    val imported = (ident ~ (kw("as") *> ident).?).map(ImportedReactor(_, _))
    val source =
      tok(stringRaw).map(s => ImportSource.File(s.substring(1, s.length - 1))) |
        (sym("<") *> tok(P.charsWhile(c => c != '>' && !c.isWhitespace)) <* sym(">"))
          .map(ImportSource.Package(_))
    ((kw("import") *> sepBy1(imported, comma)) ~ (kw("from") *> source)).map((rs, s) =>
      (cs, p) => Import(rs, s, cs)(p)
    )

  val model: P0[Model] =
    (element(target).? ~ items(importDecl) ~ items(preamble) ~ items(reactor) ~ trivia <* P.end)
      .map { case ((((t, is), ps), rs), tc) => Model(t, is, ps, rs, tc) }
