package reactors

import reactors.typelevel.Runtime

import munit.CatsEffectSuite

class RuntimeSuite extends CatsEffectSuite:

  private val fast = RunConfig(fast = true, timeout = Some(3.sec))

  private def ms(n: Long) = Tag(n * 1000000L, 0)
  private def at(t: Long, m: Long) = Tag(t, m)

  test("timer, connections and state: values flow at the same tag"):
    Runtime.run(Pipeline(None), fast).map { r =>
      assertEquals(
        r.valuesOf("main.d.out"),
        Vector(0 -> 2, 1 -> 4, 2 -> 6, 3 -> 8).map((s, v) => Tag(s * 1000000000L, 0) -> v)
      )
      assertEquals(r.finalTag, Tag(3000000000L, 0))
    }

  test("after delay shifts the tag; after 0 adds one microstep"):
    for
      a <- Runtime.run(Pipeline(Some(10.ms)), fast)
      b <- Runtime.run(Pipeline(Some(Duration.Zero)), fast)
    yield
      assertEquals(a.valuesOf("main.d.out").head, ms(10) -> 2)
      assertEquals(b.valuesOf("main.d.out").head, at(0, 1) -> 2)

  test("last write wins in reaction order"):
    final class Two extends Reactor:
      val out = output[Int]
      val t = timer()
      reaction(t).effects(out)(out.set(1))
      reaction(t).effects(out)(out.set(2))
    final class Top extends Reactor:
      val two = child(Two())
      val s = child(Sink())
      connect(two.out, s.in)
      val seen = output[Int]
      reaction(two.out).effects(seen)(seen.set(two.out.get))
    Runtime.run(Top(), fast).map(r => assertEquals(r.valuesOf("main.seen").map(_._2), Vector(2)))

  test("pure reactions: same results as imperative ones"):
    final class Top extends Reactor:
      val c = child(Counter())
      val d = child(PureDoubler())
      connect(c.out, d.in)
    Runtime.run(Top(), fast).map { r =>
      assertEquals(r.valuesOf("main.d.out").map(_._2), Vector(2, 4, 6, 8))
    }

  test("causality loop is rejected with the cycle"):
    final class Cyc extends Reactor:
      val in = input[Int]
      val out = output[Int]
      reaction(in).effects(out)(out.set(in.get))
    final class Top extends Reactor:
      val a = child(Cyc())
      val b = child(Cyc())
      connect(a.out, b.in)
      connect(b.out, a.in)
    val e = intercept[AssemblyError](Assembly.of(Top()))
    assert(e.getMessage.contains("causality loop"), e.getMessage)
    assert(e.getMessage.contains("main.a.reaction_1"), e.getMessage)

  test("a reaction that feeds its own trigger through a connection is a causality loop"):
    final class Echo extends Reactor:
      val in = input[Int]
      val out = output[Int]
      reaction(in).effects(out)(out.set(in.get))
    final class Top extends Reactor:
      val e = child(Echo())
      connect(e.out, e.in)
    val e = intercept[AssemblyError](Assembly.of(Top()))
    assert(e.getMessage.contains("causality loop: main.e.reaction_1"), e.getMessage)

  test("a logical delay breaks the loop"):
    final class Ping extends Reactor:
      val in = input[Int]
      val out = output[Int]
      reaction(startup).effects(out)(out.set(0))
      reaction(in).effects(out)(if in.get < 3 then out.set(in.get + 1))
    final class Top extends Reactor:
      val a = child(Ping())
      val b = child(Ping())
      connect(a.out, b.in, Duration.Zero)
      connect(b.out, a.in)
    Runtime.run(Top(), fast).map { r =>
      assertEquals(r.valuesOf("main.b.out").map(_._2), Vector(0, 2))
    }

  test("reading an undeclared port fails"):
    final class Bad extends Reactor:
      val in = input[Int]
      val out = output[Int]
      reaction(startup)(out.set(1))
    Runtime.run(Bad(), fast).attempt.map { r =>
      assert(r.left.exists(_.getMessage.contains("not among its effects")), r.toString)
    }
