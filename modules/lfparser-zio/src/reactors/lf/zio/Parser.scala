package reactors.lf.zio

import language.experimental.captureChecking

import reactors.lf.*

/** Lingua Franca parser, hand-written recursive descent without dependencies. It accepts the same
  * language and builds the same AST, positions included, as the cats-parse parser in
  * `lfparser-typelevel`.
  *
  * Errors point at the furthest token where the parse failed and list what was expected there.
  * Nesting deeper than [[Cursor.MaxDepth]] is an error, not a stack overflow.
  */
object Parser extends LfParser:

  def parse(text: String): Either[ParseError, Model] =
    val g = Grammar(text)
    g.attempt(g.model()).toRight(g.error)
