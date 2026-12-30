package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import scala.quoted.*

/** Name of the enclosing `val`, captured at compile time. */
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

/** Short source form of a Scala type, for LF export. A given of a mutable or lazy type does not
  * compile ([[SafeGaps]]).
  */
final case class TypeName[T](value: String)

@caps.assumeSafe
object TypeName:
  inline given [T]: TypeName[T] = ${ typeNameImpl[T] }

  private def typeNameImpl[T: Type](using Quotes): Expr[TypeName[T]] =
    import quotes.reflect.*
    val t = TypeRepr.of[T]
    SafeGaps.changing(t).foreach { part =>
      report.errorAndAbort(
        s"a port or an action cannot carry $part: a mutable or lazy value can change after it is " +
          "sent. Use an immutable, strict type"
      )
    }
    val shown = t.dealias.show(using Printer.TypeReprShortCode)
    '{ TypeName[T](${ Expr(shown) }) }

/** Source text of a code argument, captured at compile time. A direct call of a clock or of an
  * unseeded random source in it does not compile ([[SafeGaps]]).
  */
@caps.assumeSafe
object SourceText:
  inline def of[A](inline a: A): String = ${ sourceImpl('a) }

  private def sourceImpl[A](a: Expr[A])(using Quotes): Expr[String] =
    import quotes.reflect.*
    SafeGaps.rejectClocksAndRandomness(a.asTerm)
    // Without braces the first line keeps its column: nested lines keep their relative indent.
    def src(t: Term): Option[String] =
      t.pos.sourceCode.filter(_.trim.nonEmpty).map { c =>
        if c.trim.startsWith("{") then c else "\n" + " " * t.pos.startColumn + c
      }
    // Context-function literals are synthetic closures: use the body of the closure.
    def find(t: Term): Option[String] = t match
      case Inlined(_, _, e)                                      => find(e)
      case Typed(e, _)                                           => find(e)
      case Block(List(d: DefDef), _: Closure) if d.rhs.isDefined =>
        src(t).orElse(d.rhs.flatMap(find))
      case _ => src(t)
    // Constants lose their position after inlining: print the tree instead.
    val text = find(a.asTerm).getOrElse(a.asTerm.show(using Printer.TreeShortCode))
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
