package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import io.cucumber.datatable.DataTable
import org.scalacheck.{Gen, Prop}
import org.scalacheck.Prop.propBoolean
import reactors.*
import reactors.features.{Steps, World}

import scala.jdk.CollectionConverters.*
import scala.util.{Failure, Success, Try}

/** Sends `requests`, one per ms, to a dynamic bank of `capacity` doubling responders. */
final class BankOf(capacity: Int, requests: Vector[Int]) extends Stateless:
  val reqs = Child(Requests(requests))
  val bank = Child(DynamicBank[Int, Int](capacity, Doubling(_)))
  override def children = Vector(reqs, bank)
  override def connections = Vector(reqs(_.out) ~> bank(_.in))

/** At startup, creates two children with the same name. */
final class MutTwiceNamed extends Stateless:
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(startup)) { (s, _) =>
      (s, Mutation.create("w", Worker(1)) *> Mutation.create("w", Worker(2)).map(_ => ()))
    }
  )

/** A static child that contains a worker; at startup, the mutation deletes that grandchild. */
final class MutHolder extends Stateless:
  val w = Child(Worker(1))
  override def children = Vector(w)

final class MutDeleteGrandchild extends Stateless:
  val h = Child(MutHolder())
  override def children = Vector(h)
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(startup))((s, _) => (s, Mutation.delete(h(_.w.reactor))))
  )

/** A child with a child of its own (a [[Worker]]) and a shutdown reaction. */
final class MutDeepHolder extends Stateless:
  val w = Child(Worker(7))
  override def children = Vector(w)
  override def reactions = Vector(
    Reaction[S](on = Vector(shutdown))((s, _) => (s, Effects.none)).named("on_shutdown")
  )

/** At 10 ms, the mutation deletes `h`, which contains `h.w`; a timer keeps the program to 30 ms. */
final class MutDeleteSubtree extends Stateless:
  val h = Child(MutDeepHolder())
  private val t = Timer(10.ms)
  private val k = Timer(30.ms)
  override def children = Vector(h)
  override def timers = Vector(t, k)
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(t))((s, _) => (s, Mutation.delete(h.reactor))),
    Reaction[S](on = Vector(k))((s, _) => (s, Effects.none))
  )

/** At startup, the mutation deletes a member of a static bank. */
final class MutDeleteBankMember extends Stateless:
  val b = Bank(2)(Worker(_))
  override def children = Vector(b)
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(startup))((s, _) => (s, Mutation.delete(b(0))))
  )

/** A ticker feeds worker `s`; at startup a new worker is connected to `s.in` too. */
final class MutSecondSource extends Stateless:
  val g = Child(Ticker(10.ms))
  val s = Child(Worker(1))
  override def children = Vector(g, s)
  override def connections = Vector(g(_.out) ~> s(_.in))
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(startup)) { (st, _) =>
      (st, Mutation.create("w", Worker(2)).flatMap(w => Mutation.connect(w.out, s(_.in))))
    }
  )

/** At startup, disconnects a connection that does not exist. */
final class MutDisconnectMissing extends Stateless:
  val g = Child(Ticker(10.ms))
  val s = Child(Worker(1))
  override def children = Vector(g, s)
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(startup)) { (st, _) =>
      (st, Mutation.disconnect(g(_.out), s(_.in)))
    }
  )

/** A container whose structure the "for any" property changes from outside. */
final class MutContainer extends Stateless:
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(startup))((s, _) => (s, Mutation.unit))
  )

/** Runs one random structural change per tick (every 5 ms): [[MutationSteps.Op]]s on workers that a
  * ticker feeds. Undelayed connections go only from older to newer workers (no causality loop); a
  * worker input takes one source.
  */
