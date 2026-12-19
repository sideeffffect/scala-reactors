package reactors

import scala.quoted.*

/** Name of the enclosing `val`, captured at compile time. */
@caps.assumeSafe
final case class ValName(value: String)

@caps.assumeSafe
object ValName:
  inline given ValName = ${ valNameImpl }

  private def valNameImpl(using Quotes): Expr[ValName] =
    import quotes.reflect.*
    def ok(s: Symbol): Boolean =
      (s.isValDef || s.isDefDef) && !s.flags.is(Flags.Synthetic) && !s.flags.is(Flags.Macro) &&
        !s.name.startsWith("$") && !s.name.startsWith("<") && !s.name.contains("$anon")
    def loop(s: Symbol): String =
      if s.isNoSymbol then report.errorAndAbort("no enclosing val: pass an explicit name")
      else if ok(s) then s.name.trim
      else loop(s.owner)
    val name = loop(Symbol.spliceOwner)
    '{ ValName(${ Expr(name) }) }

/** Short source form of a Scala type, for LF export. */
@caps.assumeSafe
final case class TypeName[T](value: String)

@caps.assumeSafe
object TypeName:
  inline given [T]: TypeName[T] = ${ typeNameImpl[T] }

  private def typeNameImpl[T: Type](using Quotes): Expr[TypeName[T]] =
    import quotes.reflect.*
    val t = TypeRepr.of[T].dealias
    // The printer fails on capture-checked types (`Ctx^`); fall back to the class name.
    val shown =
      try t.show(using Printer.TypeReprShortCode)
      catch case _: MatchError => t.typeSymbol.name
    '{ TypeName[T](${ Expr(shown) }) }

