package reactors

import reactors.typelevel.Runtime

import cats.effect.IO
import cats.effect.testkit.TestControl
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

  test("logical action with zero delay advances the microstep"):
    final class Self extends Reactor:
      val out = output[Int]
      val a = logicalAction[Int]()
      val n = state(0)
      reaction(startup, a).effects(a, out) {
        n.update(_ + 1)
        out.set(n.get)
        if n.get < 5 then a.schedule(n.get)
      }
    Runtime.run(Self(), fast).map { r =>
      assertEquals(r.valuesOf("main.out").map(_._1), (0L to 4L).map(at(0, _)).toVector)
    }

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
    final class Loop extends Reactor:
      val in = input[Int]
      val out = output[Int]
      reaction(in).effects(out)(out.set(in.get))
    final class Top extends Reactor:
      val a = child(Loop())
      val b = child(Loop())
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
    final class Loop extends Reactor:
      val in = input[Int]
      val out = output[Int]
      reaction(startup).effects(out)(out.set(0))
      reaction(in).effects(out)(if in.get < 3 then out.set(in.get + 1))
    final class Top extends Reactor:
      val a = child(Loop())
      val b = child(Loop())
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

  test("stop request: shutdown at the next microstep"):
    final class Stopper extends Reactor:
      val out = output[String]
      val t = timer(Duration.Zero, 1.sec)
      reaction(t)(if elapsed == 1.sec then requestStop())
      reaction(shutdown).effects(out)(out.set(s"bye $elapsedTag"))
    Runtime.run(Stopper(), RunConfig(fast = true)).map { r =>
      assertEquals(r.finalTag, Tag(1000000000L, 1))
      assertEquals(r.valuesOf("main.out").map(_._2), Vector("bye (1000000000, 1)"))
    }

  test("starvation ends the run one microstep after the last tag"):
    final class Once extends Reactor:
      val t = timer(5.ms)
      reaction(t)(())
    Runtime.run(Once(), RunConfig(fast = true)).map(r => assertEquals(r.finalTag, at(5000000, 1)))

  test("min_spacing defer: 100, 99, 101 ms become 100, 110, 120 ms"):
    final class Spaced extends Reactor:
      val a = logicalAction[Int](Duration.Zero, Some(10.ms))
      val out = output[Int]
      reaction(startup).effects(a) {
        a.schedule(1, 100.ms)
        a.schedule(2, 99.ms)
        a.schedule(3, 101.ms)
      }
      reaction(a).effects(out)(out.set(a.get))
    Runtime.run(Spaced(), fast).map { r =>
      assertEquals(r.valuesOf("main.out"), Vector(ms(100) -> 1, ms(110) -> 2, ms(120) -> 3))
    }

  test("min_spacing update: LastTimeUpdate gives one event at 301 ms"):
    final class Upd extends Reactor:
      val a = logicalAction[Int](101.ms, Some(300.ms), Policy.Update)
      val t = timer(Duration.Zero, 100.ms)
      val n = state(0)
      val out = output[Int]
      reaction(t).effects(a) {
        if n.get < 3 then a.schedule(n.get)
        n.update(_ + 1)
      }
      reaction(a).effects(out)(out.set(a.get))
    Runtime.run(Upd(), RunConfig(fast = true, timeout = Some(1.sec))).map { r =>
      assertEquals(r.valuesOf("main.out"), Vector(ms(301) -> 2))
    }

  test("min_spacing drop keeps the first event"):
    final class Drop extends Reactor:
      val a = logicalAction[Int](Duration.Zero, Some(50.ms), Policy.Drop)
      val out = output[Int]
      reaction(startup).effects(a) {
        a.schedule(1, 10.ms)
        a.schedule(2, 20.ms)
      }
      reaction(a).effects(out)(out.set(a.get))
    Runtime.run(Drop(), fast).map(r => assertEquals(r.valuesOf("main.out"), Vector(ms(10) -> 1)))

  test("physical action fed from outside, under virtual time"):
    final class Phys extends Reactor:
      val a = physicalAction[String](5.ms)
      val out = output[String]
      reaction(a).effects(out)(out.set(s"${a.get}@${elapsed.show}"))
    val p = Phys()
    val prog = Runtime.start(p, RunConfig(keepalive = true, timeout = Some(1.sec))).use { run =>
      IO.sleep(scala.concurrent.duration.FiniteDuration(100, "ms")) *> run.schedule(p.a, "x") *>
        run.join
    }
    TestControl.executeEmbed(prog).map { r =>
      assertEquals(r.valuesOf("main.out").map(_._2), Vector("x@105 ms"))
      assertEquals(r.finalTag, ms(1000))
    }

  test("real-time mode waits for physical time (virtual clock)"):
    TestControl.executeEmbed(Runtime.run(Pipeline(None), RunConfig(timeout = Some(2.sec)))).map {
      r =>
        assertEquals(r.valuesOf("main.d.out").size, 3)
    }

  test("deadline handler runs when the reaction starts too late"):
    final class Late extends Reactor:
      val t = timer()
      val out = output[String]
      reaction(t).effects(out)(out.set("on time")).deadline(1.ns)(out.set("late"))
    // Real-time mode with a real clock: some lag always exists.
    Runtime
      .run(Late(), RunConfig())
      .map(r => assertEquals(r.valuesOf("main.out").map(_._2), Vector("late")))

  test("deadline is not violated in fast mode"):
    final class Early extends Reactor:
      val t = timer(10.sec)
      val out = output[String]
      reaction(t).effects(out)(out.set("on time")).deadline(1.sec)(out.set("late"))
    Runtime
      .run(Early(), RunConfig(fast = true))
      .map(r => assertEquals(r.valuesOf("main.out").map(_._2), Vector("on time")))
