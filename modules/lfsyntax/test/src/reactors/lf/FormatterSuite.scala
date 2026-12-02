package reactors.lf

abstract class FormatterSuite extends LfTesting:

  test("canonical layout of a small program"):
    val src =
      """// Program.
        |target C { timeout: 1 sec, files: ["a.c"], docker: { tag: x } }
        |import Foo as F from "Foo.lf"
        |preamble {=
        |    #include <stdio.h>
        |=}
        |@label("Source")
        |reactor Source<T>(period: time = 1 sec) extends Base {
        |input in: T // the input
        |    output[2] out: int;
        |  timer t(0, period)
        |reaction(t) -> out {=
        |        lf_set(out, 1);
        |        if (x) {
        |            y();
        |        }
        |    =} deadline(10 msec) {= miss(); =}
        |}
        |main reactor { s = new[2] Source<int>(period = 2 sec) }
        |""".stripMargin
    val expected =
      """// Program.
        |target C {
        |  timeout: 1 sec,
        |  files: ["a.c"],
        |  docker: {
        |    tag: x
        |  }
        |}
        |
        |import Foo as F from "Foo.lf"
        |
        |preamble {=
        |  #include <stdio.h>
        |=}
        |
        |@label("Source")
        |reactor Source<T>(period: time = 1 sec) extends Base {
        |  input in: T  // the input
        |  output[2] out: int
        |  timer t(0, period)
        |
        |  reaction(t) -> out {=
        |    lf_set(out, 1);
        |    if (x) {
        |        y();
        |    }
        |  =} deadline(10 msec) {= miss(); =}
        |}
        |
        |main reactor {
        |  s = new[2] Source<int>(period = 2 sec)
        |}
        |""".stripMargin
    assertEquals(roundTrip(src), expected)

  test("modes and nested code indentation"):
    val out = roundTripBody(
      "initial mode A {\nreaction(t) -> reset(B) {=\n  a();\n    b();\n=}\n}\nmode B {}"
    )
    assert(
      out.contains(
        "  initial mode A {\n    reaction(t) -> reset(B) {=\n      a();\n        b();\n    =}\n  }"
      ),
      out
    )
    assert(out.contains("  mode B {}"), out)

  test("single-line code stays inline, multi-line code goes on its own lines"):
    val out = roundTripBody("reaction(a) {= x(); =}\nreaction(b) {=\n x();\n=}")
    assert(out.contains("reaction(a) {= x(); =}"), out)
    assert(out.contains("reaction(b) {=\n    x();\n  =}"), out)

  test("inline code with a line comment is not emitted inline"):
    val m = Model(
      None,
      Nil,
      Nil,
      List(
        Reactor(
          Nil,
          ReactorKind.Plain,
          false,
          Some("R"),
          Nil,
          Nil,
          None,
          Nil,
          List(
            Preamble(None, Code("int x; // note"))()
          )
        )()
      )
    )
    val out = Formatter.format(m)
    assertEquals(parser.parse(out), Right(m))

  test("semicolon after a body-less reaction followed by a connection"):
    val m = Model(
      None,
      Nil,
      Nil,
      List(
        Reactor(
          Nil,
          ReactorKind.Main,
          false,
          None,
          Nil,
          Nil,
          None,
          Nil,
          List(
            Reaction(Nil, false, None, List(Trigger.Ref(ref("a"))), Nil, Nil, None, None, None)(),
            Connection(Nil, List(ref("b.x")), false, false, List(ref("c.y")), None, None)(),
            StateVar(Nil, false, "s", None, None)(),
            Connection(Nil, List(ref("b.x")), true, false, List(ref("c.y")), None, None)(),
            StateVar(Nil, false, "z", None, Some(Initializer.Assign(int(0))))(),
            Connection(Nil, List(ref("u"), ref("v")), false, false, List(ref("w")), None, None)()
          )
        )()
      )
    )
    val out = Formatter.format(m)
    assertEquals(parser.parse(out), Right(m), out)
    assert(out.contains("reaction(a);"), out)
    assert(out.contains("state s;"), out)
    assert(out.contains("state z = 0;"), out)

  test("no semicolon where none is needed"):
    val out = roundTripBody("state count: int = 0\ns = new S()\ns.out -> t.in after 0\nt = new T()")
    assert(!out.contains(";"), out)

  test("all connection forms"):
    val out = roundTripBody(
      "(a.y)+ -> b.x, c.x after 0\nx ~> y serializer \"proto\"\ninterleaved(a.o) as p -> q\n(a, b) -> c"
    )
    assert(out.contains("(a.y)+ -> b.x, c.x after 0"), out)
    assert(out.contains("x ~> y serializer \"proto\""), out)
    assert(out.contains("interleaved(a.o) as p -> q"), out)
    assert(out.contains("a, b -> c"), out)

  test("STP, STAA, tardy and deadlines"):
    val out = roundTripBody(
      "reaction(a) {= x =} STP(0) {= l =}\nreaction(a) {= x =} STAA(1 sec) {= l =} deadline(d)\n" +
        "reaction(a) {= x =} tardy\nmutation r(a) {= x =} tardy {= t =}"
    )
    assert(out.contains("reaction(a) {= x =} STP(0) {= l =}"), out)
    assert(out.contains("reaction(a) {= x =} STAA(1 sec) {= l =} deadline(d)"), out)
    assert(out.contains("mutation r(a) {= x =} tardy {= t =}"), out)

  test("all member kinds round-trip"):
    roundTripBody(
      """preamble {= a =}
        |private preamble {= b =}
        |@a reset state s: int[] = {1, 2}
        |state p: std::vector<std::vector<int>>(3)
        |const method m(x: int): int {= return x; =}
        |mutable input[2 + n] i: int*
        |output[] o
        |timer t
        |physical action pa(0, 1 sec, "replace"): {= foo_t =}
        |watchdog w(1 sec) -> history(M) {= =}
        |c = new[widthof(i)] C<{= int =}>(x = {= 1 =}, y{1}, z(2)) at 10.0.0.1;
        |reaction r(startup, shutdown) -> c.x {= =}
        |initial mode M {
        |  reset state q = 1
        |  reaction(reset) {= =}
        |}""".stripMargin
    )

  test("federated hosts, attributes and generics round-trip"):
    roundTrip(
      """target C
        |@label("A") @icon("x.png")
        |federated realtime reactor Top<T, U>(@p n: int = -1, f: float = .5) at user@[::1]:8080 extends B, C {
        |  @enclave(each = true, 1 msec)
        |  a = new A() at user@host:1234;
        |}""".stripMargin
    )

  test("long parameter lists and argument lists wrap"):
    val params = (1 to 12).map(i => s"parameter$i: int = $i").mkString(", ")
    val args = (1 to 12).map(i => s"parameter$i = $i").mkString(", ")
    val out = roundTrip(s"reactor R($params) {}\nmain reactor { r = new R($args) }")
    assert(out.contains("reactor R(\n    parameter1: int = 1,\n"), out)
    assert(out.contains("  r = new R(\n    parameter1 = 1,\n"), out)
    assert(out.linesIterator.forall(_.length <= 100), out)

  test("long lists are filled"):
    val items = (1 to 60).map(i => (i * 1000).toString).mkString(", ")
    val out = roundTripBody(s"state xs: int[] = {$items}")
    assert(out.contains("state xs: int[] = {\n    1000, 2000,"), out)
    assert(out.linesIterator.forall(_.length <= 100), out)

  test("comments are re-emitted"):
    val src =
      """// file comment
        |target C  // trailing target comment
        |/* reactor doc */
        |reactor R {
        |  # hash
        |  input x  /* same line */
        |  '''py
        |  doc'''
        |  output y
        |  // before brace
        |}
        |// end of file
        |""".stripMargin
    val out = roundTrip(src)
    List(
      "// file comment\ntarget C  // trailing target comment",
      "/* reactor doc */\nreactor R {",
      "  # hash\n  input x  /* same line */",
      "  '''py\n  doc'''\n  output y\n  // before brace\n}",
      "// end of file"
    ).foreach(s => assert(out.contains(s), s"missing:\n$s\nin:\n$out"))

  test("format is idempotent on already formatted text"):
    val once = roundTrip("reactor R { input x reaction(x) {= a(); =} }")
    assertEquals(Formatter.format(parseOk(once)), once)

  test("python code keeps relative indentation"):
    val out = roundTrip(
      "target Python\nreactor R {\n  reaction(x) {=\n        if a:\n            b()\n        c()\n  =}\n}"
    )
    assert(out.contains("  reaction(x) {=\n    if a:\n        b()\n    c()\n  =}"), out)

  // Found by ParserPropertySuite.
  test("long header without parameters does not get an empty parameter list"):
    val name = "R" + "x" * 110
    val out = roundTrip(s"reactor $name {}\nreactor G<{=\n  a\n  b\n=}> {}")
    assert(out.contains(s"reactor $name {}"), out)
    assert(!out.contains("(\n"), out)

  // Found by ParserPropertySuite: `@a` followed by `(x)+ -> y` read `(x)` as attribute arguments.
  test("attribute without arguments before an iterated connection gets ()"):
    val out = roundTripBody("@icon() (a.x, b.y)+ -> c.z\n@label(\"l\") (a.x)+ -> c.z")
    assert(out.contains("  @icon()\n  (a.x, b.y)+ -> c.z"), out)
    assert(out.contains("  @label(\"l\")\n  (a.x)+ -> c.z"), out)