/** Source text of a code argument, captured at compile time. */
@caps.assumeSafe
object SourceText:
  inline def of[A](inline a: A): String = ${ sourceImpl('a) }

  /** As [[of]], for a by-value parameter `body` of an inline builder: `body` is bound to a proxy
    * `val` (`body$proxy1`) whose tree has the source; a context function is passed on as a closure
    * that applies the proxy. Builders take reaction bodies by value because capture checking skips
    * inline arguments inlined from another compilation unit.
    */
  inline def ofValue[A](inline a: A): String = ${ sourceImpl('a) }

  private def sourceImpl[A](a: Expr[A])(using Quotes): Expr[String] =
    import quotes.reflect.*
    // Proxy vals of inline arguments: bound in `Inlined` nodes, or reachable by `symbol.tree`.
    val bound = scala.collection.mutable.Map.empty[Symbol, Term]
    def proxyRhs(i: Ident): Option[Term] =
      if i.symbol.isValDef && i.symbol.name.contains("$proxy") then
        bound
          .get(i.symbol)
          .orElse(i.symbol.tree match
            case v: ValDef => v.rhs
            case _         => None)
      else None
    // The eta-expansion of a proxy: `(c) ?=> body$proxy1.apply(c)`.
    def applied(t: Term): Option[Term] = t match
      case Inlined(_, _, e)       => applied(e)
      case Apply(Select(q, _), _) => ident(q).flatMap(proxyRhs)
      case Apply(q, _)            => ident(q).flatMap(proxyRhs)
      case _                      => None
    def ident(t: Term): Option[Ident] = t match
      case Inlined(_, _, e) => ident(e)
      case Typed(e, _)      => ident(e)
      case i: Ident         => Some(i)
      case _                => None
    // Without braces the first line keeps its column: nested lines keep their relative indent.
    def src(t: Term): Option[String] =
      t.pos.sourceCode.filter(_.trim.nonEmpty).map { c =>
        if c.trim.startsWith("{") then c else "\n" + " " * t.pos.startColumn + c
      }
    // Context-function literals are synthetic closures: use the body of the closure.
    def find(t: Term): Option[String] = t match
      case Inlined(_, bs, e) =>
        bs.foreach { case v: ValDef => v.rhs.foreach(bound(v.symbol) = _); case _ => () }
        find(e)
      case Typed(e, _)                       => find(e)
      case i: Ident if proxyRhs(i).isDefined => proxyRhs(i).flatMap(find)
      case Block(List(d: DefDef), _: Closure) if d.rhs.exists(applied(_).isDefined) =>
        d.rhs.flatMap(applied).flatMap(find)
      case Block(List(d: DefDef), _: Closure) if d.rhs.isDefined =>
        src(t).orElse(d.rhs.flatMap(find))
      case _ => src(t)
    // Constants lose their position after inlining: print the tree instead.
    val text = find(a.asTerm).getOrElse(
      try a.asTerm.show(using Printer.TreeShortCode)
      catch case _: MatchError => "" // the printer fails on capture-checked types
    )
    Expr(if text.trim.startsWith("{") then Code.strip(text) else Code.dedent(text))

/** Helpers for captured code. */
@caps.assumeSafe
object Code:

  /** Removes outer braces and a common indentation. */
  def strip(src: String): String =
    val t = src.trim
    val inner =
      if t.startsWith("{") && t.endsWith("}") && balanced(t.substring(1, t.length - 1)) then
        t.substring(1, t.length - 1)
      else t
    dedent(inner)

  /** A first line that follows other text on its line (`{= x`) has no meaningful indentation; a
    * first line that starts its own line keeps its indentation relative to the others.
    */
  def dedent(src: String): String =
    val raw = src.split("\n", -1).toList
    val ownLine = raw.headOption.exists(_.trim.isEmpty)
    val lines = raw
      .dropWhile(_.trim.isEmpty)
      .reverse
      .dropWhile(_.trim.isEmpty)
      .reverse
    val (first, rest) =
      if ownLine then (Nil, lines) else (lines.headOption.map(_.trim).toList, lines.drop(1))
    val indent =
      rest.filter(_.trim.nonEmpty).map(_.takeWhile(_ == ' ').length).minOption.getOrElse(0)
    (first ++ rest.map(l => if l.trim.isEmpty then "" else l.drop(indent))).mkString("\n")

  private def balanced(s: String): Boolean =
    s.foldLeft(Option(0)) {
      case (Some(n), '{') => Some(n + 1)
      case (Some(n), '}') => if n == 0 then None else Some(n - 1)
      case (acc, _)       => acc
    } == Some(0)

/** Bank port selectors: `ws.inputs[Worker](_.in)`. The lambda type checks against the member class
  * (the field exists and is a port) and then disappears, so capture checking never sees it; the
  * expansion is `ws.inputsNamed[T]("Worker", "in")` with `T` the port's value type.
  */
@caps.assumeSafe
object BankSelect:
  def impl[R: Type](bank: Expr[Any], f: Expr[Any], input: Boolean)(using Quotes): Expr[Any] =
    PortSelect
      .impl[R](bank, f, input, if input then "inputsNamed" else "outputsNamed", withClass = true)

/** Federate port selectors: `s.out(_.out)` expands to `s.outNamed[T]("out")`. */
@caps.assumeSafe
object FederateSelect:
  def impl[R: Type](fed: Expr[Any], f: Expr[Any], input: Boolean)(using Quotes): Expr[Any] =
    PortSelect.impl[R](fed, f, input, if input then "inNamed" else "outNamed", withClass = false)

@caps.assumeSafe
private object PortSelect:
  def impl[R: Type](
      recv: Expr[Any],
      f: Expr[Any],
      input: Boolean,
      method: String,
      withClass: Boolean
  )(using
      Quotes
  ): Expr[Any] =
    import quotes.reflect.*
    def strip(t: Term): Term = t match
      case Inlined(_, _, e) => strip(e)
      case Block(Nil, e)    => strip(e)
      case Typed(e, _)      => strip(e)
      case _                => t
    def fail = report.errorAndAbort("select one port of the member, as in `_.in`")
    val (field, tpe) = strip(f.asTerm) match
      case Lambda(List(p), body) =>
        strip(body) match
          case s @ Select(id: Ident, name) if id.name == p.name => (name, s.tpe.widen)
          case _                                                => fail
      case _ => fail
    // A port or a multiport (a bank of multiports, LF `b.in` of `input[n] in`).
    val kinds =
      if input then Set("reactors.cap.Input", "reactors.cap.MultiInput")
      else Set("reactors.cap.Output", "reactors.cap.MultiOutput")
    val elem = tpe.baseClasses.find(c => kinds(c.fullName)) match
      case Some(c) =>
        tpe.baseType(c) match
          case AppliedType(_, List(t)) => t
          case _                       => fail
      case None =>
        report.errorAndAbort(s"$field is not an ${if input then "input" else "output"} port")
    val cls = Expr(TypeRepr.of[R].typeSymbol.name)
    val name = Expr(field)
    elem.asType match
      case '[t] =>
        val args = if withClass then List(cls.asTerm, name.asTerm) else List(name.asTerm)
        quotes.reflect.Select
          .unique(recv.asTerm, method)
          .appliedToType(TypeRepr.of[t])
          .appliedToArgs(args)
          .asExpr