final class MutScript(ops: Vector[MutationSteps.Op]) extends Reactor:
  import MutationSteps.Op
  type S <: Rec {
    val step: Int; def withStep(v: Int): S
    val live: Vector[Worker]; def withLive(v: Vector[Worker]): S
    val fed: Vector[(PortSet[Int], Worker)]; def withFed(v: Vector[(PortSet[Int], Worker)]): S
  }
  def initial: S = Rec.of[S](
    step = 0,
    live = Vector.empty[Worker],
    fed = Vector.empty[(PortSet[Int], Worker)]
  )
  val g = Child(Ticker(5.ms))
  private val t = Timer(Duration.Zero, 5.ms)
  override def children = Vector(g)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(t)) { (s, _) =>
      val k = s.step
      val ws = s.live
      val cs = s.fed
      def free(w: Worker) = !cs.exists(_._2 eq w)
      val next = s.withStep(k + 1)
      if k >= ops.size then (s, Mutation.unit)
      else
        ops(k) match
          case Op.Create =>
            val w = Worker(k)
            val feed = k % 3 == 0
            val m = Mutation.create(s"w$k", w) *>
              (if feed then Mutation.connect(g(_.out), w.in) else Mutation.unit)
            (next.withLive(ws :+ w).withFed(if feed then cs :+ (g(_.out) -> w) else cs), m)
          case Op.Connect(i, j, delayed) if ws.nonEmpty =>
            val (a, b) = (ws(i % ws.size), ws(j % ws.size))
            val forward = ws.indexWhere(_ eq a) < ws.indexWhere(_ eq b)
            if !free(b) then (next, Mutation.unit)
            else if delayed || !forward then
              (next.withFed(cs :+ (a.out -> b)), Mutation.connect(a.out, b.in, 1.ms))
            else (next.withFed(cs :+ (a.out -> b)), Mutation.connect(a.out, b.in))
          case Op.Disconnect(c) if cs.nonEmpty =>
            val (from, to) = cs(c % cs.size)
            (
              next.withFed(cs.filterNot((f, w) => (f eq from) && (w eq to))),
              Mutation.disconnect(from, to.in)
            )
          case Op.Delete(c) if ws.nonEmpty =>
            val w = ws(c % ws.size)
            (
              next
                .withLive(ws.filterNot(_ eq w))
                .withFed(cs.filterNot((f, x) => (x eq w) || (f eq w.out))),
              Mutation.delete(w)
            )
          case _ => (next, Mutation.unit)
    }
  )

