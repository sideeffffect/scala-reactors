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

  private def idle[S](t: TriggerRef, mode: Option[Mode[?]] = None): Reaction[S] =
    Reaction[S](on = Vector(t), mode = mode)((s, _) => (s, Effects.none))

  final class ThreeOnStartup extends Stateless:
    override def reactions = Vector(idle[S](startup), idle[S](startup), idle[S](startup))

  final class OneOnStartup extends Stateless:
    override def reactions = Vector(idle[S](startup))

  final class Unconnected extends Stateless:
    val a = Child(OneOnStartup())
    val b = Child(OneOnStartup())
    override def children = Vector(a, b)

  final class Writer extends Stateless:
    val out = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 1))
    )

  /** Triggered by a timer; reads `in` only as a source. */
  final class UsesReader extends Stateless:
    val in = Input[Int]
    val t = Timer()
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), uses = Vector(in))((s, _) => (s, Effects.none))
    )

  final class UsesTop extends Stateless:
    val w = Child(Writer())
    val r = Child(UsesReader())
    override def children = Vector(w, r)
    override def connections = Vector(w(_.out) ~> r(_.in))

  final class Echo extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in)))
    )

  final class EchoRing extends Stateless:
    val a = Child(Echo())
    val b = Child(Echo())
    override def children = Vector(a, b)
    override def connections = Vector(a(_.out) ~> b(_.in), b(_.out) ~> a(_.in))

  final class SelfEcho extends Stateless:
    val e = Child(Echo())
    override def children = Vector(e)
    override def connections = Vector(e(_.out) ~> e(_.in))

  final class Ping extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 0)),
      Reaction[S](on = Vector(in), effects = Vector(out)) { (s, v) =>
        (s, Effects.when(v.get(in) < 3)(out := v.get(in) + 1))
      }
    )

  final class PingRing extends Stateless:
    val a = Child(Ping())
    val b = Child(Ping())
    override def children = Vector(a, b)
    override def connections =
      Vector((a(_.out) ~> b(_.in)).after(Duration.Zero), b(_.out) ~> a(_.in))

  /** LF `PhysicalConnectionCycle.lf`: `a.out ~> b.in`, `b.out -> a.in`. */
  final class PhysicalCycle extends Stateless:
    val a = Child(Echo())
    val b = Child(Echo())
    override def children = Vector(a, b)
    override def connections = Vector((a(_.out) ~> b(_.in)).asPhysical, b(_.out) ~> a(_.in))

  /** Two independent pass-through paths: `in1 -> p -> out1`, `in2 -> q -> out2`. */
  final class TwoPaths extends Stateless:
    val in1 = Input[Int]
    val in2 = Input[Int]
    val out1 = Output[Int]
    val out2 = Output[Int]
    val p = Child(Echo())
    val q = Child(Echo())
    override def inputs = Vector(in1, in2)
    override def outputs = Vector(out1, out2)
    override def children = Vector(p, q)
    override def connections =
      Vector(in1 ~> p(_.in), p(_.out) ~> out1, in2 ~> q(_.in), q(_.out) ~> out2)

  /** `w -> m.in1`, `m.out1 -> e -> m.in2`: a loop of reactors (m, e, m), not of reactions. */
  final class FalseLoop extends Stateless:
    val w = Child(Writer())
    val m = Child(TwoPaths())
    val e = Child(Echo())
    override def children = Vector(w, m, e)
    override def connections =
      Vector(w(_.out) ~> m(_.in1), m(_.out1) ~> e(_.in), e(_.out) ~> m(_.in2))

  /** A composite with one path `in -> p -> out`, fed back from outside: a true loop. */
  final class OnePath extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    val p = Child(Echo())
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def children = Vector(p)
    override def connections = Vector(in ~> p(_.in), p(_.out) ~> out)

  final class TrueLoop extends Stateless:
    val m = Child(OnePath())
    override def children = Vector(m)
    override def connections = Vector(m(_.out) ~> m(_.in))

  /** One reaction outside modes, then one in each of two modes. */
  /** With `outsideLast`, the reaction outside modes is declared after the two modal ones. */
  final class TwoModes(outsideLast: Boolean = false) extends Stateless:
    val a = Mode[Rec](initial = true)
    val b = Mode[Rec]()
    override def modes = Vector(a, b)
    override def reactions =
      val modal = Vector(idle[S](startup, Some(a)), idle[S](startup, Some(b)))
      if outsideLast then modal :+ idle[S](startup) else idle[S](startup) +: modal

  /** Mode `a` reads `inA` and writes `outB`; mode `b` (or `a` too, if `oneMode`) reads `inB` and
    * writes `outA`. Each reaction switches to the other mode; a 1 ms timer triggers both.
    */
  final class Flip(oneMode: Boolean) extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val inA = Input[Int]
    val inB = Input[Int]
    val outA = Output[Int]
    val outB = Output[Int]
    val t = Timer(Duration.Zero, 1.ms)
    val a = Mode[S](initial = true)
    val b = Mode[S]()
    override def inputs = Vector(inA, inB)
    override def outputs = Vector(outA, outB)
    override def timers = Vector(t)
    override def modes = Vector(a, b)
    override def reactions = Vector(
      Reaction[S](on = Vector(t, inA), effects = Vector(outB, b.reset), mode = Some(a)) { (s, _) =>
        (s.withN(s.n + 1), (outB := s.n + 1) ++ b.reset.effect)
      },
      Reaction[S](
        on = Vector(t, inB),
        effects = Vector(outA, a.reset),
        mode = Some(if oneMode then a else b)
      )((s, _) => (s.withN(s.n + 1), (outA := s.n + 1) ++ a.reset.effect))
    )

  /** `m.outA -> m.inA`, `m.outB -> m.inB`: a loop through the two reactions of `m`. */
  final class FlipLoop(oneMode: Boolean) extends Stateless:
    val m = Child(Flip(oneMode))
    override def children = Vector(m)
    override def connections = Vector(m(_.outA) ~> m(_.inA), m(_.outB) ~> m(_.inB))

  /** Two echoes in modes `x` and `y` of the parent, connected in a ring outside modes. */
  /** lfc ModeLoop: mode `two` reads `in2` (declared first); mode `one` writes `out` at startup. */
  final class ModalAcrossLoop extends Stateless:
    val in2 = Input[Int]
    val out = Output[Int]
    val two = Mode[Rec]()
    val one = Mode[Rec](initial = true)
    override def inputs = Vector(in2)
    override def outputs = Vector(out)
    override def modes = Vector(two, one)
    override def reactions = Vector(
      idle[S](in2, Some(two)),
      Reaction[S](on = Vector(startup), effects = Vector(out), mode = Some(one))((s, _) =>
        (s, out := 1)
      )
    )

  /** `out` of the modal reactor goes through an echo back to its `in2`, without delay. */
  final class ModeLoop extends Stateless:
    val m = Child(ModalAcrossLoop())
    val e = Child(Echo())
    override def children = Vector(m, e)
    override def connections = Vector(m(_.out) ~> e(_.in), e(_.out) ~> m(_.in2))

  final class EchoesInModes extends Stateless:
    val x = Mode[Rec](initial = true)
    val y = Mode[Rec]()
    val a = Child(Echo(), mode = Some(x))
    val b = Child(Echo(), mode = Some(y))
    override def modes = Vector(x, y)
    override def children = Vector(a, b)
    override def connections = Vector(a(_.out) ~> b(_.in), b(_.out) ~> a(_.in))

  final class Work(idx: Int) extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(out)) { (s, v) =>
        (s, out := (1 to 1000).foldLeft(v.get(in) + idx)((a, b) => (a * 31 + b) % 1000003))
      }
    )

  /** A bank of `n` workers fed by a 1 ms timer; their outputs are summed. */
  final class Fan(n: Int) extends Reactor:
    type S <: Shapes.Count[S]
    def initial: S = Rec.of[S](count = 0)
    val t = Timer(Duration.Zero, 1.ms)
    val ws = Bank(n)(Work(_))
    val sum = Output[Int]
    override def timers = Vector(t)
    override def children = Vector(ws)
    override def outputs = Vector(sum)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(ws.ports(_.in))) { (s, _) =>
        val c = s.count + 1
        (s.withCount(c), Effects.all(ws.members.map(_.in := c)))
      },
      Reaction[S](on = Vector(ws.ports(_.out)), effects = Vector(sum)) { (s, v) =>
        (s, sum := ws.members.map(w => v.get(w.out)).sum)
      }
    )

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
    def fqn(rid: Int) = asm.reactions(rid).fqn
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
    val got = assembly.reactions.map(r => s"${r.fqn}: ${r.level}")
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
                  asm.reactions.map(r => asm.reactors(r.owner).name.drop(1).toInt -> r.index)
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
