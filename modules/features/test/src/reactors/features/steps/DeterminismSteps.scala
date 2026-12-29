package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.Prop.propBoolean
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.RandomNetworks.{*, given}
import reactors.features.*

import java.util.concurrent.ThreadLocalRandom

/** Programs and properties of `features/029-determinism`. */
object DeterminismSteps:

  val timeout: Duration = 40.ms
  val fast: RunConfig = RunConfig(fast = true, timeout = Some(timeout))

  /** Random networks of up to `n` nodes (004 uses 8). */
  def nets(n: Int): Gen[NetSpec] = Gen.resize(n, genNet(maxNodes = n))

  /** Random networks without composites, for placements that put every node at the top
    * ([[RandomFederation]], [[RandomEnclaves]]): a federate or an enclave per node.
    */
  def flatNets(n: Int): Gen[NetSpec] = Gen.resize(n, genNet(maxNodes = n, nested = false))

  /** Random real delays, new for each call (a fresh seed): before a quarter of the bodies (by fqn
    * and tag) the worker parks for up to 200 µs of real time (`BodyTime.Jitter`), so parallel
    * bodies of a level start, overlap and end in a random order on the real workers. The bodies
    * stay pure.
    */
  def jitter(): BodyTime =
    val seed = ThreadLocalRandom.current().nextLong()
    BodyTime.Jitter { (fqn, tag) =>
      val h = (seed, fqn, tag).##
      if (h & 3) == 0 then Duration.nanos(((h >>> 2) % 200000).toLong) else Duration.Zero
    }

  /** Per-node firings of a run against the reference simulator; empty when they agree. */
  def againstReference(r: RunResult, spec: NetSpec): Vector[String] =
    val (got, exp) = (fired(r.trace, "main", spec), expected(spec, timeout.toNanos))
    exp.keys.toVector.sorted.collect {
      case j if got.get(j) != exp.get(j) => s"n$j:\n${got.getOrElse(j, "")}\n---\n${exp(j)}"
    }

  /** Writes `x` at startup to `out`. */
  final class Writer(x: Int) extends Stateless:
    val out = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := x))
    )

  /** Two writers at startup: independent reactions of one level. */
  final class TwoWriters extends Stateless:
    val a = Child(Writer(1))
    val b = Child(Writer(2))
    override def children = Vector(a, b)

  /** A timer-triggered writer and a timer-triggered reader that uses the written value. */
  final class WriterReader extends Reactor:
    type S <: Rec { val n: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](n = 0)
    val t = Timer(Duration.Zero, 1.ms)
    val out = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) =>
        (s.withN(s.n + 1), out := s.n + 1)
      )
    )

  final class UsesReader extends Stateless:
    val in = Input[Int]
    val t = Timer(Duration.Zero, 1.ms)
    val seen = Output[Int]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), uses = Vector(in), effects = Vector(seen))((s, v) =>
        (s, seen := v(in).getOrElse(-1))
      )
    )

  final class RaceProne extends Stateless:
    val w = Child(WriterReader())
    val r = Child(UsesReader())
    override def children = Vector(w, r)
    override def connections = Vector(w(_.out) ~> r(_.in))

  /** Found by TransportJitterIrrelevant: n3 fires at (3 ms, 0) and (3 ms, 1); both messages go to
    * n2 at (14 ms, 0), so the second piles up to (14 ms, 1).
    */
  val collision: NetSpec = NetSpec(
    Vector(
      NodeSpec(None, None, Vector(RSpec(Vector(0), false, false, false, false))),
      NodeSpec(
        Some((2.ms.toNanos, 1.ms.toNanos)),
        None,
        Vector(RSpec(Vector(), true, false, false, false))
      ),
      NodeSpec(None, None, Vector(RSpec(Vector(0), false, false, false, false))),
      NodeSpec(
        Some((3.ms.toNanos, 0L)),
        None,
        Vector(RSpec(Vector(0, 1), true, false, false, false))
      )
    ),
    Vector(
      Edge(0, 3, Some(5.ms.toNanos)),
      Edge(1, 3, Some(0L)),
      Edge(2, 0, Some(7.ms.toNanos)),
      Edge(3, 2, Some(11.ms.toNanos))
    )
  )

  /** Runs `spec` as a federation over a transport with random latency below `maxNs`. */
  def federated(spec: NetSpec, coord: Coordination, seed: Long, maxNs: Long)(using
      f: Family
  ): RunResult =
    val rnd = java.util.SplittableRandom(seed)
    val jitter = InMemoryTransport((_, _, _) =>
      Duration.nanos(if maxNs == 0 then 0L else rnd.synchronized(rnd.nextLong(maxNs)))
    )
    try Observer.merge(f.runFederation(RandomFederation(spec, coord), fast, jitter))
    finally jitter.shutdown()

  val small: RunConfig = RunConfig(fast = true, timeout = Some(3.ms))

  def check(name: String, p: Prop, n: Int): Unit = PropertyCheck.run(name, p, n).orThrow