object MutationSteps:

  /** Operations of a random structural change sequence. */
  enum Op:
    case Create
    case Connect(from: Int, to: Int, delayed: Boolean)
    case Disconnect(k: Int)
    case Delete(k: Int)

  val genOp: Gen[Op] = Gen.frequency(
    3 -> Gen.const(Op.Create),
    5 -> Gen
      .zip(Gen.choose(0, 20), Gen.choose(0, 20), Gen.oneOf(false, false, true))
      .map(Op.Connect.apply),
    2 -> Gen.choose(0, 20).map(Op.Disconnect.apply),
    1 -> Gen.choose(0, 20).map(Op.Delete.apply)
  )

  def summary(a: Assembly): (Map[String, Int], Set[(String, String)]) =
    val name = a.reactions.map(_.fqn)
    (
      a.reactions.map(ri => ri.fqn -> ri.level).toMap,
      a.precedence.map((x, y) => name(x) -> name(y)).toSet
    )

  // Graphs over Int nodes 0 until n.

  def genWeights(n: Int): Gen[Map[Int, Int]] =
    Gen.listOfN(n, Gen.oneOf(0, 1, 1, 2)).map(_.zipWithIndex.map((w, i) => i -> w).toMap)

  /** Forward edges only (i < j): acyclic. */
  def genDagEdges(n: Int): Gen[Set[(Int, Int)]] =
    if n < 2 then Gen.const(Set.empty)
    else
      Gen
        .listOf(for i <- Gen.choose(0, n - 2); j <- Gen.choose(i + 1, n - 1) yield i -> j)
        .map(_.toSet)

  def genEdges(n: Int): Gen[Set[(Int, Int)]] =
    if n < 1 then Gen.const(Set.empty)
    else Gen.listOf(Gen.zip(Gen.choose(0, n - 1), Gen.choose(0, n - 1))).map(_.toSet)

  /** A base graph (weights, acyclic edges) and a delta on it. */
  val genCase: Gen[(Map[Int, Int], Set[(Int, Int)], DagDelta[Int])] = for
    n <- Gen.choose(1, 25)
    w <- genWeights(n)
    e <- genDagEdges(n)
    m <- Gen.choose(0, 5) // new nodes n until n + m
    w2 <- genWeights(n + m)
    rmNodes <- Gen.someOf(0 until n).map(_.toSet)
    rmEdges <- Gen.someOf(e.toVector).map(_.toSet)
    // Mostly forward edges, sometimes any edge, so some changes close a cycle.
    add <- Gen.frequency(4 -> genDagEdges(n + m), 1 -> genEdges(n + m))
    reweigh <- Gen.someOf(0 until n + m)
  yield (
    w,
    e,
    DagDelta(
      removeNodes = rmNodes,
      addNodes = (n until n + m).map(i => i -> w2(i)).toMap ++ reweigh.map(i => i -> w2(i)),
      removeEdges = rmEdges,
      addEdges = add
    )
  )

  /** The graph a delta should give, built from scratch. */
  def rebuilt(w: Map[Int, Int], e: Set[(Int, Int)], d: DagDelta[Int]) =
    val gone = d.removeNodes -- d.addNodes.keySet
    val nodes = w -- gone ++ d.addNodes
    val edges =
      (e -- d.removeEdges ++ d.addEdges).filter((a, b) => nodes.contains(a) && nodes.contains(b))
    Dag.build(nodes, edges)

  /** True if `r` is `m` or inside it. */
  def within(r: Path, m: Path): Boolean = m.contains(r)

  /** [[Assembly.of]] of an elaborated tree: the checked assembly. */
  def assembleChecked(root: Instance): Assembly =
    val a = Assembly.ofInstance(root)
    if a.problems.nonEmpty then throw AssemblyError(a.problems)
    a

