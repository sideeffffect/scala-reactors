package reactors

import reactors.typelevel.Runtime

import munit.CatsEffectSuite

final class Src(idx: Int) extends Reactor:
  val out = output[Int]
  reaction(startup).effects(out)(out.set(idx))

final class Work(idx: Int) extends Reactor:
  val in = input[Int]
  val out = output[Int]
  reaction(in).effects(out)(
    out.set((1 to 1000).foldLeft(in.get + idx)((a, b) => (a * 31 + b) % 1000003))
  )

final class Fan(n: Int) extends Reactor:
  val t = timer(Duration.Zero, 1.ms)
  val tick = output[Int]
  val count = state(0)
  val ws = bank(n)(Work(_))
  val sum = output[Int]
  reaction(t).effects(ws.ports(_.in)) {
    count.update(_ + 1)
    ws.members.foreach(_.in.set(count.get))
  }
  reaction(ws.ports(_.out)).effects(sum)(sum.set(ws.members.map(_.out.get).sum))

class StructureSuite extends CatsEffectSuite:

  test("levels: parallel and sequential runs give the same trace"):
    val cfg = RunConfig(fast = true, timeout = Some(20.ms))
    for
      seq <- Runtime.run(Fan(8), cfg)
      par <- Runtime.run(Fan(8), cfg.copy(workers = 4))
      par2 <- Runtime.run(Fan(8), cfg.copy(workers = 8))
    yield
      assertEquals(par.trace, seq.trace)
      assertEquals(par2.trace, seq.trace)
      assertEquals(seq.valuesOf("main.sum").size, 21)

  test("assembly: levels and precedence edges"):
    val asm = Assembly.of(Pipeline(None))
    val byName = asm.reactions.map(ri => ri.reaction.fqn -> ri.level).toMap
    assertEquals(byName("main.c.reaction_1"), 0)
    assertEquals(byName("main.d.reaction_1"), 1)
    assertEquals(byName("main.s.reaction_1"), 2)
    assertEquals(asm.precedence.size, 2)

  test("assembly: two sources for one port are rejected"):
    final class Top extends Reactor:
      val a = child(Src(1))
      val b = child(Src(2))
      val s = child(Sink())
      connect(a.out, s.in)
      connect(b.out, s.in)
    val e = intercept[AssemblyError](Assembly.of(Top()))
    assert(e.getMessage.contains("2 sources"), e.getMessage)

  test("assembly: connection direction is checked"):
    final class Top extends Reactor:
      val a = child(Src(1))
      val s = child(Sink())
      connect(s.in, a.out)
    val e = intercept[AssemblyError](Assembly.of(Top()))
    assert(e.getMessage.contains("cannot be a source"), e.getMessage)

  test("metadata: names, types and body source are captured"):
    val d = Doubler()
    assertEquals(d.in.name, "in")
    assertEquals(d.in.typeName, "Int")
    val r = d.decls.collectFirst { case Decl.ReactionDecl(r) => r }.get
    assertEquals(r.body.source, "out.set(in.get * 2)")
    val p = PureDoubler()
    val pr = p.decls.collectFirst { case Decl.ReactionDecl(r) => r }.get
    assert(pr.body.source.startsWith("v =>"), pr.body.source)
    val c = Counter()
    val st = c.decls.collectFirst { case Decl.StateDecl(s) => s }.get
    assertEquals((st.name, st.typeName, st.initSource), ("count", "Int", "0"))

  test("Code.dedent keeps relative indentation of a block that starts on its own line"):
    val src = "\n    for i <- 0 until 2 do\n      f(i)\n    g()\n  "
    assertEquals(Code.dedent(src), "for i <- 0 until 2 do\n  f(i)\ng()")
    assertEquals(Code.dedent("x = 1\n    y = 2\n    z = 3"), "x = 1\ny = 2\nz = 3")
