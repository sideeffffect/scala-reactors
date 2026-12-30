package reactors.lf

import language.experimental.safe

/** A parse failure: 1-based line and column, message and the offending source line. */
final case class ParseError(line: Int, column: Int, message: String, lineText: String):
  def show: String = s"$line:$column: $message\n$lineText\n${" " * (column - 1)}^"

/** A Lingua Franca parser, after `LinguaFranca.xtext`. Implementations: `lfparser-typelevel`
  * (cats-parse) and `lfparser-zio` (hand-written).
  *
  * Contract: comments directly before a top-level element or a reactor/mode member are kept as its
  * `comments`; other comments are dropped. `parse(Formatter.format(m)) == Right(m)`.
  */
trait LfParser:
  def parse(text: String): Either[ParseError, Model]

object LfParser:

  /** Reserved words; not identifiers. */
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
