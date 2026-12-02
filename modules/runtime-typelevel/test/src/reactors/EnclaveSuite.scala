package reactors

import reactors.typelevel.Runtime

import cats.effect.syntax.all.*
import munit.CatsEffectSuite

/** Enclaves: own event queue and clock; tags across enclaves stay deterministic. */
class EnclaveSuite extends CatsEffectSuite:

  private val fast = RunConfig(fast = true, timeout = Some(1.sec))
  private def ms(n: Long) = Tag(n * 1000000L, 0)

  final class ESrc(period: Duration) extends Reactor:
    val t = timer(Duration.Zero, period)
    val n = state(0)
    val out = output[Int]
    reaction(t).effects(out) {
      n.update(_ + 1)
      out.set(n.get)
    }

  final class ESnk extends Reactor:
    val in = input[Int]
    val seen = output[Int]
    reaction(in).effects(seen)(seen.set(in.get))

  /** Source and sink; each may be an enclave. */
  final class Top(srcEnclave: Boolean, snkEnclave: Boolean, after: Option[Duration])
      extends Reactor:
    val s = if srcEnclave then enclave(ESrc(100.ms)) else child(ESrc(100.ms))
    val k = if snkEnclave then enclave(ESnk()) else child(ESnk())
    after.fold(connect(s.out, k.in))(d => connect(s.out, k.in, d))

  private def seen(cfg: RunConfig, top: Top) = Runtime.run(top, cfg).map(_.valuesOf("main.k.seen"))

  test("fast mode: enclaves give the same tags and values as one enclave"):
    for
      ref <- seen(fast, Top(false, false, None))
      a <- seen(fast, Top(true, false, None))
      b <- seen(fast, Top(false, true, None))
      c <- seen(fast, Top(true, true, None))
    yield
      assertEquals(ref.size, 11)
      assertEquals(a, ref)
      assertEquals(b, ref)
      assertEquals(c, ref)

  test("fast mode: delayed and microstep connections between enclaves"):
    for
      d <- seen(fast, Top(true, false, Some(50.ms)))
      z <- seen(fast, Top(false, true, Some(Duration.Zero)))
    yield
      assertEquals(d.take(2), Vector(ms(50) -> 1, ms(150) -> 2))
      assertEquals(z.take(2), Vector(Tag(0, 1) -> 1, Tag(100000000L, 1) -> 2))

  test("real time: values and tags match fast mode"):
    val cfg = RunConfig(timeout = Some(300.ms))
    for
      ref <- seen(cfg.copy(fast = true), Top(false, false, Some(10.ms)))
      rt <- seen(cfg, Top(true, true, Some(10.ms)))
    yield assertEquals(rt, ref)

  test("real time: enclaves stop at the first requested stop tag (C EnclaveRequestStop)"):
    final class Stopper(at: Duration) extends Reactor:
      val t = timer(at)
      val stopped = output[Long]
      reaction(t)(requestStop())
      reaction(shutdown).effects(stopped)(stopped.set(tag.microstep))
    final class Main extends Reactor:
      val s1 = enclave(Stopper(500.ms))
      val s2 = enclave(Stopper(50.ms))
    Runtime.run(Main(), RunConfig(timeout = Some(1.sec))).map { r =>
      assertEquals(r.finalTag, Tag(50000000L, 1))
      assertEquals(r.valuesOf("main.s1.stopped").map(_._1), Vector(Tag(50000000L, 1)))
      assertEquals(r.valuesOf("main.s2.stopped").map(_._1), Vector(Tag(50000000L, 1)))
    }

  test("a cycle between enclaves with a delay runs"):
    final class Ping extends Reactor:
      val in = input[Int]
      val out = output[Int]
      reaction(startup).effects(out)(out.set(0))
      reaction(in).effects(out)(if in.get < 3 then out.set(in.get + 1))
    final class Main extends Reactor:
      val a = enclave(Ping())
      val b = enclave(ESnk())
      val c = enclave(Ping())
      connect(a.out, c.in, 10.ms)
      connect(c.out, a.in, 10.ms)
    Runtime.run(Main(), fast).map { r =>
      assertEquals(r.valuesOf("main.a.out").map(_._1), Vector(ms(0), ms(10), ms(20), ms(30)))
    }

  test("fast mode: parallel repeated runs give the same trace (coordination races)"):
    final class Ping extends Reactor:
      val in = input[Int]
      val out = output[Int]
      reaction(startup).effects(out)(out.set(0))
      reaction(in).effects(out)(if in.get < 3 then out.set(in.get + 1))
    final class Cycle extends Reactor:
      val a = enclave(Ping())
      val c = enclave(Ping())
      connect(a.out, c.in, 10.ms)
      connect(c.out, a.in, 10.ms)
    def trace(r: Reactor) = Runtime.run(r, fast).map(_.trace.map(_.toString))
    for
      ref <- trace(Cycle()).both(trace(Top(true, true, None)))
      runs <- (1 to 100).toList.parTraverseN(8)(_ =>
        trace(Cycle()).both(trace(Top(true, true, None)))
      )
    yield runs.foreach(r => assertEquals(r, ref))

  test("a zero-delay cycle between enclaves is rejected"):
    final class Echo extends Reactor:
      val in = input[Int]
      val out = output[Int]
      reaction(in).effects(out)(out.set(in.get))
    final class Main extends Reactor:
      val a = enclave(Echo())
      val b = enclave(Echo())
      connect(a.out, b.in)
      connect(b.out, a.in)
    val e = intercept[AssemblyError](Assembly.of(Main()))
    assert(e.getMessage.contains("zero-delay cycle between enclaves"), e.getMessage)

  test("a reaction cannot use a port of another enclave"):
    final class Main extends Reactor:
      val k = enclave(ESnk())
      reaction(startup).effects(k.in)(k.in.set(1))
    val e = intercept[AssemblyError](Assembly.of(Main()))
    assert(e.getMessage.contains("another enclave"), e.getMessage)
