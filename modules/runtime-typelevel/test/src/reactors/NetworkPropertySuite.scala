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
  * metamorphic (workers, virtual clock and scheduler seeds, banks, hierarchy, modes), and a graph
  * oracle for assembly.
  */
class NetworkPropertySuite extends CatsEffectSuite with ScalaCheckEffectSuite:

  override def scalaCheckTestParameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(150).withMaxSize(8)

  private val timeout = 40.ms
  private val fast = RunConfig(fast = true, timeout = Some(timeout))

  /** A value without `Shrink`: shrinking a plain `Int` leaves its generator's range. */
  private final case class Fixed[A](value: A)
  private def fixed[A](g: Gen[A]): Gen[Fixed[A]] = g.map(Fixed(_))

  /** Executions of node `j` as lines `tag rN value`, from a trace whose node prefix is `prefix`. */
  private def fired(trace: Vector[TraceEntry], prefix: String, spec: NetSpec): Map[Int, String] =
    spec.nodes.indices.map { j =>
      val p = s"$prefix.n$j."
      j -> trace
        .filter(_.reaction.startsWith(p))
        .map { e =>
          val r = e.reaction.stripPrefix(p).stripPrefix("reaction_").toInt - 1
          val v = e.writes.collectFirst { case (port, v) if port == p + "out" => v }
          s"${e.tag} r$r ${v.getOrElse("-")}"
        }
        .mkString("\n")
    }.toMap

  private def expected(spec: NetSpec, timeoutNs: Long): Map[Int, String] =
    val m = simulate(spec, timeoutNs)
    spec.nodes.indices.map(j => j -> m.getOrElse(j, Vector.empty).mkString("\n")).toMap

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

  /** `k` copies of the network in a bank, one level deeper. */
  private final class Banked(spec: NetSpec, k: Int) extends Reactor:
    val b: Bank[RNet] = bankNamed("b", k)(_ => RNet(spec))

  test("each member of a bank runs exactly like the network alone"):
    PropF.forAllF(genNet(maxNodes = 5), fixed(Gen.choose(1, 3))) { (spec, width) =>
      val k = width.value
      val top = Banked(spec, k)
      (Runtime.run(RNet(spec), fast), Runtime.run(top, fast)).mapN { (alone, banked) =>
        val exp = fired(alone.trace, "main", spec)
        top.b.members.foreach(m => assertEquals(fired(banked.trace, m.fqn, spec), exp, m.fqn))
      }
    }

  /** Two copies of the network in modes `a` (initial) and `b`; a reset transition at `switch`. */
  private final class Switched(spec: NetSpec, switch: Duration) extends Reactor:
    val a: Mode = modeNamed("a", initial = true)
    val b: Mode = modeNamed("b", initial = false)
    inMode(a) {
      childNamed("x", RNet(spec))
      val t = timerNamed("go", switch, None)
      reaction(t).effects(b.reset)(setMode(b))
    }
    inMode(b)(childNamed("y", RNet(spec)))

  /** Tag of an event that happens `rel` after entering a mode at `entry`: time adds; at the entry
    * time, microsteps also add.
    */
  private def shift(rel: Tag, entry: Tag): Tag =
    if rel.time == 0 then Tag(entry.time, entry.microstep + rel.microstep)
    else Tag(entry.time + rel.time, rel.microstep)

  test("modes: the old mode stops at the switch, the new one starts fresh at the next microstep"):
    PropF.forAllF(genNet(maxNodes = 5), fixed(Gen.choose(1L, 30L))) { (spec, s) =>
      val switch = s.value.ms
      val entry = Tag(switch.toNanos, 1)
      val before = Ordering[Tag].lt(_, entry)
      (Runtime.run(RNet(spec), fast), Runtime.run(Switched(spec, switch), fast)).mapN {
        (alone, modal) =>
          val prefix = alone.trace.filter(e => before(e.tag))
          assertEquals(fired(modal.trace, "main.x", spec), fired(prefix, "main", spec), "mode a")
          val rest = simulate(spec, timeout.toNanos - switch.toNanos).map((j, fs) =>
            j -> fs.map(f => f.copy(tag = shift(f.tag, entry))).mkString("\n")
          )
          val exp = spec.nodes.indices.map(j => j -> rest.getOrElse(j, "")).toMap
          assertNodes(fired(modal.trace, "main.y", spec), exp, spec)
      }
    }

  /** Modes `a` (initial) and `b`, each with a copy of the network: reset to `b` at `s1`, back to
    * `a` with history at `s2`.
    */
  private final class Toggled(spec: NetSpec, s1: Duration, s2: Duration) extends Reactor:
    val a: Mode = modeNamed("a", initial = true)
    val b: Mode = modeNamed("b", initial = false)
    inMode(a) {
      childNamed("x", RNet(spec))
      val go = timerNamed("go", s1, None)
      reaction(go).effects(b.reset)(setMode(b))
    }
    inMode(b) {
      childNamed("y", RNet(spec))
      val back = timerNamed("back", s2 - s1, None)
      reaction(back).effects(a.history)(setMode(a))
    }

  test("modes: history entry resumes the old mode with its local time frozen while inactive"):
    PropF.forAllF(genNet(maxNodes = 5), fixed(Gen.choose(1L, 20L)), fixed(Gen.choose(1L, 15L))) {
      (spec, s1ms, gap) =>
        val (s1, s2) = (s1ms.value.ms, (s1ms.value + gap.value).ms)
        val away = (s2.toNanos - s1.toNanos)
        val lt = Ordering[Tag].lt
        val limit = Tag(timeout.toNanos, 0)
        (Runtime.run(RNet(spec), fast), Runtime.run(Toggled(spec, s1, s2), fast)).mapN {
          (alone, modal) =>
            val x = modal.trace.filter(_.reaction.startsWith("main.x."))
            // Before the switch: the plain run.
            val before = (e: TraceEntry) => lt(e.tag, Tag(s1.toNanos, 1))
            assertEquals(
              fired(x.filter(before), "main.x", spec),
              fired(alone.trace.filter(before), "main", spec),
              "before"
            )
            // While inactive: nothing.
            val inactive = x.filter(e => !before(e) && e.tag.time < s2.toNanos)
            assertEquals(inactive, Vector.empty, "inactive")
            // After the instant of re-entry: the plain run after s1, shifted by the time away.
            // Events at the switch instants themselves are not compared.
            val after = x.filter(_.tag.time > s2.toNanos)
            val exp = alone.trace
              .filter(_.tag.time > s1.toNanos)
              .map(e => e.copy(tag = Tag(e.tag.time + away, e.tag.microstep)))
              .filterNot(e => lt(limit, e.tag))
            assertEquals(fired(after, "main.x", spec), fired(exp, "main", spec), s"after\n$spec")
        }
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
