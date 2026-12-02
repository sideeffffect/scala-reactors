package reactors.lf.zioblocks

import reactors.lf.*

/** Inputs where the cats-parse parser throws: this parser reports an error instead. */
class LimitsSuite extends munit.FunSuite:

  private def error(src: String)(using munit.Location): ParseError =
    Parser.parse(src).fold(identity, m => fail(s"unexpected success: $m"))

  test("too large numbers are errors"):
    assertEquals(error("reactor R { timer t(99999999999999999999 ms) }").column, 21)
    assertEquals(error("reactor R { input[99999999999] x }").column, 19)
    assertEquals(error("reactor R { state x: int[99999999999] }").column, 26)

  test("deep nesting is an error, not a stack overflow"):
    val d = 5000
    val e = error("reactor R { state x = " + "(" * d + "1" + ")" * d + " }")
    assert(e.message.contains("nesting levels"), e.message)
    val t = error("reactor R { state x: " + "a<" * d + "b" + ">" * d + " }")
    assert(t.message.contains("nesting levels"), t.message)
    val k = error("target C { " + "a: {" * d + "a: 1" + "}" * d + " }")
    assert(k.message.contains("nesting levels"), k.message)

  test("nesting up to the limit parses"):
    val d = Cursor.MaxDepth - 1
    assert(Parser.parse("reactor R { state x = " + "(" * d + "1" + ")" * d + " }").isRight)
