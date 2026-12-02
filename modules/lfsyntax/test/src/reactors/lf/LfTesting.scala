package reactors.lf

/** Helpers shared by the parser and formatter suites. */
trait LfTesting extends munit.FunSuite with ParserUnderTest:

  def parseOk(src: String)(using munit.Location): Model =
    parser.parse(src).fold(e => fail(e.show), identity)

  /** Members of `reactor R { <body> }`. */
  def members(body: String)(using munit.Location): List[Member] =
    parseOk(s"target C\nreactor R {\n$body\n}\n").reactors.head.members

  def one(body: String)(using munit.Location): Member =
    members(body) match
      case List(m) => m
      case ms      => fail(s"expected one member, got ${ms.size}")

  /** `parse(format(m)) == m` and `format` is idempotent; returns the formatted text. */
  def roundTrip(src: String)(using munit.Location): String =
    val m = parseOk(src)
    val out = Formatter.format(m)
    val m2 = parser.parse(out).fold(e => fail(s"reparse failed: ${e.show}\n$out"), identity)
    assertEquals(m2, m, out)
    assertEquals(Formatter.format(m2), out)
    out

  /** Round trip of a reactor body. */
  def roundTripBody(body: String)(using munit.Location): String =
    roundTrip(s"target C\nreactor R {\n$body\n}\n")

  def ref(s: String): VarRef = s.split('.') match
    case Array(c, v) => VarRef(Some(c), v, false, None)()
    case _           => VarRef(None, s, false, None)()

  def int(n: Int): Expr = Expr.Lit(Literal.Int(n))
  def time(n: Long, u: String): Expr = Expr.TimeExpr(Time.Interval(n, u))
  def named(n: String): Type = Type.Named(n, Nil, 0, None)
