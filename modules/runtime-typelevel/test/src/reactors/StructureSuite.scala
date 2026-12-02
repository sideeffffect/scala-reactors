package reactors

import reactors.typelevel.Runtime

import munit.CatsEffectSuite

final class Src(idx: Int) extends Reactor:
  val out = output[Int]
  reaction(startup).effects(out)(out.set(idx))

final class Gather(width: Int) extends Reactor:
  val in = multiInput[Int](width)
  val sum = output[Int]
  reaction(in).effects(sum)(sum.set(in.values.flatten.sum))

final class Node(idx: Int, n: Int) extends Reactor:
  val in = multiInput[Int](n)
  val out = multiOutput[Int](n)
  val got = output[String]
  reaction(startup).effects(out)((0 until n).foreach(j => out(j).set(10 * idx + j)))
  reaction(in).effects(got)(got.set(in.values.flatten.mkString(",")))

final class Modal extends Reactor:
  val next = input[Unit]
  val out = output[String]
  val one = initialMode
  val two = mode
  inMode(one) {
    val t = timer(Duration.Zero, 100.ms)
    reaction(t).effects(out)(out.set("one"))
    reaction(next).effects(two.reset)(setMode(two))
  }
  inMode(two) {
    val t = timer(Duration.Zero, 100.ms)
    reaction(t).effects(out)(out.set("two"))
    reaction(next).effects(one.history)(setMode(one))
  }

final class ModeTop extends Reactor:
  val m = child(Modal())
  val t = timer(250.ms, 250.ms)
  reaction(t).effects(m.next)(m.next.set(()))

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
  private val fast = RunConfig(fast = true, timeout = Some(1.sec))

  test("bank to multiport, bank-major order"):
    final class Top extends Reactor:
      val b = bank(4)(Src(_))
      val g = child(Gather(4))
      connect(b.ports(_.out), g.in)
    Runtime.run(Top(), fast).map(r => assertEquals(r.valuesOf("main.g.sum").map(_._2), Vector(6)))

  test("interleaved builds a full mesh: channel = peer"):
    final class Top extends Reactor:
      val nodes = bank(2)(Node(_, 2))
      connect(nodes.ports(_.out), interleaved(nodes.ports(_.in)))
    Runtime.run(Top(), fast).map { r =>
      assertEquals(r.valuesOf("main.nodes[0].got").map(_._2), Vector("0,10"))
      assertEquals(r.valuesOf("main.nodes[1].got").map(_._2), Vector("1,11"))
    }

  test("broadcast repeats the left side"):
    final class Top extends Reactor:
      val s = child(Src(7))
      val g = child(Gather(3))
      broadcast(s.out, g.in)
    Runtime.run(Top(), fast).map(r => assertEquals(r.valuesOf("main.g.sum").map(_._2), Vector(21)))

  test("modes: history keeps local time, reset restarts timers"):
    Runtime.run(ModeTop(), RunConfig(fast = true, timeout = Some(800.ms))).map { r =>
      val got = r.valuesOf("main.m.out").map((t, v) => (t.time / 1000000L, t.microstep, v))
      assertEquals(
        got,
        Vector(
          (0L, 0L, "one"),
          (100L, 0L, "one"),
          (200L, 0L, "one"),
          (250L, 1L, "two"),
          (350L, 0L, "two"),
          (450L, 0L, "two"),
          (550L, 0L, "one"),
          (650L, 0L, "one"),
          (750L, 0L, "one"),
          (750L, 1L, "two")
        )
      )
    }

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
