package reactors

import reactors.typelevel.Runtime

import cats.effect.IO
import cats.effect.testkit.TestControl
import cats.syntax.all.*
import munit.{CatsEffectSuite, ScalaCheckEffectSuite}
import org.scalacheck.effect.PropF
import org.scalacheck.{Gen, Prop, Shrink}
import reactors.RandomNetworks.{*, given}

import java.util.Base64

/** Properties of random reactor networks: model-based (runtime vs. reference simulator),
  * metamorphic (workers, virtual clock and scheduler seeds, deadlines), and a graph oracle for
  * assembly.
  */
class NetworkPropertySuite extends CatsEffectSuite with ScalaCheckEffectSuite:

  override def scalaCheckTestParameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(150).withMaxSize(8)

  private val timeout = 40.ms
  private val fast = RunConfig(fast = true, timeout = Some(timeout))

  /** A value without `Shrink`: shrinking a plain `Int` leaves its generator's range. */
  private final case class Fixed[A](value: A)
  private def fixed[A](g: Gen[A]): Gen[Fixed[A]] = g.map(Fixed(_))

  private def assertNodes(got: Map[Int, String], exp: Map[Int, String], spec: NetSpec): Unit =
    exp.keys.toVector.sorted.foreach(j => assertEquals(got(j), exp(j), s"n$j in $spec"))

  test("runtime executions equal the reference simulator"):
    PropF.forAllF(genNet()) { spec =>
      Runtime.run(RNet(spec), fast).map { r =>
        assertNodes(fired(r.trace, "main", spec), expected(spec, timeout.toNanos), spec)
      }
    }

  test("parallel workers give the same trace as one worker"):
    PropF.forAllF(genNet(), fixed(Gen.oneOf(2, 4, 8))) { (spec, w) =>
      val workers = w.value
      (Runtime.run(RNet(spec), fast), Runtime.run(RNet(spec), fast.copy(workers = workers)))
        .parMapN((seq, par) => assertEquals(par.trace, seq.trace, spec.toString))
    }

  /** Scheduler settings; no `Shrink`, so a failure keeps them as generated. */
  private final case class Sched(workers: Int, seed: String)

  /** `TestControl` seeds are Base64 of a decimal `Long`; the seed permutes tasks that are ready at
    * the same virtual time.
    */
  private val genSched: Gen[Sched] =
    for
      w <- Gen.oneOf(1, 2, 4)
      l <- Gen.long
    yield Sched(w, Base64.getEncoder.encodeToString(l.toString.getBytes))

  test("real time under a virtual clock: same trace as fast mode, for any scheduler seed"):
    PropF.forAllF(genNet(maxNodes = 5), genSched) { (spec, sched) =>
      val rtCfg = RunConfig(timeout = Some(timeout), workers = sched.workers)
      for
        f <- Runtime.run(RNet(spec), fast)
        rt <- TestControl.executeEmbed(Runtime.run(RNet(spec), rtCfg), seed = Some(sched.seed))
      yield
        assertEquals(rt.trace, f.trace, s"$sched\n$spec")
        assertEquals(rt.finalTag, f.finalTag)
    }

  test("deadlines are never missed when the runtime keeps up with a virtual clock"):
    PropF.forAllF(genNet(maxNodes = 5), fixed(Gen.choose(0L, 5L))) { (spec, d) =>
      val net = RNet(spec, deadline = Some(d.value.ms))
      val rtCfg = RunConfig(timeout = Some(timeout))
      for
        plain <- Runtime.run(RNet(spec), fast)
        rt <- TestControl.executeEmbed(Runtime.run(net, rtCfg))
      yield
        assert(!rt.trace.exists(_.writes.exists(_._2 == RNode.Late)), spec.toString)
        assertEquals(rt.trace, plain.trace, spec.toString)
    }

  property("levels respect every precedence edge, reactions are sorted by level"):
    Prop.forAll(genNet()) { spec =>
      val asm = Assembly.of(RNet(spec))
      val lv = asm.reactions.map(_.level)
      asm.precedence.foreach((a, b) => assert(lv(a) < lv(b), s"$a -> $b\n$spec"))
      assertEquals(lv, lv.sorted)
      assertEquals(asm.reactions.map(_.rid), asm.reactions.indices.toVector)
    }

  property("assembly agrees with the graph oracle: loops, levels, precedence edges"):
    Prop.forAll(genNet(loops = true)) { spec =>
      val got = scala.util.Try(Assembly.of(RNet(spec)))
      expectedLevels(spec) match
        case None =>
          val msg = got.failed.map(_.getMessage).getOrElse("no error")
          assert(msg.contains("causality loop"), s"$msg\n$spec")
        case Some(lv) =>
          val asm = got.fold(e => fail(s"${e.getMessage}\n$spec"), identity)
          val id = asm.reactions.map(r => r.reaction.owner.name.drop(1).toInt -> r.reaction.index)
          assertEquals(asm.reactions.map(_.level), id.map(lv), spec.toString)
          assertEquals(asm.precedence.map((a, b) => id(a) -> id(b)).toSet, precedence(spec))
    }

  property("the shrinker keeps every generator invariant and makes the spec smaller"):
    def size(s: NetSpec) = s.nodes.size + s.edges.size + s.nodes.map(_.reactions.size).sum
    val gen = Gen.prob(0.5).flatMap(loops => genNet(loops = loops).map(loops -> _))
    Prop.forAllNoShrink(gen) { (loops, spec) =>
      assert(valid(spec, loops), spec.toString)
      Shrink.shrink(spec).take(40).foreach { s =>
        assert(valid(s, loops), s"$s\nfrom $spec")
        assert(s != spec && size(s) <= size(spec), s"$s\nfrom $spec")
        if !loops then Assembly.of(RNet(s)): Unit
      }
    }

  property("a cycle of undelayed connections is a causality loop"):
    Prop.forAllNoShrink(Gen.choose(1, 6)) { n =>
      val ring = (0 until n).map(i => Edge(i, (i + 1) % n, None)).toVector
      val spec = NetSpec(Vector.tabulate(n)(_ => ringNode), ring)
      val e = intercept[AssemblyError](Assembly.of(RNet(spec)))
      assert(e.getMessage.contains("causality loop"), e.getMessage)
    }

  property("the same cycle with one delayed edge assembles"):
    Prop.forAllNoShrink(Gen.choose(1, 6), Gen.choose(0L, 5L)) { (n, d) =>
      val ring = (0 until n).map(i => Edge(i, (i + 1) % n, Option.when(i == n - 1)(d))).toVector
      val spec = NetSpec(Vector.tabulate(n)(_ => ringNode), ring)
      assertEquals(Assembly.of(RNet(spec)).reactions.size, n)
    }

  private def ringNode =
    NodeSpec(None, None, Vector(RSpec(Vector(0), timer = false, false, pure = false, false)))
