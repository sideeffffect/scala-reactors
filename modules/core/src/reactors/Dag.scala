package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import scala.collection.mutable

/** A change to a [[Dag]]: nodes (with weights) and edges to remove and add. Removing a node also
  * removes its edges. Edges between absent nodes are ignored.
  */
final case class DagDelta[N](
    removeNodes: Set[N] = Set.empty[N],
    addNodes: Map[N, Int] = Map.empty[N, Int],
    removeEdges: Set[(N, N)] = Set.empty[(N, N)],
    addEdges: Set[(N, N)] = Set.empty[(N, N)]
):
  def ++(o: DagDelta[N]): DagDelta[N] =
    DagDelta(
      removeNodes ++ o.removeNodes,
      addNodes ++ o.addNodes,
      removeEdges ++ o.removeEdges,
      addEdges ++ o.addEdges
    )
  def isEmpty: Boolean =
    removeNodes.isEmpty && addNodes.isEmpty && removeEdges.isEmpty && addEdges.isEmpty

/** An immutable node-weighted directed acyclic graph with longest-path levels:
  * `level(v) = max(0, max over predecessors p of level(p) + weight(p))`.
  *
  * The precedence graph of a reactor program is a `Dag` over reactions (weight 1) and ports (weight
  * 0), so the level of a reaction is the number of reactions on the longest path before it.
  * [[update]] recomputes levels only downstream of the change.
  *
  * Kernel: [[update]] and `relevel` use local mutable maps and a queue, because Kahn's algorithm is
  * a worklist of in-degree counters (not a speed claim: no benchmark exists). They are local to one
  * call and never escape; the graph itself is immutable.
  */
final class Dag[N] private (
    val succ: Map[N, Set[N]],
    val pred: Map[N, Set[N]],
    val weight: Map[N, Int],
    val level: Map[N, Int]
):
  def nodes: Iterable[N] = weight.keys
  def size: Int = weight.size
  def edges: Iterator[(N, N)] = succ.iterator.flatMap((a, bs) => bs.iterator.map(a -> _))

  /** Applies `d`. Levels change only for nodes reachable from the change. `Left` holds the nodes
    * left over by Kahn's algorithm (each is on a cycle or downstream of one).
    */
  def update(d: DagDelta[N]): Either[Set[N], Dag[N]] =
    val gone = d.removeNodes -- d.addNodes.keySet
    val w = weight -- gone ++ d.addNodes
    // Successors of removed nodes lose a predecessor.
    val orphaned = gone.iterator.flatMap(n => succ.getOrElse(n, Set.empty)).toSet
    var s = succ
    var p = pred
    // Touch only the neighbours of removed nodes, not the whole graph.
    gone.foreach { n =>
      succ.getOrElse(n, Set.empty).foreach(m => p = p.updatedWith(m)(_.map(_ - n)))
      pred.getOrElse(n, Set.empty).foreach(m => s = s.updatedWith(m)(_.map(_ - n)))
    }
    s = s -- gone
    p = p -- gone
    def del(a: N, b: N): Unit =
      s = s.updatedWith(a)(_.map(_ - b))
      p = p.updatedWith(b)(_.map(_ - a))
    def add(a: N, b: N): Unit =
      s = s.updated(a, s.getOrElse(a, Set.empty) + b)
      p = p.updated(b, p.getOrElse(b, Set.empty) + a)
    d.removeEdges.foreach((a, b) => del(a, b))
    val added = d.addEdges.filter((a, b) => w.contains(a) && w.contains(b))
    added.foreach((a, b) => add(a, b))
    val seeds = d.addNodes.keySet ++ added.map(_._2) ++
      d.removeEdges.map(_._2).filter(w.contains) ++ (orphaned -- gone) ++
      // A changed weight changes the levels after the node.
      d.addNodes.keysIterator.flatMap(n => s.getOrElse(n, Set.empty))
    Dag.relevel(s, p, w, level -- gone, seeds)

object Dag:
  def empty[N]: Dag[N] = Dag(Map.empty, Map.empty, Map.empty, Map.empty)

  /** Builds a graph from scratch (full recomputation of levels). */
  def build[N](nodes: Map[N, Int], edges: Iterable[(N, N)]): Either[Set[N], Dag[N]] =
    val s = mutable.Map.empty[N, Set[N]]
    val p = mutable.Map.empty[N, Set[N]]
    edges.foreach { (a, b) =>
      if nodes.contains(a) && nodes.contains(b) then
        s(a) = s.getOrElse(a, Set.empty) + b
        p(b) = p.getOrElse(b, Set.empty) + a
    }
    relevel(s.toMap, p.toMap, nodes, Map.empty, nodes.keySet)

  /** Kahn's algorithm restricted to the nodes reachable from `seeds`; other levels are kept. */
  private def relevel[N](
      s: Map[N, Set[N]],
      p: Map[N, Set[N]],
      w: Map[N, Int],
      old: Map[N, Int],
      seeds: Set[N]
  ): Either[Set[N], Dag[N]] =
    val affected = mutable.Set.empty[N]
    val stack = mutable.Stack.from(seeds.filter(w.contains))
    while stack.nonEmpty do
      val n = stack.pop()
      if affected.add(n) then s.getOrElse(n, Set.empty).foreach(stack.push)
    val indeg = mutable.Map.empty[N, Int]
    affected.foreach(n => indeg(n) = p.getOrElse(n, Set.empty).count(affected.contains))
    val level = mutable.Map.from(old)
    val queue = mutable.Queue.from(affected.filter(indeg(_) == 0))
    var done = 0
    while queue.nonEmpty do
      val n = queue.dequeue()
      done += 1
      level(n) = p.getOrElse(n, Set.empty).iterator.map(q => level(q) + w(q)).maxOption.getOrElse(0)
      s.getOrElse(n, Set.empty).foreach { m =>
        indeg(m) -= 1
        if indeg(m) == 0 then queue.enqueue(m)
      }
    if done < affected.size then Left(affected.filter(indeg(_) > 0).toSet)
    else Right(Dag(s, p, w, level.toMap))
