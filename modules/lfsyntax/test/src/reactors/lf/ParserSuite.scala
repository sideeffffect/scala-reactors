package reactors.lf

abstract class ParserSuite extends LfTesting:

  // ------------------------------------------------------------ top level

  test("target with nested config"):
    val m = parseOk(
      """target C {
        |  timeout: 1 sec,
        |  fast: true,
        |  workers: -1,
        |  files: ["a.c", "b.c"],
        |  cmake-include: "x.cmake",
        |  docker: { builder-base: "ubuntu", rti-image: rti },
        |  logging: debug,
        |  include: ../include/x.h,
        |  "quoted": 1.5,
        |  keepalive: forever,
        |}
        |reactor R {}
        |""".stripMargin
    )
    val pairs = m.target.get.config.get.pairs
    assertEquals(
      pairs.map(_.key),
      List(
        "timeout",
        "fast",
        "workers",
        "files",
        "cmake-include",
        "docker",
        "logging",
        "include",
        "\"quoted\"",
        "keepalive"
      )
    )
    assertEquals(pairs(0).value, Element.TimeValue(Time.Interval(1, "sec")))
    assertEquals(pairs(1).value, Element.Lit(Literal.Bool("true")))
    assertEquals(pairs(2).value, Element.Lit(Literal.Int(-1)))
    assertEquals(
      pairs(3).value,
      Element.Array(List(Element.Lit(Literal.Str("\"a.c\"")), Element.Lit(Literal.Str("\"b.c\""))))
    )
    assertEquals(
      pairs(5).value,
      Element.Pairs(
        KeyValues(
          List(
            KeyValue("builder-base", Element.Lit(Literal.Str("\"ubuntu\""))),
            KeyValue("rti-image", Element.Path("rti"))
          )
        )
      )
    )
    assertEquals(pairs(6).value, Element.Path("debug"))
    assertEquals(pairs(7).value, Element.Path("../include/x.h"))
    assertEquals(pairs(8).value, Element.Lit(Literal.Float("1.5")))
    assertEquals(pairs(9).value, Element.TimeValue(Time.Forever))

  test("target without config, with semicolon"):
    val m = parseOk("target Python;\nmain reactor {}")
    assertEquals(m.target, Some(TargetDecl("Python", None)()))
    assertEquals(m.reactors.head.kind, ReactorKind.Main)

  test("imports: file, aliases, package path"):
    val m = parseOk(
      """target C
        |import A, B as C from "lib/X.lf"
        |import Foo from <pkg/sub-dir/Foo.lf>;
        |reactor R {}""".stripMargin
    )
    assertEquals(
      m.imports,
      List(
        Import(
          List(ImportedReactor("A", None), ImportedReactor("B", Some("C"))),
          ImportSource.File("lib/X.lf")
        )(),
        Import(List(ImportedReactor("Foo", None)), ImportSource.Package("pkg/sub-dir/Foo.lf"))()
      )
    )

  test("top-level preambles with visibility"):
    val m = parseOk(
      """target C
        |private preamble {=
        |  #include <stdio.h>
        |=}
        |preamble {= int x; =}
        |reactor R {}""".stripMargin
    )
    assertEquals(
      m.preambles,
      List(
        Preamble(Some(Visibility.Private), Code("#include <stdio.h>"))(),
        Preamble(None, Code("int x;"))()
      )
    )

  test("trailing comments of the file are kept"):
    val m = parseOk("reactor R {}\n// end\n")
    assertEquals(m.trailingComments, List(Comment("// end")))

  // ------------------------------------------------------------ reactor headers

  test("main reactor without name, with parameters"):
    val r = parseOk("target C\nmain reactor(n: int = 2, t: time = 1 msec) {}").reactors.head
    assertEquals(r.name, None)
    assertEquals(
      r.params,
      List(
        Parameter(Nil, "n", Some(named("int")), Some(Initializer.Assign(int(2)))),
        Parameter(Nil, "t", Some(Type.TimeType), Some(Initializer.Assign(time(1, "msec"))))
      )
    )

  test("federated reactor at host"):
    val r = parseOk("target C\nfederated reactor at user@10.0.0.1:1234 {}").reactors.head
    assertEquals(r.kind, ReactorKind.Federated)
    assertEquals(r.host, Some("user@10.0.0.1:1234"))

  test("realtime modifier in either order"):
    val a = parseOk("realtime main reactor A {}").reactors.head
    val b = parseOk("main realtime reactor A {}").reactors.head
    assertEquals(a, b)
    assertEquals((a.kind, a.realtime), (ReactorKind.Main, true))

  test("generic reactor with extends"):
    val r = parseOk("reactor D<T, {= typename U =}>(x: T) extends A, B {}").reactors.head
    assertEquals(
      r.typeParams,
      List(TypeParam.Ids(List("T")), TypeParam.CodeParam(Code("typename U")))
    )
    assertEquals(r.superClasses, List("A", "B"))
    assertEquals(r.params.head.tpe, Some(named("T")))

  test("attributes on reactors, members and parameters"):
    val r = parseOk(
      """@label("x")
        |@layout(direction = "right", 1 sec, sparse)
        |reactor R(@foo n: int = 1) {
        |  @enclave(each = true)
        |  c = new C()
        |}""".stripMargin
    ).reactors.head
    assertEquals(
      r.attributes,
      List(
        Attribute("label", List(AttrParam(None, Some(Literal.Str("\"x\""))))),
        Attribute(
          "layout",
          List(
            AttrParam(Some("direction"), Some(Literal.Str("\"right\""))),
            AttrParam(None, Some(Time.Interval(1, "sec"))),
            AttrParam(Some("sparse"), None)
          )
        )
      )
    )
    assertEquals(r.params.head.attributes, List(Attribute("foo", Nil)))
    r.members.head match
      case i: Instantiation =>
        assertEquals(
          i.attributes,
          List(Attribute("enclave", List(AttrParam(Some("each"), Some(Literal.Bool("true"))))))
        )
      case m => fail(s"unexpected $m")

  test("empty reactor body and optional semicolons"):
    val ms = members("input x: int; output y: int;\nstate s = 0;")
    assertEquals(ms.size, 3)

  // ------------------------------------------------------------ members

  test("state variables: reset, types, initializers"):
    assertEquals(
      members(
        """reset state a: int[3] = {1, 2, 3}
          |state b: char**
          |state c: std::vector<int>{1, 2}
          |state d: time = 10 msec
          |state e: {= foo_t =}(1)
          |state f""".stripMargin
      ),
      List(
        StateVar(
          Nil,
          true,
          "a",
          Some(Type.Named("int", Nil, 0, Some(ArraySpec(Some(3))))),
          Some(Initializer.Assign(Expr.Braced(List(int(1), int(2), int(3)))))
        )(),
        StateVar(Nil, false, "b", Some(Type.Named("char", Nil, 2, None)), None)(),
        StateVar(
          Nil,
          false,
          "c",
          Some(Type.Named("std::vector", List(named("int")), 0, None)),
          Some(Initializer.Braced(List(int(1), int(2))))
        )(),
        StateVar(
          Nil,
          false,
          "d",
          Some(Type.TimeType),
          Some(Initializer.Assign(time(10, "msec")))
        )(),
        StateVar(
          Nil,
          false,
          "e",
          Some(Type.CodeType(Code("foo_t"))),
          Some(Initializer.Paren(List(int(1))))
        )(),
        StateVar(Nil, false, "f", None, None)()
      )
    )

  test("methods, const methods"):
    assertEquals(
      members(
        """method add(x: int, y): int {= return x + y; =}
          |const method get(): int {= return 1; =}""".stripMargin
      ),
      List(
        Method(
          false,
          "add",
          List(MethodArg("x", Some(named("int"))), MethodArg("y", None)),
          Some(named("int")),
          Code("return x + y;")
        )(),
        Method(true, "get", Nil, Some(named("int")), Code("return 1;"))()
      )
    )

  test("inputs and outputs with width specs"):
    val ms = members(
      """mutable input[2] a: int
        |input[n] b
        |input[] c: int
        |output[n + 2 + widthof(c.x)] d: int
        |output[{= N =}] e""".stripMargin
    )
    assertEquals(
      ms,
      List(
        Input(
          Nil,
          true,
          Some(WidthSpec.Terms(List(WidthTerm.Width(2)))),
          "a",
          Some(named("int"))
        )(),
        Input(Nil, false, Some(WidthSpec.Terms(List(WidthTerm.Param("n")))), "b", None)(),
        Input(Nil, false, Some(WidthSpec.Variable), "c", Some(named("int")))(),
        Output(
          Nil,
          Some(
            WidthSpec.Terms(
              List(WidthTerm.Param("n"), WidthTerm.Width(2), WidthTerm.WidthOf(ref("c.x")))
            )
          ),
          "d",
          Some(named("int"))
        )(),
        Output(Nil, Some(WidthSpec.Terms(List(WidthTerm.CodeTerm(Code("N"))))), "e", None)()
      )
    )

  test("timers"):
    assertEquals(
      members("timer a\ntimer b(0)\ntimer c(1 sec, period)"),
      List(
        Timer(Nil, "a", None, None)(),
        Timer(Nil, "b", Some(int(0)), None)(),
        Timer(Nil, "c", Some(time(1, "sec")), Some(Expr.ParamRef("period")))()
      )
    )

  test("actions: origin, min delay, min spacing, policy, type"):
    assertEquals(
      members(
        "logical action a\nphysical action b(0, 10 msec, \"drop\"): int\naction c(forever): {= x =}"
      ),
      List(
        Action(Nil, Some(ActionOrigin.Logical), "a", None, None, None, None)(),
        Action(
          Nil,
          Some(ActionOrigin.Physical),
          "b",
          Some(int(0)),
          Some(time(10, "msec")),
          Some("\"drop\""),
          Some(named("int"))
        )(),
        Action(
          Nil,
          None,
          "c",
          Some(Expr.TimeExpr(Time.Forever)),
          None,
          None,
          Some(Type.CodeType(Code("x")))
        )()
      )
    )

  test("watchdog with effects"):
    assertEquals(
      one("watchdog w(10 msec) -> out, reset(M) {= x(); =}"),
      Watchdog(
        Nil,
        "w",
        time(10, "msec"),
        List(Effect.Ref(ref("out")), Effect.Transition(TransitionKind.Reset, "M")),
        Code("x();")
      )()
    )

  test("instantiations: banks, type args, assignments, host"):
    assertEquals(
      members(
        """a = new[4] Foo<int, std::string>(x = 1, v{1, 2}, w(3))
          |b = new[widthof(a.out)] Bar()
          |c = new Baz() at user@host:80;""".stripMargin
      ),
      List(
        Instantiation(
          Nil,
          "a",
          Some(WidthSpec.Terms(List(WidthTerm.Width(4)))),
          "Foo",
          List(named("int"), named("std::string")),
          List(
            Assignment("x", Initializer.Assign(int(1))),
            Assignment("v", Initializer.Braced(List(int(1), int(2)))),
            Assignment("w", Initializer.Paren(List(int(3))))
          ),
          None
        )(),
        Instantiation(
          Nil,
          "b",
          Some(WidthSpec.Terms(List(WidthTerm.WidthOf(ref("a.out"))))),
          "Bar",
          Nil,
          Nil,
          None
        )(),
        Instantiation(Nil, "c", None, "Baz", Nil, Nil, Some("user@host:80"))()
      )
    )

  test("connections: lists, iterated, after, physical, serializer"):
    assertEquals(
      members(
        """a.y, b.y -> c.x after 0
          |(a.y)+ -> b.x, c.x
          |(a.y, b.y) -> c.x
          |x ~> y serializer "proto"
          |a.y -> b.x after 10 msec""".stripMargin
      ),
      List(
        Connection(
          Nil,
          List(ref("a.y"), ref("b.y")),
          false,
          false,
          List(ref("c.x")),
          Some(int(0)),
          None
        )(),
        Connection(Nil, List(ref("a.y")), true, false, List(ref("b.x"), ref("c.x")), None, None)(),
        Connection(Nil, List(ref("a.y"), ref("b.y")), false, false, List(ref("c.x")), None, None)(),
        Connection(Nil, List(ref("x")), false, true, List(ref("y")), None, Some("\"proto\""))(),
        Connection(
          Nil,
          List(ref("a.y")),
          false,
          false,
          List(ref("b.x")),
          Some(time(10, "msec")),
          None
        )()
      )
    )

  test("interleaved and aliased references"):
    one("interleaved(a.out) as o -> b.in") match
      case c: Connection =>
        assertEquals(c.left, List(VarRef(Some("a"), "out", true, Some("o"))()))
      case m => fail(s"unexpected $m")

  test("reactions: name, builtin triggers, sources, effects, transitions, no body"):
    assertEquals(
      members(
        """reaction r1(startup, shutdown, reset, a.x) s, c.y -> out, reset(M), history(N) {= =}
          |reaction() {= =}
          |reaction(t) -> o""".stripMargin
      ),
      List(
        Reaction(
          Nil,
          false,
          Some("r1"),
          List(Trigger.Startup, Trigger.Shutdown, Trigger.Reset, Trigger.Ref(ref("a.x"))),
          List(ref("s"), ref("c.y")),
          List(
            Effect.Ref(ref("out")),
            Effect.Transition(TransitionKind.Reset, "M"),
            Effect.Transition(TransitionKind.History, "N")
          ),
          Some(Code("")),
          None,
          None
        )(),
        Reaction(Nil, false, None, Nil, Nil, Nil, Some(Code("")), None, None)(),
        Reaction(
          Nil,
          false,
          None,
          List(Trigger.Ref(ref("t"))),
          Nil,
          List(Effect.Ref(ref("o"))),
          None,
          None,
          None
        )()
      )
    )

  test("mutation"):
    one("mutation(a) -> b {= =}") match
      case r: Reaction => assert(r.mutation)
      case m           => fail(s"unexpected $m")

  test("STP, STAA and tardy handlers"):
    val ms = members(
      """reaction(a) {= x =} STP(0) {= late =}
        |reaction(a) {= x =} STAA(10 msec) {= late =} deadline(1 sec) {= miss =}
        |reaction(a) {= x =} tardy {= t =}
        |reaction(a) {= x =} tardy""".stripMargin
    )
    val lateness = ms.collect { case r: Reaction => r.lateness }
    assertEquals(
      lateness,
      List(
        Some(Lateness.Stp(false, int(0), Code("late"))),
        Some(Lateness.Stp(true, time(10, "msec"), Code("late"))),
        Some(Lateness.Tardy(Some(Code("t")))),
        Some(Lateness.Tardy(None))
      )
    )

  test("deadlines with and without body"):
    val ms =
      members("reaction(a) {= x =} deadline(10 msec) {= miss =}\nreaction(b) {= y =} deadline(d)")
    assertEquals(
      ms.collect { case r: Reaction => r.deadline },
      List(
        Some(Deadline(time(10, "msec"), Some(Code("miss")))),
        Some(Deadline(Expr.ParamRef("d"), None))
      )
    )

  test("modes: initial, anonymous, members, instances inside modes"):
    val ms = members(
      """initial mode A {
        |  state s = 0
        |  timer t(0, 1 sec)
        |  c = new C()
        |  c.out -> out
        |  reaction(t) -> reset(B) {= =}
        |}
        |mode B {
        |  reaction(reset) {= =}
        |}""".stripMargin
    )
    ms match
      case List(a: Mode, b: Mode) =>
        assertEquals((a.initial, a.name, a.members.size), (true, Some("A"), 5))
        assertEquals((b.initial, b.name, b.members.size), (false, Some("B"), 1))
        assert(a.members(2).isInstanceOf[Instantiation])
      case _ => fail(s"unexpected $ms")

  test("modes reject inputs"):
    assert(parser.parse("reactor R { mode M { input x } }").isLeft)

  // ------------------------------------------------------------ expressions and lexical details

  test("literals: negative ints, floats, booleans, chars, strings"):
    val ms = members(
      """state a = -3
        |state b = .5
        |state c = -1.5e3
        |state d = 1.25
        |state e = False
        |state f = 'x'
        |state g = "a\"b"
        |state h = '\n'
        |state i = [1, "two", {= 3 =}, (4, 5), {}]""".stripMargin
    )
    val inits = ms.collect { case s: StateVar => s.init.get }
    assertEquals(
      inits,
      List(
        Initializer.Assign(Expr.Lit(Literal.Int(-3))),
        Initializer.Assign(Expr.Lit(Literal.Float(".5"))),
        Initializer.Assign(Expr.Lit(Literal.Float("-1.5e3"))),
        Initializer.Assign(Expr.Lit(Literal.Float("1.25"))),
        Initializer.Assign(Expr.Lit(Literal.Bool("False"))),
        Initializer.Assign(Expr.Lit(Literal.Char("'x'"))),
        Initializer.Assign(Expr.Lit(Literal.Str("\"a\\\"b\""))),
        Initializer.Assign(Expr.Lit(Literal.Char("'\\n'"))),
        Initializer.Assign(
          Expr.Bracket(
            List(
              int(1),
              Expr.Lit(Literal.Str("\"two\"")),
              Expr.CodeExpr(Code("3")),
              Expr.Paren(List(int(4), int(5))),
              Expr.Braced(Nil)
            )
          )
        )
      )
    )
    assert(!Literal.Bool("False").value)

  test("triple-quoted strings"):
    one("state s = \"\"\"multi\nline\"\"\"") match
      case s: StateVar =>
        assertEquals(
          s.init,
          Some(Initializer.Assign(Expr.Lit(Literal.Str("\"\"\"multi\nline\"\"\""))))
        )
      case m => fail(s"unexpected $m")

  test("time values: forever and never"):
    assertEquals(
      members("timer t(never, forever)"),
      List(Timer(Nil, "t", Some(Expr.TimeExpr(Time.Never)), Some(Expr.TimeExpr(Time.Forever)))())
    )

  test("an int before a member that starts with an identifier is not a time"):
    val ms = members("state x = 0\ns = new S()\nstate y = 0\ns.out -> b.in")
    assertEquals(ms.size, 4)
    assertEquals(ms.head, StateVar(Nil, false, "x", None, Some(Initializer.Assign(int(0))))())

  test("code body: =} inside strings, chars and comments does not end it"):
    val code = "printf(\"=}\"); char c = '='; /* =} */\n  // =}\n  x = 1;"
    one(s"reaction(a) {= $code\n=}") match
      case r: Reaction => assertEquals(r.code.map(_.raw), Some(s" $code\n"))
      case m           => fail(s"unexpected $m")

  test("code body keeps its exact inner text"):
    one("preamble {=\n    int x;\n      int y;\n=}") match
      case p: Preamble =>
        assertEquals(p.code.raw, "\n    int x;\n      int y;\n")
        assertEquals(p.code.normalized, "int x;\n  int y;")
      case m => fail(s"unexpected $m")

  test("keywords are not identifiers"):
    assert(parser.parse("reactor R { state reset = 1 }").isLeft)
    assert(parser.parse("reactor R { input physical }").isLeft)

  test("comments before members are kept, same-line comments trail"):
    val ms = members(
      """// line
        |# hash
        |/* block */
        |'''py'''
        |input x  // after x
        |output y""".stripMargin
    )
    assertEquals(
      ms.map(_.comments),
      List(
        List(
          Comment("// line"),
          Comment("# hash"),
          Comment("/* block */"),
          Comment("'''py'''"),
          Comment("// after x", trailing = true)
        ),
        Nil
      )
    )

  test("comments before the closing brace are kept"):
    val r = parseOk("reactor R {\n input x\n // last\n}").reactors.head
    assertEquals(r.trailingComments, List(Comment("// last")))

  // ------------------------------------------------------------ positions and equality

  test("positions of reactors, members and references"):
    val r = parseOk("target C\n\nreactor R {\n  input x\n  reaction(x) {= =}\n}").reactors.head
    assertEquals(r.pos, Pos(3, 1))
    assertEquals(r.members.map(_.pos), List(Pos(4, 3), Pos(5, 3)))
    r.members(1) match
      case re: Reaction =>
        re.triggers match
          case List(Trigger.Ref(v)) => assertEquals(v.pos, Pos(5, 12))
          case ts                   => fail(s"unexpected $ts")
      case m => fail(s"unexpected $m")

  test("equality ignores positions and code indentation"):
    val a = parseOk("reactor R { preamble {= int x; =} }")
    val b = parseOk("\n\nreactor R {\n  preamble {=\n      int x;\n  =}\n}")
    assertEquals(a, b)
    assertNotEquals(a.reactors.head.pos, b.reactors.head.pos)

  test("Code.normalize"):
    assertEquals(Code.normalize("  a\n    b\n      c\n  "), "a\nb\n  c")
    assertEquals(Code.normalize("\n    a\n\n      b  \n"), "a\n\n  b")
    assertEquals(Code.normalize("   "), "")
    assertEquals(Code.normalize("\ta\n\t\tb"), "a\nb")

  // ------------------------------------------------------------ errors

  test("error: missing closing brace reports line and column"):
    parser.parse("target C\nreactor R {\n  input x\n") match
      case Left(e) =>
        assertEquals((e.line, e.column), (4, 1))
        assert(e.message.contains("'}'"), e.message)
      case Right(m) => fail(s"unexpected success: $m")

  test("error: bad token inside a member"):
    parser.parse("target C\nreactor R {\n  input x: int\n  timer t(0, ?)\n}") match
      case Left(e) =>
        assertEquals((e.line, e.column), (4, 14))
        assertEquals(e.lineText, "  timer t(0, ?)")
        assert(e.show.contains("^"))
      case Right(m) => fail(s"unexpected success: $m")

  test("error: unterminated code block"):
    parser.parse("reactor R {\n  reaction(a) {= x;\n}") match
      case Left(e)  => assertEquals(e.line, 3)
      case Right(m) => fail(s"unexpected success: $m")

  test("error: instantiation without new"):
    parser.parse("reactor R {\n  a = Foo()\n}") match
      case Left(e) =>
        assertEquals((e.line, e.column), (2, 7))
        assert(e.message.contains("'new'"), e.message)
      case Right(m) => fail(s"unexpected success: $m")