/** Steps of `features/029-determinism`. */
trait DeterminismSteps extends World:
  import DeterminismSteps.*

  Given("""two reactors that each write a value at startup""") { () =>
    program = Some(() => TwoWriters())
  }

  Given("""a writer and a reader that only uses the written value, both on one 1 ms timer""") {
    () => program = Some(() => RaceProne())
  }

  Then("""the observation of the run is:""") { (text: String) =>
    Steps.equal(Observer.canonical(run).mkString("\n"), text.trim, "observation")
  }

  Then("""the raw trace of the run is in reaction order:""") { (text: String) =>
    Steps.equal(Observer.raw(run).mkString("\n"), text.trim, "raw trace")
  }

  Then(
    """for seeds 0 to {int}, any topological order gives the observation of the runtime, and some seed gives another raw trace"""
  ) { (n: Int) =>
    val main = program.get
    val ref = family.runSync(main(), small)
    val runs =
      (0 to n).map(s =>
        ScheduleExplorer.run(main(), small, SchedulePolicy.AnyTopologicalOrder, 1, s)
      )
    runs.foreach(r =>
      Steps.equal(Observer.canonical(r), Observer.canonical(ref), "canonical trace")
    )
    Steps.check(
      runs.exists(r => Observer.raw(r) != Observer.raw(ref)),
      s"no seed in 0..$n changes the raw order"
    )
  }

  Then(
    """some seed in 0 to {int} with {int} workers makes the precedence-ignoring mutant read an absent value"""
  ) { (n: Int, w: Int) =>
    val main = program.get
    val ref = Observer.canonical(family.runSync(main(), small))
    val bad = (0 to n).map { s =>
      Observer.canonical(ScheduleExplorer.run(main(), small, SchedulePolicy.IgnorePrecedence, w, s))
    }
    Steps.check(bad.exists(_ != ref), s"the mutant gave the runtime's trace for all seeds 0..$n")
    Steps.check(
      bad.exists(_.exists(_.contains("main.r.seen=-1"))),
      "no run of the mutant read an absent value"
    )
  }

  Then(
    """with {int} worker the precedence-ignoring mutant gives the runtime's observation for seeds 0 to {int}"""
  ) { (w: Int, n: Int) =>
    val main = program.get
    val ref = Observer.canonical(family.runSync(main(), small))
    (0 to n).foreach { s =>
      val got = ScheduleExplorer.run(main(), small, SchedulePolicy.IgnorePrecedence, w, s)
      Steps.equal(Observer.canonical(got), ref, s"seed $s")
    }
  }

  private def mutantProp(policy: SchedulePolicy): Prop =
    Prop.forAll(nets(30)) { spec =>
      Prop.forAllNoShrink(Gen.choose(2, 8), Gen.choose(0L, 1000L)) { (w, seed) =>
        val r = ScheduleExplorer.run(RNet(spec), fast, policy, w, seed)
        val bad = againstReference(r, spec)
        bad.isEmpty :| s"$policy, $w workers, seed $seed\n$spec\n${bad.mkString("\n")}"
      }
    }

  Then(
    """for any network of up to 30 nodes, 2 to 8 workers and random body durations, the determinism check of the precedence-ignoring mutant fails"""
  ) { () =>
    val params = org.scalacheck.Test.Parameters.default.withMinSuccessfulTests(200)
    org.scalacheck.Test.check(params, mutantProp(SchedulePolicy.IgnorePrecedence)).status match
      // A trace that differs from the reference, not an exception, must fail the check.
      case org.scalacheck.Test.Failed(_, labels) =>
        Steps.check(labels.exists(_.contains("workers, seed")), s"labels: $labels")
      case other => throw AssertionError(s"the determinism check of the mutant: $other")
  }

  Then(
    """for any network of up to 30 nodes, 2 to 8 workers and random body durations, the determinism check of the level-barrier policy passes"""
  ) { () =>
    check("LevelBarrierPasses", mutantProp(SchedulePolicy.LevelBarrier), 200)
  }

  Then(
    """for any network of up to 30 nodes and any seed, any topological order gives the trace of the reference simulator and of the runtime"""
  ) { () =>
    check(
      "IndependentReactionsCommute",
      Prop.forAll(nets(30)) { spec =>
        Prop.forAllNoShrink(Gen.choose(0L, 1000L)) { seed =>
          val r =
            ScheduleExplorer.run(RNet(spec), fast, SchedulePolicy.AnyTopologicalOrder, 1, seed)
          val rt = family.runSync(RNet(spec), fast)
          val bad = againstReference(r, spec)
          (bad.isEmpty :| s"seed $seed\n$spec\n${bad.mkString("\n")}") &&
          ((Observer.canonical(r) == Observer.canonical(rt)) :|
            s"vs runtime: ${Observer.diff(Observer.canonical(r), Observer.canonical(rt))}\n$spec")
        }
      },
      150
    )
  }

  Then(
    """for any network of up to 30 nodes, three runs with 4 workers give one observation, and three runs with 1 worker give one raw trace"""
  ) { () =>
    check(
      "RepeatedRunsAgree",
      Prop.forAll(nets(30)) { spec =>
        val par =
          (1 to 3).map(_ => family.runSync(RNet(spec), fast.copy(workers = 4), jitter()))
        val seq = (1 to 3).map(_ => family.runSync(RNet(spec), fast))
        (par.map(Observer.canonical).distinct.size == 1) :| s"4 workers\n$spec" &&
        (seq.map(Observer.raw).distinct.size == 1) :| s"1 worker\n$spec"
      },
      60
    )
  }

  Then(
    """for any network of up to 30 nodes and 1 to 8 workers, with random real body delays, the observation equals that of one worker"""
  ) { () =>
    check(
      "WorkerCountIrrelevant",
      Prop.forAll(nets(30)) { spec =>
        Prop.forAllNoShrink(Gen.choose(1, 8)) { w =>
          val one = family.runSync(RNet(spec), fast)
          val par = family.runSync(RNet(spec), fast.copy(workers = w), jitter())
          val (a, b) = (Observer.canonical(par), Observer.canonical(one))
          (a == b) :| s"$w workers: ${Observer.diff(a, b)}\n$spec"
        }
      },
      100
    )
  }

  Then(
    """for any network of up to 30 nodes, 1 to 8 modelled workers and any seed, the level-barrier policy with random body durations gives the runtime's observation"""
  ) { () =>
    check(
      "ScheduleAndBodyDelaysIrrelevant",
      Prop.forAll(nets(30)) { spec =>
        Prop.forAllNoShrink(Gen.choose(1, 8), Gen.choose(0L, 100000L)) { (w, seed) =>
          val r =
            ScheduleExplorer.run(RNet(spec), fast, SchedulePolicy.LevelBarrier, w, seed, 5000L)
          val rt = family.runSync(RNet(spec), fast)
          val (a, b) = (Observer.canonical(r), Observer.canonical(rt))
          (a == b) :| s"$w workers, seed $seed: ${Observer.diff(a, b)}\n$spec"
        }
      },
      150
    )
  }

  Then(
    """for any network of up to 30 nodes, every node of the run fires as in the reference simulator"""
  ) { () =>
    check(
      "TraceEqualsReferenceSemantics",
      Prop.forAll(nets(30)) { spec =>
        val bad = againstReference(family.runSync(RNet(spec), fast.copy(workers = 4)), spec)
        bad.isEmpty :| s"$spec\n${bad.mkString("\n")}"
      },
      150
    )
  }

  Then(
    """for any network of up to {int} nodes, one federate per node with {word} coordination and 0 to 500 µs of random transport latency per frame, the merged run fires as in the reference simulator"""
  ) { (n: Int, c: String) =>
    val coord = Coordination.valueOf(c.capitalize)
    check(
      s"TransportJitterIrrelevant($c)",
      // A link joins two federates: no self loops.
      Prop.forAll(flatNets(n).suchThat(_.edges.forall(e => e.from != e.to))) { spec =>
        Prop.forAllNoShrink(Gen.choose(0L, Long.MaxValue)) { seed =>
          val r = federated(spec, coord, seed, 500_000L)(using family)
          val bad = againstReference(r, spec)
          bad.isEmpty :| s"seed $seed\n$spec\n${bad.mkString("\n")}"
        }
      },
      40
    )
  }

  Then(
    """for any network of up to {int} nodes with each node in its own enclave, 1 to 4 workers and random real body delays, every node fires as in the reference simulator"""
  ) { (n: Int) =>
    check(
      "PlacementIrrelevant(enclaves)",
      Prop.forAll(flatNets(n)) { spec =>
        Prop.forAllNoShrink(Gen.choose(1, 4)) { w =>
          val r = family.runSync(RandomEnclaves(spec), fast.copy(workers = w), jitter())
          val bad = againstReference(r, spec)
          bad.isEmpty :| s"$w workers\n$spec\n${bad.mkString("\n")}"
        }
      },
      60
    )
  }

  private var collisionFed = false

  Given(
    """the federation whose link n3 -> n2 after 11 ms carries two messages for the tag \(14 ms, 0\)"""
  ) { () =>
    collisionFed = true
  }

  Then(
    """with decentralized and with centralized coordination and 0 to 500 µs of random transport latency, {int} runs each fire as in the reference simulator"""
  ) { (n: Int) =>
    Steps.check(collisionFed, "no federation")
    for c <- Coordination.values; seed <- 1 to n do
      val lat = if seed % 2 == 0 then 0L else 500_000L
      val bad = againstReference(federated(collision, c, seed.toLong, lat)(using family), collision)
      Steps.equal(bad, Vector.empty, s"$c, seed $seed")
  }
