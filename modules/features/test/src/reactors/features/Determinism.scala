package reactors.features

import reactors.*
import reactors.Engine.Next
import reactors.RandomNetworks.*

import java.util.concurrent.ConcurrentLinkedQueue
import scala.collection.mutable

/** The observer of feature 029: what a run shows. */
object Observer:

  /** Canonical trace: the tags in order; at each tag the executed reactions sorted by name, each
    * with its writes sorted by port; then the final tag and the faults without a supervisor. Order
    * inside a tag is not observed: it is either fixed by the program or free (independent
    * reactions).
    */
  def canonical(r: RunResult): Vector[String] =
    val steps = r.trace.groupBy(_.tag).toVector.sortBy(_._1).flatMap { (t, es) =>
      es.map { e =>
        val w = e.writes.map((p, v) => s"$p=$v").sorted.mkString(", ")
        s"$t ${e.reaction} [$w]"
      }.sorted
    }
    steps ++ Vector(s"final ${r.finalTag}") ++ r.unhandled.sorted.map("unhandled " + _)

  /** The trace in commit order. */
  def raw(r: RunResult): Vector[String] = r.trace.map(_.toString)

  /** The first difference of two observations, for messages. */
  def diff(a: Vector[String], b: Vector[String]): String =
    a.zipAll(b, "<none>", "<none>")
      .zipWithIndex
      .collectFirst {
        case ((x, y), i) if x != y => s"line $i: $x | $y"
      }
      .getOrElse("equal")

  /** Merges the results of the federates of one run into one result. */
  def merge(rs: Vector[RunResult]): RunResult =
    RunResult(
      rs.map(_.startTime).min,
      rs.map(_.finalTag).max,
      rs.flatMap(_.trace),
      rs.flatMap(_.unhandled)
    )

/** How a tag's reactions are run and committed by [[ScheduleExplorer]] (spec `Execution.policy`).
  */
enum SchedulePolicy:
  /** The runtime's own: one level at a time on the worker pool; its writes commit after the level.
    */
  case LevelBarrier

  /** One reaction at a time in a random order that respects the precedence graph (not the levels);
    * each commits at once. The execution of the Lean semantics (Rossel et al. 2023).
    */
  case AnyTopologicalOrder

  /** Mutant: every triggered reaction at once on the worker pool, whatever its level; each reads at
    * its start and commits at its end, as a scheduler without levels would.
    */
  case IgnorePrecedence

/** A test-only driver of the shared [[Engine]] that explores schedules. It models a pool of
  * `workers` workers in virtual time: a reaction body takes a random duration in `[0, maxBody]` ns
  * (`seed` chooses durations and the order in which workers take ready reactions). Fast mode, no
  * federates, no mutations (`AnyTopologicalOrder` reads the precedence graph of the start).
  */
