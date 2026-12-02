package reactors

import cats.effect.IO
import cats.effect.testkit.TestControl
import cats.syntax.all.*
import munit.{CatsEffectSuite, ScalaCheckEffectSuite}
import org.scalacheck.effect.PropF
import org.scalacheck.{Gen, Prop}
import reactors.RandomNetworks.*

/** Properties of random reactor networks: model-based (runtime vs. reference simulator),
  * determinism under parallel workers, and independence of logical results from physical time.
  */
class NetworkPropertySuite extends CatsEffectSuite with ScalaCheckEffectSuite:

  override def scalaCheckTestParameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(150).withMaxSize(8)

  private val timeout = 40.ms
  private val fast = RunConfig(fast = true, timeout = Some(timeout))

  private def outputs(r: RunResult, spec: NetSpec): Map[Int, Vector[(Tag, Int)]] =
    spec.nodes.indices
      .map(j => j -> r.valuesOf(s"main.n$j.out").map((t, v) => t -> v.asInstanceOf[Int]))
      .filter(_._2.nonEmpty)
      .toMap

  test("runtime output equals the reference simulator"):
    PropF.forAllF(genNet()) { spec =>
      Runtime.run(RNet(spec), fast).map { r =>
        val (got, exp) = (outputs(r, spec), simulate(spec, timeout.toNanos))
        def show(m: Map[Int, Vector[(Tag, Int)]], j: Int) =
          m.getOrElse(j, Vector.empty).map((t, v) => s"$t $v").mkString("\n")
        spec.nodes.indices.foreach(j => assertEquals(show(got, j), show(exp, j), s"n$j in $spec"))
      }
    }

  test("parallel workers give the same trace as one worker"):
    PropF.forAllF(genNet(), Gen.oneOf(2, 4, 8)) { (spec, workers) =>
      (Runtime.run(RNet(spec), fast), Runtime.run(RNet(spec), fast.copy(workers = workers)))
        .parMapN((seq, par) => assertEquals(par.trace, seq.trace, spec.toString))
    }

  test("real-time mode under a virtual clock gives the same trace as fast mode"):
    PropF.forAllF(genNet(maxNodes = 5)) { spec =>
      for
        f <- Runtime.run(RNet(spec), fast)
        rt <- TestControl.executeEmbed(Runtime.run(RNet(spec), RunConfig(timeout = Some(timeout))))
      yield
        assertEquals(rt.trace, f.trace, spec.toString)
        assertEquals(rt.finalTag, f.finalTag)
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
          val node = asm.reactions.map(_.reaction.owner.name.drop(1).toInt)
          assertEquals(asm.reactions.map(r => r.level), node.map(lv), spec.toString)
          assertEquals(asm.precedence.map((a, b) => node(a) -> node(b)).toSet, undelayed(spec))
    }

  property("a cycle of undelayed connections is a causality loop"):
    Prop.forAllNoShrink(Gen.choose(1, 6)) { n =>
      val ring = (0 until n).map(i => Edge(i, (i + 1) % n, None)).toVector
      val spec = NetSpec(Vector.tabulate(n)(_ => NodeSpec(None, pure = false)), ring)
      val e = intercept[AssemblyError](Assembly.of(RNet(spec)))
      assert(e.getMessage.contains("causality loop"), e.getMessage)
    }

  property("the same cycle with one delayed edge assembles"):
    Prop.forAllNoShrink(Gen.choose(1, 6), Gen.choose(0L, 5L)) { (n, d) =>
      val ring = (0 until n).map(i => Edge(i, (i + 1) % n, Option.when(i == n - 1)(d))).toVector
      val spec = NetSpec(Vector.tabulate(n)(_ => NodeSpec(None, pure = false)), ring)
      assertEquals(Assembly.of(RNet(spec)).reactions.size, n)
    }
