package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.Prop.propBoolean
import org.scalacheck.{Gen, Prop, Shrink}
import reactors.*
import reactors.RandomNetworks.{*, given}
import reactors.features.{Steps, World}

import scala.util.Try

/** Reactors and properties of `features/004-precedence-and-levels`. */
object PrecedenceSteps:

  final class ThreeOnStartup extends Reactor:
    reaction(startup)(())
    reaction(startup)(())
    reaction(startup)(())

  final class OneOnStartup extends Reactor:
    reaction(startup)(())

  final class Unconnected extends Reactor:
    val a = child(OneOnStartup())
    val b = child(OneOnStartup())

  final class Writer extends Reactor:
    val out = output[Int]
    reaction(startup).effects(out)(out.set(1))

  /** Triggered by a timer; reads `in` only as a source. */
  final class UsesReader extends Reactor:
    val in = input[Int]
    val t = timer()
    reaction(t).uses(in)(())

  final class UsesTop extends Reactor:
    val w = child(Writer())
    val r = child(UsesReader())
    connect(w.out, r.in)

  final class Echo extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(in).effects(out)(out.set(in.get))

  final class EchoRing extends Reactor:
    val a = child(Echo())
    val b = child(Echo())
    connect(a.out, b.in)
    connect(b.out, a.in)

  final class SelfEcho extends Reactor:
    val e = child(Echo())
    connect(e.out, e.in)

  final class Ping extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(startup).effects(out)(out.set(0))
    reaction(in).effects(out)(if in.get < 3 then out.set(in.get + 1))

  final class PingRing extends Reactor:
    val a = child(Ping())
    val b = child(Ping())
    connect(a.out, b.in, Duration.Zero)
    connect(b.out, a.in)

  /** LF `PhysicalConnectionCycle.lf`: `a.out ~> b.in`, `b.out -> a.in`. */
  final class PhysicalCycle extends Reactor:
    val a = child(Echo())
    val b = child(Echo())
    connectPhysical(a.out, b.in)
    connect(b.out, a.in)

  /** Two independent pass-through paths: `in1 -> p -> out1`, `in2 -> q -> out2`. */
  final class TwoPaths extends Reactor:
    val in1 = input[Int]
    val in2 = input[Int]
    val out1 = output[Int]
    val out2 = output[Int]
    val p = child(Echo())
    val q = child(Echo())
    connect(in1, p.in)
    connect(p.out, out1)
    connect(in2, q.in)
    connect(q.out, out2)

  /** `w -> m.in1`, `m.out1 -> e -> m.in2`: a loop of reactors (m, e, m), not of reactions. */
  final class FalseLoop extends Reactor:
    val w = child(Writer())
    val m = child(TwoPaths())
    val e = child(Echo())
    connect(w.out, m.in1)
    connect(m.out1, e.in)
    connect(e.out, m.in2)

  /** A composite with one path `in -> p -> out`, fed back from outside: a true loop. */
  final class OnePath extends Reactor:
    val in = input[Int]
    val out = output[Int]
    val p = child(Echo())
    connect(in, p.in)
    connect(p.out, out)

  final class TrueLoop extends Reactor:
    val m = child(OnePath())
    connect(m.out, m.in)

  /** One reaction outside modes, then one in each of two modes. */
  /** With `outsideLast`, the reaction outside modes is declared after the two modal ones. */
  final class TwoModes(outsideLast: Boolean = false) extends Reactor:
    val a = initialMode
    val b = mode
    if !outsideLast then reaction(startup)(())
    inMode(a)(reaction(startup)(()))
    inMode(b)(reaction(startup)(()))
    if outsideLast then reaction(startup)(())

  /** Mode `a` reads `inA` and writes `outB`; mode `b` (or `a` too, if `oneMode`) reads `inB` and
    * writes `outA`. Each reaction switches to the other mode; a 1 ms timer triggers both.
    */
  final class Flip(oneMode: Boolean) extends Reactor:
    val inA = input[Int]
    val inB = input[Int]
    val outA = output[Int]
    val outB = output[Int]
    val t = timer(Duration.Zero, 1.ms)
    val n = state(0)
    val a = initialMode
    val b = mode
    inMode(a)(reaction(t, inA).effects(outB, b.reset) {
      n.update(_ + 1)
      outB.set(n.get)
      setMode(b)
    })
    inMode(if oneMode then a else b)(reaction(t, inB).effects(outA, a.reset) {
      n.update(_ + 1)
      outA.set(n.get)
      setMode(a)
    })

  /** `m.outA -> m.inA`, `m.outB -> m.inB`: a loop through the two reactions of `m`. */
  final class FlipLoop(oneMode: Boolean) extends Reactor:
    val m = child(Flip(oneMode))
    connect(m.outA, m.inA)
    connect(m.outB, m.inB)

  /** Two echoes in modes `x` and `y` of the parent, connected in a ring outside modes. */
  /** lfc ModeLoop: mode `two` reads `in2` (declared first); mode `one` writes `out` at startup. */
  final class ModalAcrossLoop extends Reactor:
    val in2 = input[Int]
    val out = output[Int]
    val two = mode
    val one = initialMode
    inMode(two)(reaction(in2)(()))
    inMode(one)(reaction(startup).effects(out)(out.set(1)))

  /** `out` of the modal reactor goes through an echo back to its `in2`, without delay. */
  final class ModeLoop extends Reactor:
    val m = childNamed("m", ModalAcrossLoop())
    val e = childNamed("e", Echo())
    connect(m.out, e.in)
    connect(e.out, m.in2)

  final class EchoesInModes extends Reactor:
    val x = initialMode
    val y = mode
    private def in[R](m: Mode)(r: => R): R =
      val box = scala.collection.mutable.ArrayBuffer.empty[R]
      inMode(m)(box += r)
      box.head
    val a = in(x)(childNamed("a", Echo()))
    val b = in(y)(childNamed("b", Echo()))
    connect(a.out, b.in)
    connect(b.out, a.in)

  final class Work(idx: Int) extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(in).effects(out)(
      out.set((1 to 1000).foldLeft(in.get + idx)((a, b) => (a * 31 + b) % 1000003))
    )

  /** A bank of `n` workers fed by a 1 ms timer; their outputs are summed. */
  final class Fan(n: Int) extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val count = state(0)
    val ws = bank(n)(Work(_))
    val sum = output[Int]
    reaction(t).effects(ws.ports(_.in)) {
      count.update(_ + 1)
      ws.members.foreach(_.in.set(count.get))
    }
    reaction(ws.ports(_.out)).effects(sum)(sum.set(ws.members.map(_.out.get).sum))

  val timeout: Duration = 40.ms
  val fast: RunConfig = RunConfig(fast = true, timeout = Some(timeout))

  /** Random networks of the size the munit suites used (`maxSize` 8). */
  def nets(loops: Boolean = false): Gen[NetSpec] = Gen.resize(8, genNet(loops = loops))

  def ringNode: NodeSpec =
    NodeSpec(None, None, Vector(RSpec(Vector(0), timer = false, false, pure = false, false)))

  def ring(n: Int, delayed: Option[Long]): NetSpec =
    val edges = (0 until n).map(i => Edge(i, (i + 1) % n, delayed.filter(_ => i == n - 1))).toVector
    NetSpec(Vector.tabulate(n)(_ => ringNode), edges)

  def edgeNames(asm: Assembly): Vector[String] =
    def fqn(rid: Int) = asm.reactions(rid).reaction.fqn
    asm.precedence.map((a, b) => s"${fqn(a)} -> ${fqn(b)}")

  def checkProp(name: String, p: Prop, n: Int = PropertyCheck.DefaultMinSuccessfulTests): Unit =
    PropertyCheck.run(name, p, n).orThrow