/** Steps of `features/012-mutations`. */
trait MutationSteps extends World:
  import MutationSteps.*

  private val programs: Map[String, () => Reactor] = Map(
    "a spawner that creates a worker every 10 ms" -> (() => Spawner(None)),
    "a spawner that creates a worker every 10 ms and deletes the previous one" ->
      (() => Spawner(Some(1))),
    "a reactor that connects its input to a worker it creates on its first input" ->
      (() => LazyTop()),
    "a reactor that connects a ticker to a new worker at startup and disconnects it at 20 ms" ->
      (() => Rewire()),
    "a mutation that connects a new worker's output to its own input" -> (() => Loop()),
    "a mutation that connects a new worker to an own output it does not declare" ->
      (() => Undeclared()),
    "a mutation that creates two children with the same name" -> (() => MutTwiceNamed()),
    "a mutation that deletes a reactor inside a child" -> (() => MutDeleteGrandchild()),
    "a mutation that deletes a member of a bank" -> (() => MutDeleteBankMember()),
    "a mutation that deletes at 10 ms a child that contains a worker" ->
      (() => MutDeleteSubtree()),
    "a mutation that connects a second source to a worker's input" -> (() => MutSecondSource()),
    "a mutation that disconnects a connection that does not exist" ->
      (() => MutDisconnectMissing()),
    "the sieve of Eratosthenes that adds a filter per prime" -> (() => Sieve()),
    "a dynamic bank of capacity 2 that receives the requests 3, 0, 2, 1, 0, 4, 0, one per ms" ->
      (() => BankTop())
  )

  Given("""the mutation program {string}""") { (name: String) =>
    program = Some(programs.getOrElse(name, throw AssertionError(s"unknown program: $name")))
  }

  Given("""a mutation triggered by an output of a contained reactor""") { () =>
    program = Some { () =>
      new Stateless:
        val g = Child.named("g", Ticker(10.ms))
        override def children = Vector(g)
        override def reactions = Vector(
          Reaction.mutation[S](on = Vector(g(_.out)))((s, _) => (s, Mutation.unit))
        )
    }
  }

  private def ms(t: Tag): Long = t.time / 1_000_000

  Then("""the reactions run in this order, ignoring shutdown""") { (table: DataTable) =>
    val exp = table.asLists().asScala.toVector.drop(1).map { row =>
      Steps.duration(row.get(0)).toNanos -> row.get(1)
    }
    val got =
      run.trace.filterNot(_.reaction.endsWith("reaction_3")).map(e => e.tag.time -> e.reaction)
    Steps.equal(got, exp, "reactions")
  }

  Then("""port {string} has the values {string}""") { (port: String, exp: String) =>
    val got = run
      .valuesOf(port)
      .map((t, v) => s"$v at ${ms(t)} ms${if t.microstep == 0 then "" else s" (${t.microstep})"}")
    Steps.equal(got.mkString(", "), exp, s"values of $port")
  }

  Then("""the program ends at {duration}, microstep {int}, where {string} shut down""") {
    (d: Duration, m: Int, who: String) =>
      Steps.equal(run.finalTag, Tag(d.toNanos, m.toLong), "final tag")
      val last = run.trace.filter(_.tag == run.finalTag).map(_.reaction).toSet
      Steps.equal(last, who.split(",").map(_.trim + ".reaction_3").toSet, "shutdown at the end")
  }

  Then("""the shutdown reactions run at""") { (table: DataTable) =>
    val exp = table.asMaps().asScala.toVector.map { row =>
      val m = row.asScala
      (Steps.duration(m("time")).toNanos, m("microstep").toLong, m("reaction"))
    }
    // Shutdown reactions: `reaction_3` of a `Worker`, or named `on_shutdown`.
    val got = run.trace
      .filter(e => e.reaction.endsWith("reaction_3") || e.reaction.endsWith("on_shutdown"))
      .map(e => (e.tag.time, e.tag.microstep, e.reaction))
    Steps.equal(got, exp, "shutdown reactions")
  }

  Then("""{string} does not react after {duration}""") { (who: String, d: Duration) =>
    val late = run.trace.filter(e => e.reaction.startsWith(s"$who.") && e.tag.time > d.toNanos)
    Steps.equal(late, Vector.empty, s"reactions of $who after $d")
  }

  Then("""the mutation is rejected with an error containing {string}""") { (s: String) =>
    val msg = failure.map(_.getMessage).getOrElse(throw AssertionError(s"the run succeeded: $run"))
    Steps.check(msg.contains(s), s"error '$msg' does not contain '$s'")
  }

  Then(
    """every mutation has a lower level than each reaction of its reactor and of the reactors inside it"""
  ) { () =>
    val asm = Assembly.of(program.get())
    val muts = asm.reactions.filter(_.reaction.isMutation)
    Steps.check(muts.nonEmpty, "no mutation")
    for
      m <- muts
      r <- asm.reactions
      if !r.reaction.isMutation &&
        within(asm.reactors(r.owner), asm.reactors(m.owner))
    do Steps.check(m.level < r.level, s"${m.reaction} (${m.level}) vs ${r.reaction} (${r.level})")
  }

  Then("""a fast run with timeout {duration} and {int} workers gives the same trace""") {
    (d: Duration, w: Int) =>
      val par =
        family.runSync(program.get(), RunConfig(fast = true, timeout = Some(d), workers = w))
      Steps.equal(par.trace, run.trace, s"trace with $w workers")
  }

  Then("""the found primes are {string}""") { (exp: String) =>
    Steps.equal(run.valuesOf("main.found.out").map(_._2).mkString(", "), exp, "primes")
  }

  Then("""the dynamic bank answers""") { (table: DataTable) =>
    val exp = table.asLists().asScala.toVector.drop(1).map { row =>
      (Steps.duration(row.get(0)).toNanos, row.get(1).toLong, row.get(2))
    }
    val got = run
      .valuesOf("main.bank.out")
      .map((t, v) => (t.time, t.microstep, v.asInstanceOf[Vector[Any]].mkString(", ")))
    Steps.equal(got, exp, "responses")
  }

  Given("""a dynamic bank of capacity {int} that receives the requests {string}, one per ms""") {
    (cap: Int, reqs: String) =>
      val rs = reqs.split(",").map(_.trim.toInt).toVector
      program = Some(() => BankOf(cap, rs))
  }

  Then("""the dynamic bank starts {int} responders""") { (n: Int) =>
    val responders = run.trace.map(_.reaction).collect {
      case r if r.matches("""main\.bank\.r\d+\..*""") => r.split('.')(2)
    }
    Steps.equal(responders.distinct.size, n, "responders started")
  }

  Then("""at most {int} responders of the dynamic bank are alive at any tag""") { (cap: Int) =>
    val lt = Ordering[Tag].lt
    // A responder lives from its startup tag to its response tag (deleted one microstep later).
    val spans = run.trace
      .filter(_.reaction.matches("""main\.bank\.r\d+\..*"""))
      .groupBy(_.reaction.split('.')(2))
      .values
      .map { es =>
        val start = es.map(_.tag).min
        val end = es.find(_.writes.nonEmpty).map(_.tag).getOrElse(run.finalTag)
        (start, end)
      }
      .toVector
    Steps.check(spans.size == 7, s"responders: ${spans.size}")
    run.trace.map(_.tag).distinct.foreach { t =>
      val alive = spans.count((s, e) => !lt(t, s) && !lt(e, t))
      Steps.check(alive <= cap, s"$alive responders alive at $t")
    }
  }

  Then(
    """for any sequence of creates, connects, disconnects and deletes, a run with 2, 4 or 8 workers gives the trace of one worker"""
  ) { () =>
    val prop = Prop.forAllNoShrink(Gen.resize(14, Gen.listOf(genOp)), Gen.oneOf(2, 4, 8)) {
      (ops, w) =>
        val fast = RunConfig(fast = true, timeout = Some((5 * ops.size + 10).ms))
        val seq = family.runSync(MutScript(ops.toVector), fast)
        val par = family.runSync(MutScript(ops.toVector), fast.copy(workers = w))
        (par.trace == seq.trace) :| s"$ops, workers $w"
    }
    PropertyCheck.run("WorkersDoNotChangeTrace", prop, minSuccessfulTests = 60).orThrow
  }

  Then("""for any graph and change, the incremental level update equals a full rebuild""") { () =>
    val prop = Prop.forAllNoShrink(genCase) { (w, e, d) =>
      Dag.build(w, e) match
        case Left(c)     => false :| s"forward edges are acyclic: $c"
        case Right(base) =>
          (base.update(d), rebuilt(w, e, d)) match
            case (Right(a), Right(b)) =>
              (a.level == b.level && a.edges.toSet == b.edges.toSet) :| s"$w $e $d"
            case (Left(_), Left(_)) => Prop.passed
            case (a, b)             => false :| s"incremental $a, full $b"
    }
    PropertyCheck.run("IncrementalLevelsEqualFull", prop, minSuccessfulTests = 300).orThrow
  }

  Then(
    """for any graph and change, nodes the change cannot reach keep their levels and every edge respects the levels"""
  ) { () =>
    val prop = Prop.forAllNoShrink(genCase) { (w, e, d) =>
      Dag.build(w, e) match
        case Left(c)     => false :| s"forward edges are acyclic: $c"
        case Right(base) =>
          base.update(d) match
            case Left(_)  => Prop.passed
            case Right(a) =>
              val succ = a.edges.toVector.groupMap(_._1)(_._2)
              val gone = d.removeNodes -- d.addNodes.keySet
              val seeds = d.addNodes.keySet ++ d.addEdges.map(_._2) ++ d.removeEdges.map(_._2) ++
                gone.flatMap(n => base.succ.getOrElse(n, Set.empty))
              var reach = seeds.filter(a.level.contains)
              var frontier = reach
              while frontier.nonEmpty do
                frontier = frontier.flatMap(n => succ.getOrElse(n, Vector.empty)) -- reach
                reach ++= frontier
              val untouched = a.level.keySet -- reach
              val ordered = a.edges.forall((x, y) => a.level(y) >= a.level(x) + a.weight(x))
              val kept = untouched.forall(n => base.level.get(n).contains(a.level(n)))
              (ordered :| "an edge breaks the levels") && (kept :| s"$w $e $d")
    }
    PropertyCheck.run("UnreachableLevelsUntouched", prop, minSuccessfulTests = 300).orThrow
  }

  Then(
    """for any sequence of creates, connects, disconnects and deletes, reassembly equals a full assembly"""
  ) { () =>
    val prop = Prop.forAllNoShrink(Gen.listOf(genOp)) { ops =>
      // The structure changes as an immutable instance tree, as mutations change it.
      var cur = Assembly.of(MutContainer())
      var root = cur.root
      var workers = Vector.empty[Worker]
      var conns = Vector.empty[Connection]
      var next = 0
      var ok = true
      var why = ""
      def withConns(r: Instance, cs: Vector[Connection]) = r.copy(connections = cs)
      ops.foreach { op =>
        // The tree after `op`, and the bookkeeping to keep if assembly accepts it.
        val step: (Instance, () => Unit) = op match
          case Op.Create =>
            val w = Worker(next)
            val used = root.all.map(_.definition).toSet
            val i = Elaborate
              .tree(w, Path.main / s"w$next", Placement(), used)
              .fold(e => throw e, identity)
            next += 1
            (root.copy(children = root.children :+ i), () => workers :+= w)
          case Op.Connect(i, j, delayed) if workers.nonEmpty =>
            val (a, b) = (workers(i % workers.size), workers(j % workers.size))
            if conns.exists(_.right.head eq b.in) then (root, () => ())
            else
              val c = Connection(Vector(a.out), Vector(b.in), Option.when(delayed)(1.ms))
              (withConns(root, root.connections :+ c), () => conns :+= c)
          case Op.Disconnect(k) if conns.nonEmpty =>
            val c = conns(k % conns.size)
            (
              withConns(root, root.connections.filterNot(_ eq c)),
              () => conns = conns.filterNot(_ eq c)
            )
          case Op.Delete(k) if workers.nonEmpty =>
            val w = workers(k % workers.size)
            val gone =
              root.connections.filter(c => (c.left.head eq w.out) || (c.right.head eq w.in))
            (
              root.copy(
                children = root.children.filterNot(_.definition eq w),
                connections = root.connections.filterNot(c => gone.exists(_ eq c))
              ),
              () =>
                conns = conns.filterNot(c => gone.exists(_ eq c))
                workers = workers.filterNot(_ eq w)
            )
          case _ => (root, () => ())
        val (changed, keep) = step
        if ok then
          (
            Try(Assembly.reassemble(cur, changed, Set(Path.main))),
            Try(assembleChecked(changed))
          ) match
            case (Success(a), Success(b)) =>
              if summary(a) != summary(b) then
                ok = false
                why = s"after $op: ${summary(a)} vs ${summary(b)}"
              cur = a
              root = changed
              keep()
            case (Failure(x), Failure(y)) =>
              // Rejected: the old tree stays.
              if !x.getMessage.contains("causality loop") || !y.getMessage.contains(
                  "causality loop"
                )
              then
                ok = false
                why = s"after $op: ${x.getMessage} / ${y.getMessage}"
            case (a, b) =>
              ok = false
              why = s"after $op: incremental $a, full $b"
      }
      ok :| why
    }
    PropertyCheck.run("ReassembleEqualsAssemble", prop, minSuccessfulTests = 300).orThrow
  }
