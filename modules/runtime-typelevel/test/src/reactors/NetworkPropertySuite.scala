package reactors

import reactors.typelevel.Runtime

import cats.effect.IO
import cats.effect.testkit.TestControl
import cats.syntax.all.*
import munit.{CatsEffectSuite, ScalaCheckEffectSuite}
import org.scalacheck.effect.PropF
import org.scalacheck.Gen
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

  private def assertNodes(got: Map[Int, String], exp: Map[Int, String], spec: NetSpec): Unit =
    exp.keys.toVector.sorted.foreach(j => assertEquals(got(j), exp(j), s"n$j in $spec"))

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