/** Steps of `features/004-precedence-and-levels`. */
trait PrecedenceSteps extends World:
  import PrecedenceSteps.*

  private def assembly: Assembly = Assembly.of(program.get())

  Given("""a reactor with three reactions on startup""") { () =>
    program = Some(() => ThreeOnStartup())
  }

  Given("""two unconnected reactors with one reaction on startup each""") { () =>
    program = Some(() => Unconnected())
  }

  Given("""a writer connected to a reader that only uses the value""") { () =>
    program = Some(() => UsesTop())
  }

  Given("""two echo reactors in a ring, one connection physical""") { () =>
    program = Some(() => PhysicalCycle())
  }

  Given(
    """a composite with two independent paths, its first output fed back to its second input through a sibling"""
  ) { () =>
    program = Some(() => FalseLoop())
  }

  Given("""a composite with one path, its output connected to its own input""") { () =>
    program = Some(() => TrueLoop())
  }

  Given("""a reactor with one reaction on startup outside modes and one in each of two modes""") {
    () => program = Some(() => TwoModes())
  }

  Given(
    """a reactor with one reaction on startup in each of two modes and then one outside modes"""
  ) { () =>
    program = Some(() => TwoModes(outsideLast = true))
  }

  Given("""a reactor whose two reactions in two exclusive modes feed each other without delay""") {
    () => program = Some(() => FlipLoop(oneMode = false))
  }

  Given("""a reactor whose two reactions in one mode feed each other without delay""") { () =>
    program = Some(() => FlipLoop(oneMode = true))
  }

  Given(
    """two echo reactors in two different modes of their parent, connected in a ring without delay"""
  ) { () =>
    program = Some(() => EchoesInModes())
  }

  Given(
    """a modal reactor whose earlier reaction in one mode reads what its later reaction in another mode writes, through an echo reactor"""
  ) { () =>
    program = Some(() => ModeLoop())
  }

  Given("""two echo reactors connected in a ring without delay""") { () =>
    program = Some(() => EchoRing())
  }

  Given("""an echo reactor whose output is connected to its own input""") { () =>
    program = Some(() => SelfEcho())
  }

  Given("""two ping reactors in a ring, one connection after 0 ms""") { () =>
    program = Some(() => PingRing())
  }

  Given("""a fan of {int} workers behind a 1 ms timer""") { (n: Int) =>
    program = Some(() => Fan(n))
  }

  Then("""the precedence edges are {string}""") { (s: String) =>
    Steps.equal(edgeNames(assembly), s.split(", ").toVector, "precedence edges")
  }

  Then("""the program has no precedence edges""") { () =>
    Steps.equal(edgeNames(assembly), Vector.empty, "precedence edges")
  }

  Then("""there is no precedence edge from {string} to {string}""") { (a: String, b: String) =>
    val es = edgeNames(assembly)
    Steps.check(es.nonEmpty, "no edges at all")
    Steps.check(!es.contains(s"$a -> $b"), s"edge $a -> $b in $es")
  }

  Then("""the levels are {string}""") { (s: String) =>
    val got = assembly.reactions.map(r => s"${r.reaction.fqn}: ${r.level}")
    Steps.equal(got, s.split(", ").toVector, "levels")
  }

  private def sameTrace(timeout: Duration, workers: Vector[Int]): Unit =
    val cfg = RunConfig(fast = true, timeout = Some(timeout))
    workers.foreach { w =>
      val par = family.runSync(program.get(), cfg.copy(workers = w))
      Steps.equal(par.trace, run.trace, s"trace with $w workers")
    }

  Then("""runs with {int} and with {int} workers give the same trace""") { (w1: Int, w2: Int) =>
    sameTrace(20.ms, Vector(w1, w2))
  }

  Then("""runs with {int} and with {int} workers and timeout {duration} give the same trace""") {
    (w1: Int, w2: Int, d: Duration) => sameTrace(d, Vector(w1, w2))
  }

  Then("""the fan writes {int} sums""") { (n: Int) =>
    Steps.equal(run.valuesOf("main.sum").size, n, "sums")
  }

  Then(
    """for any random network, possibly with loops, assembly agrees with the graph oracle on loops, levels and precedence edges"""
  ) { () =>
    checkProp(
      "AssemblyEqualsGraphOracle",
      Prop.forAll(nets(loops = true)) { spec =>
        val got = Try(Assembly.of(RNet(spec)))
        expectedLevels(spec) match
          case None =>
            val msg = got.failed.map(_.getMessage).getOrElse("no error")
            msg.contains("causality loop") :| s"$msg\n$spec"
          case Some(lv) =>
            got.fold(
              e => false :| s"${e.getMessage}\n$spec",
              asm =>
                val id =
                  asm.reactions.map(r => r.reaction.owner.name.drop(1).toInt -> r.reaction.index)
                ((asm.reactions.map(_.level) == id.map(lv)) :| s"levels\n$spec") &&
                ((asm.precedence.map((a, b) => id(a) -> id(b)).toSet == precedence(spec)) :|
                  s"edges\n$spec")
            )
      },
      150
    )
  }

  Then("""for any ring of 1 to 6 reactors without a delay, assembly reports a causality loop""") {
    () =>
      checkProp(
        "UndelayedRingIsLoop",
        Prop.forAllNoShrink(Gen.choose(1, 6)) { n =>
          val msg = Try(Assembly.of(RNet(ring(n, None)))).failed.map(_.getMessage).getOrElse("")
          msg.contains("causality loop") :| s"ring of $n: '$msg'"
        },
        150
      )
  }

  Then("""for any ring of 1 to 6 reactors with one delayed connection, the program assembles""") {
    () =>
      checkProp(
        "DelayedRingAssembles",
        Prop.forAllNoShrink(Gen.choose(1, 6), Gen.choose(0L, 5L)) { (n, d) =>
          Assembly.of(RNet(ring(n, Some(d)))).reactions.size == n: Boolean
        },
        150
      )
  }

  Then(
    """for any random network, levels respect every precedence edge and reactions are sorted by level"""
  ) { () =>
    checkProp(
      "LevelsRespectPrecedence",
      Prop.forAll(nets()) { spec =>
        val asm = Assembly.of(RNet(spec))
        val lv = asm.reactions.map(_.level)
        (asm.precedence.forall((a, b) => lv(a) < lv(b)) :| s"edges\n$spec") &&
        ((lv == lv.sorted) :| s"sorted\n$spec") &&
        (asm.reactions.map(_.rid) == asm.reactions.indices.toVector) :| s"rids\n$spec"
      },
      150
    )
  }

  Then(
    """for any random network and 2, 4 or 8 workers, the trace equals the trace of one worker"""
  ) { () =>
    checkProp(
      "WorkersDoNotChangeTheTrace",
      Prop.forAll(nets()) { spec =>
        Prop.forAllNoShrink(Gen.oneOf(2, 4, 8)) { w =>
          val seq = family.runSync(RNet(spec), fast)
          val par = family.runSync(RNet(spec), fast.copy(workers = w))
          (par.trace == seq.trace) :| s"$w workers\n$spec"
        }
      },
      150
    )
  }

  Then("""for any random network, every node fires as in the reference simulator""") { () =>
    checkProp(
      "RuntimeEqualsReferenceSimulator",
      Prop.forAll(nets()) { spec =>
        val r = family.runSync(RNet(spec), fast)
        val (got, exp) = (fired(r.trace, "main", spec), expected(spec, timeout.toNanos))
        exp.keys.toVector.sorted.forall(j => got.get(j) == exp.get(j)) :| spec.toString
      },
      150
    )
  }

  Then("""for any random network, each shrink is valid and smaller""") { () =>
    def size(s: NetSpec) = s.nodes.size + s.edges.size + s.nodes.map(_.reactions.size).sum
    val gen = Gen.prob(0.5).flatMap(loops => Gen.resize(8, genNet(loops = loops)).map(loops -> _))
    checkProp(
      "ShrinkerKeepsInvariants",
      Prop.forAllNoShrink(gen) { (loops, spec) =>
        (valid(spec, loops) :| s"$spec") && (Shrink.shrink(spec).take(40).forall { s =>
          val ok = valid(s, loops) && s != spec && size(s) <= size(spec)
          if ok && !loops then Assembly.of(RNet(s)): Unit
          ok
        } :| s"shrinks of $spec")
      },
      150
    )
  }
