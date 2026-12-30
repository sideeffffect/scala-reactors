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
  export PrecedenceReactors.*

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