object ScheduleExplorer:

  def run(
      main: Reactor,
      cfg: RunConfig,
      policy: SchedulePolicy,
      workers: Int,
      seed: Long,
      maxBody: Long = 1000L
  ): RunResult =
    if !cfg.fast then throw ReactorError("schedule explorer: fast mode only")
    val asm = Assembly.of(main)
    if asm.hasMutations then throw ReactorError("schedule explorer: no mutations")
    val rnd = scala.util.Random(seed)
    var now = 0L
    val tasks = ConcurrentLinkedQueue[Long => Unit]()
    val platform = new Platform:
      def submit(f: Long => Unit): Unit = { val _ = tasks.add(f) }
      def submitBlocking(f: Long => Unit): Unit = submit(f)
    val prog = Engine.program(asm, cfg, 0L, platform)
    val preds: Map[Int, Vector[Int]] = asm.precedence.groupMap(_._2)(_._1)
    val active = mutable.ArrayBuffer.from(prog.schedulers)
    val results = mutable.Map.empty[Int, RunResult]

    def runTasks(): Boolean =
      var any = false
      var batch = Vector.empty[Long => Unit]
      while {
        batch = Iterator.continually(tasks.poll()).takeWhile(_ != null).toVector; batch.nonEmpty
      }
      do
        any = true
        rnd.shuffle(batch).foreach(_(now))
      any

    /** Every triggered reaction, of all levels. */
    def drain(s: Engine.Scheduler): Vector[Int] =
      Iterator.continually(s.nextBatch()).takeWhile(_.nonEmpty).flatten.toVector

    /** Start and end of each job on the worker pool, in the order the workers take them. */
    def pool(jobs: Vector[Int]): Vector[(Int, Long, Long)] =
      val picked = if workers > 1 then rnd.shuffle(jobs) else jobs
      val free = Array.fill(math.max(1, workers))(now)
      picked.map { rid =>
        val w = free.indices.minBy(free(_))
        val start = free(w)
        val end = start + 1 + (if maxBody > 0 then rnd.nextLong(maxBody + 1) else 0L)
        free(w) = end
        (rid, start, end)
      }

    def levelBarrier(s: Engine.Scheduler): Unit =
      var batch = s.nextBatch()
      while batch.nonEmpty do
        val jobs = pool(batch)
        val bufs = jobs.sortBy(_._2).map((rid, _, _) => s.runOne(rid, now))
        now = jobs.map(_._3).max
        s.commit(rnd.shuffle(bufs), now)
        batch = s.nextBatch()

    def anyTopologicalOrder(s: Engine.Scheduler): Unit =
      val triggered = mutable.Set.from(drain(s))
      val processed = mutable.Set.empty[Int]
      val all = asm.reactions.indices.toVector
      while processed.size < all.size do
        val ready =
          all.filter(r => !processed(r) && preds.getOrElse(r, Vector.empty).forall(processed))
        val r = ready(rnd.nextInt(ready.size))
        if triggered(r) then
          now += 1
          s.commit(Vector(s.runOne(r, now)), now)
          triggered ++= drain(s)
        processed += r
      if drain(s).nonEmpty then
        throw ReactorError("schedule explorer: a reaction was triggered late")

    def ignorePrecedence(s: Engine.Scheduler): Unit =
      var jobs = drain(s)
      var rounds = 0
      while jobs.nonEmpty do
        rounds += 1
        if rounds > 10_000 then throw ReactorError("schedule explorer: no end of tag")
        // (time, kind, order): ends (0) before starts (1) at one instant.
        val events = pool(jobs).zipWithIndex.flatMap { case ((rid, a, b), i) =>
          Vector((a, 1, i, rid), (b, 0, i, rid))
        }
        val bufs = mutable.Map.empty[Int, Engine.Buffer]
        events.sortBy(e => (e._1, e._2, e._3)).foreach { (t, kind, _, rid) =>
          now = math.max(now, t)
          if kind == 1 then bufs(rid) = s.runOne(rid, now)._2
          else s.commit(Vector(rid -> bufs(rid)), now)
        }
        jobs = drain(s)

    def processTag(s: Engine.Scheduler, g: Tag, last: Boolean): Unit =
      s.beginTag(g, now, last)
      if !s.ready(now) then throw ReactorError("schedule explorer: federates are not supported")
      policy match
        case SchedulePolicy.LevelBarrier        => levelBarrier(s)
        case SchedulePolicy.AnyTopologicalOrder => anyTopologicalOrder(s)
        case SchedulePolicy.IgnorePrecedence    => ignorePrecedence(s)
      s.endOfTag(g, now)

    def finish(s: Engine.Scheduler, t: Tag): Unit =
      results(s.enclave) = s.finishRun(t)
      active -= s

    def step(s: Engine.Scheduler): Boolean =
      s.resetSignal()
      s.next(now) match
        case Next.Await     => false
        case Next.Finish(t) =>
          processTag(s, t, last = true)
          finish(s, t)
          true
        case Next.Step(t, last) =>
          if !s.canProcess(t, now) then false
          else
            if s.begin(t, now) then
              processTag(s, t, last)
              if last then finish(s, t)
            true

    try
      while active.nonEmpty do
        val progress = runTasks() | rnd.shuffle(active.toVector).map(step).contains(true)
        if !progress then throw ReactorError("schedule explorer: no enclave can make progress")
    finally prog.release()
    prog.merge(results.toVector.sortBy(_._1).map(_._2))

/** A random network as a federation: one federate per node, one link per edge. */
final class RandomFederation(spec: NetSpec, coord: Coordination, delay: () => Unit = () => ())
    extends Federation(coord):
  val nodes: Vector[Federate[RNode]] = spec.nodes.zipWithIndex.map { (s, j) =>
    Federate.named(
      s"n$j",
      RNode(j, s, spec.inEdges(j).size, None, delay = delay),
      Host.local,
      None
    )
  }
  override def children = nodes
  override def connections = spec.nodes.indices.toVector.flatMap { j =>
    spec.inEdges(j).zipWithIndex.map { (e, c) =>
      Federation.link(nodes(e.from).out(_.out), nodes(j).in(_.ins(c)), e.delay.map(_.ns))
    }
  }

/** A random network with each node in its own enclave. */
final class RandomEnclaves(spec: NetSpec, delay: () => Unit = () => ()) extends Stateless:
  val nodes: Vector[Child.One[RNode]] = spec.nodes.zipWithIndex.map { (s, j) =>
    Child.named(s"n$j", RNode(j, s, spec.inEdges(j).size, None, delay = delay), enclave = true)
  }
  override def children = nodes
  override def connections = spec.nodes.indices.toVector.flatMap { j =>
    spec.inEdges(j).zipWithIndex.map { (e, c) =>
      val conn = nodes(e.from)(_.out) ~> nodes(j)(_.ins(c))
      e.delay.fold(conn)(d => conn.after(d.ns))
    }
  }
