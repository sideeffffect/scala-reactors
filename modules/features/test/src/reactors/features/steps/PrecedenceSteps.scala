package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.Prop.propBoolean
import org.scalacheck.{Gen, Prop, Shrink}
import reactors.*
import reactors.RandomNetworks.{*, given}
import reactors.features.{Steps, World}

import scala.util.Try
import reactors.features.steps.PrecedenceStepsPrograms.*

/** Reactors and properties of `features/004-precedence-and-levels`. */
object PrecedenceSteps:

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
    asm.priorityOrder.map((a, b) => s"${fqn(a)} -> ${fqn(b)}")

  def checkProp(name: String, p: Prop, n: Int = PropertyCheck.DefaultMinSuccessfulTests): Unit =
    PropertyCheck.run(name, p, n).orThrow

  /** Priority edges that the assembly relaxed: in [[Assembly.priorityOrder]], not in
    * [[Assembly.precedence]].
    */
  def relaxedNames(asm: Assembly): Vector[String] =
    def fqn(rid: Int) = asm.reactions(rid).reaction.fqn
    val kept = asm.precedence.toSet
    asm.priorityOrder.filterNot(kept).map((a, b) => s"${fqn(a)} -> ${fqn(b)}")

  /** Pairs of reactions on one level whose footprints interfere (other than different modes of one
    * reactor); empty if every level is separate.
    */
  def interferingPairs(asm: Assembly): Vector[String] =
    def exclusive(a: ReactionInfo, b: ReactionInfo): Boolean =
      a.chain.exists(ma => b.chain.exists(mb => (ma.owner eq mb.owner) && (ma ne mb)))
    for
      a <- asm.reactions
      b <- asm.reactions
      if a.rid < b.rid && a.level == b.level && !exclusive(a, b)
      if !Footprint.of(a.reaction).separate(Footprint.of(b.reaction))
    yield s"${a.reaction.fqn} / ${b.reaction.fqn}"

/** Steps of `features/004-precedence-and-levels`. */
trait PrecedenceSteps extends World:
  import PrecedenceSteps.*

  private def assembly: Assembly = Assembly.of(mainReactor())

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

  Given("""a reactor with two reactions on startup that write separate states and outputs""") {
    () =>
      program = Some(() => TwoSeparate())
  }

  Given("""a reactor with two reactions on startup where {string}""") { (kind: String) =>
    program = Some(() => KeptEdge(kind))
  }

  Given(
    """the causality loop of the LF handbook, with the input reaction of b declared before its startup reaction"""
  ) { () =>
    program = Some(() => HandbookCycle(startupFirst = false))
  }

  Given(
    """the causality loop of the LF handbook, with the startup reaction of b declared before its input reaction"""
  ) { () =>
    program = Some(() => HandbookCycle(startupFirst = true))
  }

  Given(
    """a reactor with par of two reactions that write one port, compiled without separation checking"""
  ) { () =>
    program = Some(() => ParOverlap())
  }

  Given("""a reactor with par of two separate reactions that have deadlines""") { () =>
    program = Some(() => ParDeadlines())
  }

  Given("""a reactor with four independent reactions on a 1 ms timer""") { () =>
    program = Some(() => Quad())
  }

  Then("""the relaxed priority edges are {string}""") { (s: String) =>
    Steps.equal(relaxedNames(assembly), s.split(", ").toVector, "relaxed priority edges")
  }

  Then("""the reactions are on {int} levels""") { (n: Int) =>
    Steps.equal(assembly.reactions.map(_.level).distinct.size, n, "levels")
  }

  Then("""there are no relaxed priority edges""") { () =>
    Steps.equal(relaxedNames(assembly), Vector.empty, "relaxed priority edges")
  }

  Then("""the reactions of each level have separate footprints""") { () =>
    Steps.equal(interferingPairs(assembly), Vector.empty, "interfering reactions on one level")
  }

  Then("""for any random network, the reactions of each level have separate footprints""") { () =>
    checkProp(
      "LevelsAreSeparate",
      Prop.forAll(nets()) { spec =>
        val bad = interferingPairs(Assembly.of(net(spec)))
        bad.isEmpty :| s"$bad\n$spec"
      },
      150
    )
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
      val par = family.runSync(mainReactor(), cfg.copy(workers = w))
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
        val got = Try(Assembly.of(net(spec)))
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
          val msg = Try(Assembly.of(net(ring(n, None)))).failed.map(_.getMessage).getOrElse("")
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
          Assembly.of(net(ring(n, Some(d)))).reactions.size == n: Boolean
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
        val asm = Assembly.of(net(spec))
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
          val seq = family.runSync(net(spec), fast)
          val par = family.runSync(net(spec), fast.copy(workers = w))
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
        val r = family.runSync(net(spec), fast)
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
          if ok && !loops then Assembly.of(net(s)): Unit
          ok
        } :| s"shrinks of $spec")
      },
      150
    )
  }
