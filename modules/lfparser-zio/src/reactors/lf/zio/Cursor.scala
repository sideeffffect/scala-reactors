package reactors.lf.zio

import language.experimental.captureChecking

import reactors.lf.{LfParser, ParseError, Pos}
import scala.annotation.tailrec
import scala.collection.mutable.ListBuffer
import scala.util.boundary
import scala.util.boundary.{Label, break}

/** Where a failing production breaks to. */
private[zio] type Fail = Label[None.type]

/** Input, offset and furthest failure of one parse run, with the lexical scanners and the control
  * combinators of the grammar.
  *
  * Failure protocol (the one of cats-parse): a failing production breaks to its [[Fail]] label. If
  * the offset `i` is back at the production's start, the failure is soft: a choice tries its next
  * alternative, an option gives `None`. Otherwise the production has committed and the enclosing
  * choice fails too. Scanners only look ahead; they return the end offset, or -1 for no match.
  *
  * Mutable (offset, furthest failure) for speed: one cursor per parse, used by one thread, never
  * shared; the parser returns only the immutable AST (see `wiki/project/lf-tools.md`).
  */
private[zio] class Cursor(val text: String):
  final val n: Int = text.length

  /** Current offset. */
  var i: Int = 0

  private var errAt: Int = -1
  private var expected: Set[String] = Set.empty
  private var depth: Int = 0

  // ------------------------------------------------------------ control

  /** Records that `what` was expected at offset `at`; the furthest offset wins. */
  def expect(what: String, at: Int): Unit =
    if at > errAt then
      errAt = at
      expected = Set(what)
    else if at == errAt then expected += what

  def fail(what: String, at: Int)(using Fail): Nothing =
    expect(what, at)
    break(None)

  def attempt[A](p: Fail ?=> A): Option[A] =
    boundary:
      val a: A = p
      Some(a)

  /** `None` on a soft failure; a commit propagates. */
  def opt[A](p: Fail ?=> A)(using Fail): Option[A] =
    val start = i
    val r = attempt(p)
    if r.isEmpty && i != start then break(None)
    r

  def many[A](p: Fail ?=> A)(using Fail): List[A] =
    val buf = ListBuffer.empty[A]
    @tailrec def loop(): Unit = opt(p) match
      case Some(a) =>
        buf += a
        loop()
      case None => ()
    loop()
    buf.toList

  /** `p (sep p)*`; a separator not followed by `p` is not consumed. */
  def sepBy1[A](p: Fail ?=> A, sep: Fail ?=> Unit)(using Fail): List[A] =
    val buf = ListBuffer[A](p)
    @tailrec def loop(): Unit =
      val start = i
      if attempt(sep).isDefined then
        val mid = i
        attempt(p) match
          case Some(a) =>
            buf += a
            loop()
          case None if i == mid => i = start
          case None             => break(None)
      else i = start
    loop()
    buf.toList

  def sepBy0[A](p: Fail ?=> A, sep: Fail ?=> Unit)(using Fail): List[A] =
    opt(sepBy1(p, sep)).getOrElse(Nil)

  /** `a` then `b`; a soft failure of `b` makes the whole fail softly (cats-parse `a.soft ~ b`). */
  def soft[A, B](a: Fail ?=> A)(b: Fail ?=> B)(using Fail): (A, B) =
    val start = i
    val x = a
    val mid = i
    attempt(b) match
      case Some(y) => (x, y)
      case None    =>
        if i == mid then i = start
        break(None)

  /** Guards recursive productions against stack overflow. */
  def nested[A](p: Fail ?=> A)(using Fail): A =
    if depth >= Cursor.MaxDepth then fail(s"at most ${Cursor.MaxDepth} nesting levels", skipSp(i))
    depth += 1
    try p
    finally depth -= 1

  /** A token at the next non-trivia offset `j`, ending at `end(j)`. Returns `j`; fails softly. */
  def token(what: => String)(end: Int => Int)(using Fail): Int =
    val j = skipSp(i)
    val e = end(j)
    if e < 0 then fail(what, j)
    i = e
    j

  // ------------------------------------------------------------ scanners

  inline def or(a: Int, inline b: Int): Int = if a >= 0 then a else b

  def isIdStart(c: Char): Boolean = c.isLetter && c < 128 || c == '_'
  def isIdChar(c: Char): Boolean = c.isLetterOrDigit && c < 128 || c == '_'

  def charsEnd(j: Int)(f: Char => Boolean): Int =
    var k = j
    while k < n && f(text(k)) do k += 1
    if k == j then -1 else k

  def identEnd(j: Int): Int =
    if j < n && isIdStart(text(j)) then charsEnd(j + 1)(isIdChar).max(j + 1) else -1

  def isKeyword(j: Int, e: Int): Boolean = LfParser.keywords(text.substring(j, e))

  def digitsEnd(j: Int): Int = charsEnd(j)(_.isDigit)

  def lineCommentEnd(j: Int): Int =
    if text.startsWith("//", j) || j < n && text(j) == '#' then
      or(charsEnd(j)(c => c != '\n' && c != '\r'), j)
    else -1

  def delimitedEnd(j: Int, open: String, close: String): Int =
    if text.startsWith(open, j) then
      text.indexOf(close, j + open.length) match
        case -1 => -1
        case e  => e + close.length
    else -1

  def commentEnd(j: Int): Int =
    or(lineCommentEnd(j), or(delimitedEnd(j, "/*", "*/"), delimitedEnd(j, "'''", "'''")))

  /** Skips whitespace and comments. */
  @tailrec final def skipSp(j: Int): Int =
    if j < n && Cursor.isWs(text(j)) then skipSp(j + 1)
    else
      commentEnd(j) match
        case -1 => j
        case e  => skipSp(e)

  def quotedEnd(j: Int, q: Char): Int =
    @tailrec def loop(k: Int): Int =
      if k >= n then -1
      else
        text(k) match
          case '\\'               => if k + 1 < n then loop(k + 2) else -1
          case c if c == q        => k + 1
          case '\t' | '\r' | '\n' => -1
          case _                  => loop(k + 1)
    if j < n && text(j) == q then loop(j + 1) else -1

  def stringEnd(j: Int): Int = or(delimitedEnd(j, "\"\"\"", "\"\"\""), quotedEnd(j, '"'))

  def charEnd(j: Int): Int =
    if j < n && text(j) == '\'' then
      val k = j + 1
      val e =
        if k < n && text(k) == '\\' then if k + 1 < n then k + 2 else -1
        else if k < n && !"\\'\t\r\n".contains(text(k)) then k + 1
        else -1
      if e >= 0 && e < n && text(e) == '\'' then e + 1 else -1
    else -1

  /** `-? digit* . digit+ ([eE] [+-]? digit+)?`; a dangling exponent is no float. */
  def floatEnd(j: Int): Int =
    val s = if j < n && text(j) == '-' then j + 1 else j
    val dot = or(digitsEnd(s), s)
    if dot < n && text(dot) == '.' then
      digitsEnd(dot + 1) match
        case -1 => -1
        case m  =>
          if m < n && (text(m) == 'e' || text(m) == 'E') then
            val sign =
              if m + 1 < n && (text(m + 1) == '+' || text(m + 1) == '-') then m + 2 else m + 1
            digitsEnd(sign)
          else m
    else -1

  def intEnd(j: Int): Int = digitsEnd(if j < n && text(j) == '-' then j + 1 else j)

  /** Offset of the `=}` that ends a code body starting at `j`, or `n`. Like the Xtext lexer,
    * comments, strings and character literals may contain `=}`.
    */
  @tailrec final def codeEnd(j: Int): Int =
    if j >= n then n
    else
      val chunk = or(
        commentEnd(j),
        or(stringEnd(j), or(charEnd(j), or(rawStringEnd(j), identEnd(j))))
      )
      if chunk >= 0 then codeEnd(chunk)
      else if text.startsWith("=}", j) then j
      else codeEnd(j + 1)

  /** C++ raw string `R"..."`, up to the first quote. */
  def rawStringEnd(j: Int): Int =
    if text.startsWith("R\"", j) then
      text.indexOf('"', j + 2) match
        case -1 => -1
        case e  => e + 1
    else -1

  // ------------------------------------------------------------ positions and errors

  private lazy val lineStarts: Array[Int] =
    (0 +: text.indices.filter(text(_) == '\n').map(_ + 1)).toArray

  private def lineOf(off: Int): Int =
    java.util.Arrays.binarySearch(lineStarts, off) match
      case k if k >= 0 => k
      case k           => -k - 2

  def pos(off: Int): Pos =
    val l = lineOf(off)
    Pos(l + 1, off - lineStarts(l) + 1)

  /** The furthest failure, at its token. */
  def error: ParseError =
    val from = if errAt < 0 then i else errAt
    val at = text.indexWhere(c => !c.isWhitespace, from) match
      case -1 => n
      case k  => k
    val l = lineOf(at)
    val start = lineStarts(l)
    val end = text.indexOf('\n', start) match
      case -1 => n
      case k  => k
    val message =
      if expected.isEmpty then "syntax error"
      else s"expected ${expected.toList.sorted.mkString(", ")}"
    ParseError(l + 1, at - start + 1, message, text.substring(start, end))

private[zio] object Cursor:
  /** Nesting limit of expressions, types and target properties. */
  val MaxDepth = 256

  def isWs(c: Char): Boolean = c == ' ' || c == '\t' || c == '\r' || c == '\n'
