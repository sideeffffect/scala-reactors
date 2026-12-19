package reactors

import org.scalacheck.{Gen, Shrink}

import scala.collection.mutable

/** Random reactor networks for property tests, plus an independent reference simulator.
  *
  * A network has nodes `0 until n`. Each node has an optional periodic timer, an optional logical
  * action, one input per incoming edge (`in0`, `in1`, ...), one output, a counter state and one to
  * three reactions. Each reaction has its own triggers, reads every input, writes the output and
  * may schedule the action. Forward edges (`i < j`) may be undelayed; backward edges always carry a
  * positive delay, so the network has no causality loop and no Zeno cycle.
  *
  * Nodes may sit in composite reactors (`groups`, up to two levels deep). An edge between nodes in
  * different composites passes up and down through pass-through ports `x<edge>` of the composites
  * (LF `Hierarchy.lf`); its delay is on the connection at the level of the lowest common container.
  * Pass-through connections do not change the semantics, so the oracles stay flat; a composite can
  * make a loop at the reactor level that is no loop at the reaction level.
  */
object RandomNetworks:

  /** `delay`: `None` = undelayed, `Some(ns)` = `after ns` (0 adds one microstep). */
  final case class Edge(from: Int, to: Int, delay: Option[Long])

  /** Triggers (input channels, timer, action), body style, and whether it schedules the action. A
    * reaction triggered by the action never schedules it: that keeps `after 0` chains finite.
    */
  final case class RSpec(
      inputs: Vector[Int],
      timer: Boolean,
      action: Boolean,
      pure: Boolean,
      schedules: Boolean
  ):
    def hasTrigger: Boolean = inputs.nonEmpty || timer || action

  /** Timer `(offset, period)` in ns, period 0 fires once; action min delay in ns. */
  final case class NodeSpec(
      timer: Option[(Long, Long)],
      action: Option[Long],
      reactions: Vector[RSpec]
  )

  /** `groups(j)`: the composite of node `j` (-1: top level); `groupParent(g)`: the composite that
    * contains composite `g` (-1: top level; always `< g`). Both empty: a flat network.
    */
  final case class NetSpec(
      nodes: Vector[NodeSpec],
      edges: Vector[Edge],
      groups: Vector[Int] = Vector.empty,
      groupParent: Vector[Int] = Vector.empty
  ):
    def inEdges(j: Int): Vector[Edge] = edges.filter(_.to == j)
    def outEdges(i: Int): Vector[Edge] = edges.filter(_.from == i)

    /** The composite of node `j`, -1 at the top level. */
    def groupOf(j: Int): Int = if groups.isEmpty then -1 else groups(j)

    /** Composites around node `j`, innermost first. */
    def chain(j: Int): List[Int] =
      List.unfold(groupOf(j))(g => Option.when(g >= 0)(g -> groupParent(g)))

    /** Path of node `j` below the main reactor: `g0.g1.n3`. */
    def path(j: Int): String = (chain(j).reverse.map(g => s"g$g") :+ s"n$j").mkString(".")

    /** Edges in the order of their destination inputs (the order connections are declared). */
    def edgeOrder: Vector[Int] =
      nodes.indices.toVector.flatMap(j => inEdges(j).map(edges.indexOf))

    /** For edge `k`: the composites it leaves (innermost first), the scope that declares the
      * delayed connection (-1: main), and the composites it enters (outermost first).
      */
    def route(k: Int): (List[Int], Int, List[Int]) =
      val e = edges(k)
      val (ca, cb) = (chain(e.from), chain(e.to))
      val common = ca.toSet.intersect(cb.toSet)
      val lca = ca.find(common.contains).getOrElse(-1)
      (ca.takeWhile(_ != lca), lca, cb.takeWhile(_ != lca).reverse)

    override def toString: String =
      val ns = nodes.zipWithIndex.flatMap { (s, i) =>
        s"  n$i timer=${s.timer} action=${s.action}" +: s.reactions.map(r => s"    $r")
      }
      val es = edges.map(e => s"  n${e.from} -> n${e.to} after ${e.delay}")
      val gs = Option.when(groups.nonEmpty)(s"  groups=$groups parents=$groupParent").toVector
      (ns ++ es ++ gs).mkString("NetSpec(\n", "\n", "\n)")

  object NetSpec:
    /** Output of a reaction: depends on node, reaction, fire count, what it sees. */
    def combine(
        idx: Int,
        r: Int,
        count: Int,
        timer: Boolean,
        action: Option[Int],
        ins: Vector[Option[Int]]
    ): Int =
      val seed = idx * 1000003 + r * 65537 + count * 7919 + (if timer then 1 else 0) +
        action.fold(5)(_ * 13)
      ins.zipWithIndex.foldLeft(seed) { case (acc, (v, c)) =>
        acc * 31 + v.fold(-1 - c)(_ * 17 + c)
      }

    /** The action is scheduled when the node's count is a multiple of this. */
    val ScheduleEvery = 3

  private val ms = 1000000L

  // ------------------------------------------------------------------ generators

  /** With `loops`, backward edges may be undelayed, so causality loops are possible. */
  def genNet(maxNodes: Int = 8, loops: Boolean = false, nested: Boolean = true): Gen[NetSpec] =
    for
      n <- Gen.choose(1, maxNodes)
      fwd <- if n > 1 then Gen.listOf(genForward(n)).map(_.take(3 * n)) else Gen.const(Nil)
      bwd <- Gen.listOf(genBackward(n, loops)).map(_.take(n / 2))
      edges = (fwd ++ bwd).distinctBy(e => (e.from, e.to)).toVector
      nodes <- Gen.sequence[Vector[NodeSpec], NodeSpec](
        (0 until n).map(j => genNode(edges.count(_.to == j)))
      )
      (groups, parents) <- if nested then genGroups(n) else Gen.const((Vector.empty, Vector.empty))
    yield NetSpec(nodes, edges, groups, parents)

  /** Zero to two composites; the second may sit inside the first. */
  private def genGroups(n: Int): Gen[(Vector[Int], Vector[Int])] =
    Gen.frequency(2 -> Gen.const(0), 2 -> Gen.const(1), 2 -> Gen.const(2)).flatMap { g =>
      if g == 0 then Gen.const((Vector.empty, Vector.empty))
      else
        for
          parents <- Gen.sequence[Vector[Int], Int]((0 until g).map(i => Gen.choose(-1, i - 1)))
          groups <- Gen.listOfN(n, Gen.frequency(2 -> Gen.const(-1), g -> Gen.choose(0, g - 1)))
        yield (groups.toVector, parents)
    }

  private def genNode(width: Int): Gen[NodeSpec] =
    for
      offset <- Gen.choose(0L, 10L).map(_ * ms)
      period <- Gen.frequency(1 -> Gen.const(0L), 4 -> Gen.choose(1L, 15L).map(_ * ms))
      hasTimer <- if width == 0 then Gen.const(true) else Gen.prob(0.3)
      action <- Gen.frequency(
        3 -> Gen.const(None),
        1 -> Gen.const(Some(0L)),
        1 -> Gen.choose(1L, 8L).map(d => Some(d * ms))
      )
      k <- Gen.frequency(3 -> Gen.const(1), 2 -> Gen.const(2), 1 -> Gen.const(3))
      rs <- Gen.listOfN(k, genReaction(width, hasTimer, action.isDefined))
    yield normalizeNode(NodeSpec(Option.when(hasTimer)(offset -> period), action, rs.toVector))

  private def genReaction(width: Int, timer: Boolean, action: Boolean): Gen[RSpec] =
    for
      ins <- Gen.someOf(0 until width).map(_.toVector.sorted)
      t <- if timer then Gen.prob(0.6) else Gen.const(false)
      a <- if action then Gen.prob(0.5) else Gen.const(false)
      pure <- Gen.prob(0.5)
      sched <- if action && !a then Gen.prob(0.7) else Gen.const(false)
    yield RSpec(ins, t, a, pure, sched)

  private val genDelay: Gen[Long] = Gen.choose(1L, 12L).map(_ * ms)

  /** Forward edge `a -> b`, `a < b`: undelayed, `after 0` or `after d`. Needs `n >= 2`. */
  private def genForward(n: Int): Gen[Edge] =
    for
      a <- Gen.choose(0, n - 2)
      b <- Gen.choose(a + 1, n - 1)
      d <- Gen.frequency(4 -> Gen.const(None), 1 -> Gen.const(Some(0L)), 2 -> genDelay.map(Some(_)))
    yield Edge(a, b, d)

  /** Backward edge or self loop. The delay is positive (a cycle of `after 0` is Zeno), or absent
    * with `loops`.
    */
  private def genBackward(n: Int, loops: Boolean): Gen[Edge] =
    for
      b <- Gen.choose(0, n - 1)
      a <- Gen.choose(b, n - 1)
      d <- if loops then Gen.option(genDelay) else genDelay.map(Some(_))
    yield Edge(a, b, d)

  // ------------------------------------------------------------------ invariants and shrinking

  /** Makes a node valid for `width` inputs: drops dangling triggers, removes reactions without a
    * trigger, and gives a node with no reaction a timer and a timer reaction.
    */
  private def normalizeNode(s: NodeSpec, width: Int = Int.MaxValue): NodeSpec =
    val rs = s.reactions
      .map(r =>
        r.copy(
          inputs = r.inputs.filter(_ < width),
          timer = r.timer && s.timer.isDefined,
          action = r.action && s.action.isDefined
        )
      )
      .map(r => r.copy(schedules = r.schedules && s.action.isDefined && !r.action))
      .filter(_.hasTrigger)
    if rs.nonEmpty then s.copy(reactions = rs)
    else
      val t = s.timer.getOrElse(0L -> 0L)
      s.copy(timer = Some(t), reactions = Vector(RSpec(Vector.empty, true, false, false, false)))

  /** True when the spec satisfies every invariant that [[genNet]] guarantees. */
  def valid(spec: NetSpec, loops: Boolean = false): Boolean =
    val n = spec.nodes.size
    val gs = spec.groupParent.size
    n > 0 &&
    (spec.groups.isEmpty && gs == 0 || spec.groups.size == n && gs > 0) &&
    spec.groups.forall(g => g >= -1 && g < gs) &&
    spec.groupParent.zipWithIndex.forall((p, g) => p >= -1 && p < g) &&
    spec.edges.forall(e => e.from >= 0 && e.to >= 0 && e.from < n && e.to < n) &&
    spec.edges.map(e => (e.from, e.to)).distinct.size == spec.edges.size &&
    spec.edges.forall(e => e.from < e.to || loops || e.delay.exists(_ > 0)) &&
    spec.nodes.indices.forall(j =>
      normalizeNode(spec.nodes(j), spec.inEdges(j).size) == spec.nodes(j)
    )

  /** Removes edge `k` and renumbers the input channels of its target. */
  private def dropEdge(spec: NetSpec, k: Int): NetSpec =
    val e = spec.edges(k)
    val ch = spec.inEdges(e.to).indexOf(e)
    val target = spec.nodes(e.to)
    val rs = target.reactions.map(r =>
      r.copy(inputs = r.inputs.filter(_ != ch).map(c => if c > ch then c - 1 else c))
    )
    val edges = spec.edges.patch(k, Nil, 1)
    val node = normalizeNode(target.copy(reactions = rs), edges.count(_.to == e.to))
    spec.copy(nodes = spec.nodes.updated(e.to, node), edges = edges)

  /** Removes node `k`, its edges, and renumbers the rest (edge direction is kept). */
  private def dropNode(spec: NetSpec, k: Int): NetSpec =
    val touching = spec.edges.indices.filter(i => spec.edges(i).from == k || spec.edges(i).to == k)
    val s = touching.reverse.foldLeft(spec)(dropEdge)
    def re(i: Int) = if i > k then i - 1 else i
    s.copy(
      nodes = s.nodes.patch(k, Nil, 1),
      edges = s.edges.map(e => Edge(re(e.from), re(e.to), e.delay)),
      groups = s.groups.patch(k, Nil, 1)
    )

  /** Shrinks by removing nodes, edges, reactions, timers and actions; each step keeps [[valid]]. */
  given Shrink[NetSpec] = Shrink.withLazyList { spec =>
    def node(j: Int, f: NodeSpec => NodeSpec) =
      spec.copy(nodes =
        spec.nodes.updated(j, normalizeNode(f(spec.nodes(j)), spec.inEdges(j).size))
      )
    val n = spec.nodes.size
    val flat = spec.copy(groups = Vector.empty, groupParent = Vector.empty)
    val steps =
      LazyList(flat).filter(_ => spec.groups.nonEmpty) #:::
        LazyList.from(0 until n).filter(_ => n > 1).map(dropNode(spec, _)) #:::
        LazyList
          .from(0 until n)
          .filter(spec.groupOf(_) >= 0)
          .map(j => spec.copy(groups = spec.groups.updated(j, -1))) #:::
        LazyList.from(spec.edges.indices).map(dropEdge(spec, _)) #:::
        LazyList.from(0 until n).flatMap { j =>
          val s = spec.nodes(j)
          LazyList.from(s.reactions.indices).filter(_ => s.reactions.size > 1).map { r =>
            node(j, x => x.copy(reactions = x.reactions.patch(r, Nil, 1)))
          } #::: LazyList(
            node(j, _.copy(action = None)),
            node(j, _.copy(timer = None)),
            node(j, x => x.copy(reactions = x.reactions.map(_.copy(pure = false))))
          )
        }
    steps.filter(_ != spec).distinct
  }

  // ------------------------------------------------------------------ reactors

  /** `deadline`: every reaction gets this deadline; its handler writes [[RNode.Late]]. `hints`:
    * deadline hints by (node, reaction), for deadline priority. `delay` runs first in every body
    * (feature 029: random body durations). Built from data: the reactions are dynamic (checked at
    * run time) and each writes `count`, so the reactions of a node keep their LF order.
    */
  final class RNode(
      idx: Int,
      spec: NodeSpec,
      width: Int,
      deadline: Option[Duration] = None,
      hints: Map[(Int, Int), Duration] = Map.empty,
      delay: () => Unit = () => ()
  ) extends cap.Reactor:
    lfClassName(s"N$idx")
    val ins: Vector[cap.Input[Int]] = Vector.tabulate(width)(c => inputNamed[Int](s"in$c", "Int"))
    val out: cap.Output[Int] = outputNamed[Int]("out", "Int")
    val t: Option[cap.Timer] =
      spec.timer.map((o, p) => timerNamed("t", Duration.nanos(o), Option.when(p > 0)(p.ns)))
    val a: Option[cap.LogicalAction[Int]] = spec.action.map(d =>
      logicalActionNamed[Int]("a", Duration.nanos(d), None, Policy.Defer, "Int")
    )
    val count = stateNamed[Int]("count", () => 0, reset = false, "Int", "0")
    spec.reactions.zipWithIndex.foreach { (rs, r) =>
      val trig: Vector[cap.Trigger] =
        rs.inputs.map(ins).toVector ++ t.filter(_ => rs.timer) ++ a.filter(_ => rs.action)
      val uses: Vector[cap.Source] = ins.indices.filterNot(rs.inputs.contains).map(ins).toVector
      val sched = a.filter(_ => rs.schedules)
      val effs: Vector[cap.Effect] = out +: sched.toVector
      val b = dynamicReaction(trig).sources(uses).effects(effs).write(count)
      def due(c: Int) = c % NetSpec.ScheduleEvery == 0
      val rx = if rs.pure then
        b.pure {
          delay()
          val c = count.get + 1
          val act = a.filter(_ => rs.action).flatMap(_.getOption)
          val x =
            NetSpec.combine(idx, r, c, rs.timer && t.exists(_.isPresent), act, ins.map(_.getOption))
          (out := x) ++ (count := c) ++
            cap.Effects.all(sched.filter(_ => due(c)).map(_.scheduled(x)))
        }
      else
        b {
          delay()
          count.update(_ + 1)
          val c = count.get
          val act = a.filter(_ => rs.action).flatMap(_.getOption)
          val x =
            NetSpec.combine(idx, r, c, rs.timer && t.exists(_.isPresent), act, ins.map(_.getOption))
          out.set(x)
          sched.filter(_ => due(c)).foreach(_.schedule(x))
        }
      deadline.foreach(d => rx.deadline(d)(out.set(RNode.Late)))
      hints.get(idx -> r).foreach(rx.deadlineHint)
    }

  object RNode:
    val Late: Int = Int.MinValue

  /** The reactor of scope `scope` (-1: the whole network; else composite `g<scope>`): its nodes and
    * composites, the pass-through ports `x<edge>` of a composite, and the connections that the
    * scope declares.
    */
  abstract class RScope(
      spec: NetSpec,
      scope: Int,
      deadline: Option[Duration],
      hints: Map[(Int, Int), Duration],
      delay: () => Unit
  ) extends cap.Reactor:
    private val routes = spec.edges.indices.map(spec.route).toVector
    private val order = spec.edgeOrder

    /** Pass-through ports of this composite, by edge. */
    val xin: Map[Int, cap.Input[Int]] = order
      .filter(k => routes(k)._3.contains(scope))
      .map(k => k -> inputNamed[Int](s"x$k", "Int"))
      .toMap
    val xout: Map[Int, cap.Output[Int]] = order
      .filter(k => routes(k)._1.contains(scope))
      .map(k => k -> outputNamed[Int](s"x$k", "Int"))
      .toMap

    val nodes: Map[Int, RNode] = spec.nodes.indices
      .filter(spec.groupOf(_) == scope)
      .map(j =>
        j -> childNamed(
          s"n$j",
          RNode(j, spec.nodes(j), spec.inEdges(j).size, deadline, hints, delay)
        )
      )
      .toMap
    val subs: Map[Int, RGroup] = spec.groupParent.indices
      .filter(spec.groupParent(_) == scope)
      .map(g => g -> childNamed(s"g$g", RGroup(spec, g, deadline, hints, delay)))
      .toMap

    private def source(k: Int): cap.Ports[?] = nodes(spec.edges(k).from).out
    private def sink(k: Int): cap.Ports[?] =
      val e = spec.edges(k)
      nodes(e.to).ins(spec.inEdges(e.to).indexOf(e))

    // The graph comes from data: connections are dynamic (the assembly checks them).
    private def link(a: cap.Ports[?], b: cap.Ports[?], d: Option[Duration]): Unit =
      val _ = connectAll(Vector(a), Vector(b), iterated = false, d, physical = false)

    order.foreach { k =>
      val (up, lca, down) = routes(k)
      if lca == scope then
        val src = up.lastOption.fold(source(k))(g => subs(g).xout(k))
        val dst = down.headOption.fold(sink(k))(g => subs(g).xin(k))
        spec.edges(k).delay match
          case None    => link(src, dst, None)
          case Some(d) => link(src, dst, Some(d.ns))
      val u = up.indexOf(scope)
      if u >= 0 then link(if u == 0 then source(k) else subs(up(u - 1)).xout(k), xout(k), None)
      val d = down.indexOf(scope)
      if d >= 0 then
        link(xin(k), if d == down.size - 1 then sink(k) else subs(down(d + 1)).xin(k), None)
    }

  /** Composite `g<id>` of a nested network. */
  final class RGroup(
      spec: NetSpec,
      id: Int,
      deadline: Option[Duration],
      hints: Map[(Int, Int), Duration],
      delay: () => Unit
  ) extends RScope(spec, id, deadline, hints, delay):
    lfClassName(s"G$id")

  final class RNet(
      spec: NetSpec,
      deadline: Option[Duration] = None,
      hints: Map[(Int, Int), Duration] = Map.empty,
      delay: () => Unit = () => ()
  ) extends RScope(spec, -1, deadline, hints, delay)

  /** [[RNet]] as an engine reactor, for the assembly, the runtimes and the tools. */
  def net(
      spec: NetSpec,
      deadline: Option[Duration] = None,
      hints: Map[(Int, Int), Duration] = Map.empty,
      delay: () => Unit = () => ()
  ): Reactor = cap.Program.coreOf(RNet(spec, deadline, hints, delay))

  // ------------------------------------------------------------------ graph oracle

  /** Undelayed edges as `(from, to)` between nodes. */
  def undelayed(spec: NetSpec): Set[(Int, Int)] =
    spec.edges.filter(_.delay.isEmpty).map(e => e.from -> e.to).toSet

  /** Precedence edges between reactions `(node, index)`, from the LF rules: reactions of one
    * reactor run in declaration order; every reaction reads every input, so an undelayed edge
    * orders every reaction of its source before every reaction of its target.
    */
  def precedence(spec: NetSpec): Set[((Int, Int), (Int, Int))] =
    val local = for
      (s, j) <- spec.nodes.zipWithIndex
      a <- s.reactions.indices
      b <- (a + 1) until s.reactions.size
    yield (j, a) -> (j, b)
    val cross = for
      (i, j) <- undelayed(spec).toVector
      a <- spec.nodes(i).reactions.indices
      b <- spec.nodes(j).reactions.indices
    yield (i, a) -> (j, b)
    (local ++ cross).toSet

  /** Level of each reaction `(node, index)`: longest precedence path that ends in it. `None` on a
    * cycle.
    */
  def expectedLevels(spec: NetSpec): Option[Map[(Int, Int), Int]] =
    val nodes = spec.nodes.zipWithIndex.flatMap((s, j) => s.reactions.indices.map(j -> _))
    val edges = precedence(spec).toVector
    val lv = mutable.Map.from(nodes.map(_ -> 0))
    // Bellman-Ford style relaxation: |V| rounds settle any DAG; change in one more means a cycle.
    def relax(): Boolean =
      var changed = false
      for (x, y) <- edges if lv(y) < lv(x) + 1 do
        lv(y) = lv(x) + 1
        changed = true
      changed
    nodes.foreach(_ => relax())
    Option.when(!relax())(lv.toMap)

  /** The same network as LF text (bodies empty), for differential tests of the LF tools. */
  def toLf(spec: NetSpec): String =
    def time(ns: Long) = Duration.nanos(ns).show
    val classes = spec.nodes.zipWithIndex.map { (s, j) =>
      val w = spec.inEdges(j).size
      val ins = (0 until w).map(c => s"  input in$c: Int")
      val timer = s.timer.map((o, p) => s"  timer t(${time(o)}, ${time(p)})")
      val action = s.action.map(d => s"  logical action a(${time(d)}): Int")
      val reactions = s.reactions.map { r =>
        val trig = r.inputs.map(c => s"in$c") ++ Option.when(r.timer)("t") ++
          Option.when(r.action)("a")
        val uses = (0 until w).filterNot(r.inputs.contains).map(c => s"in$c")
        val effs = "out" +: Option.when(r.schedules)("a").toSeq
        s"  reaction(${trig.mkString(", ")}) ${uses.mkString(", ")} -> ${effs.mkString(", ")} {= =}"
      }
      (Vector(s"reactor N$j {") ++ ins ++ Vector("  output out: Int") ++ timer ++ action ++
        Vector("  state count: Int = 0") ++ reactions ++ Vector("}")).mkString("\n")
    }
    val routes = spec.edges.indices.map(spec.route).toVector
    val order = spec.edgeOrder
    // The members of scope `scope`, as RScope declares them.
    def members(scope: Int): Vector[String] =
      val xin = order.filter(k => routes(k)._3.contains(scope)).map(k => s"  input x$k: Int")
      val xout = order.filter(k => routes(k)._1.contains(scope)).map(k => s"  output x$k: Int")
      val nodes = spec.nodes.indices.filter(spec.groupOf(_) == scope).map(j => s"  n$j = new N$j()")
      val subs =
        spec.groupParent.indices.filter(spec.groupParent(_) == scope).map(g => s"  g$g = new G$g()")
      def source(k: Int) = s"n${spec.edges(k).from}.out"
      def sink(k: Int) =
        val e = spec.edges(k)
        s"n${e.to}.in${spec.inEdges(e.to).indexOf(e)}"
      val conns = order.flatMap { k =>
        val (up, lca, down) = routes(k)
        val across = Option.when(lca == scope) {
          val src = up.lastOption.fold(source(k))(g => s"g$g.x$k")
          val dst = down.headOption.fold(sink(k))(g => s"g$g.x$k")
          s"  $src -> $dst" + spec.edges(k).delay.fold("")(d => s" after ${time(d)}")
        }
        val u = up.indexOf(scope)
        val leave = Option.when(u >= 0)(
          s"  ${if u == 0 then source(k) else s"g${up(u - 1)}.x$k"} -> x$k"
        )
        val d = down.indexOf(scope)
        val enter = Option.when(d >= 0)(
          s"  x$k -> ${if d == down.size - 1 then sink(k) else s"g${down(d + 1)}.x$k"}"
        )
        across.toVector ++ leave ++ enter
      }
      xin ++ xout ++ nodes ++ subs ++ conns
    val groups = spec.groupParent.indices.map { g =>
      (Vector(s"reactor G$g {") ++ members(g) ++ Vector("}")).mkString("\n")
    }
    (Vector("target Scala") ++ classes ++ groups ++ Vector("main reactor {") ++ members(-1) ++
      Vector("}")).mkString("\n")

  // ------------------------------------------------------------------ reference model

  /** One expected reaction execution: tag (relative), reaction index, value written to `out`. */
  final case class Fired(tag: Tag, reaction: Int, value: Int):
    override def toString: String = s"$tag r$reaction $value"

  /** Expected executions per node, for events up to `timeout` (inclusive, microstep 0, as the
    * runtime stops at `(timeout, 0)`). Written from the LF semantics, not from the runtime code: a
    * priority queue of tags; at each tag, nodes run in index order (a topological order of the
    * undelayed edges) and reactions of a node in declaration order.
    */
  def simulate(spec: NetSpec, timeoutNs: Long): Map[Int, Vector[Fired]] =
    val limit = Tag(timeoutNs, 0)
    val lt = Ordering[Tag].lt
    // Event key: (node, channel) for an input, (node, -1) for the action.
    val pending = mutable.TreeMap.empty[Tag, mutable.Map[(Int, Int), Int]](using Ordering[Tag])
    // Handbook rule: an event that meets an event of the same trigger at the same tag moves to the
    // next free microstep ("pile up"); nothing is overwritten.
    def post(tag: Tag, key: (Int, Int), v: Int): Unit =
      val free = Iterator
        .iterate(tag)(_.nextMicrostep)
        .find(t => !pending.get(t).exists(_.contains(key)))
        .get
      if !lt(limit, free) then pending.getOrElseUpdate(free, mutable.Map.empty)(key) = v
    val timerTags = mutable.TreeSet.empty[Tag](using Ordering[Tag])
    spec.nodes.foreach(_.timer.foreach { (o, p) =>
      if p == 0 then timerTags += Tag(o, 0)
      else Iterator.iterate(o)(_ + p).takeWhile(_ <= timeoutNs).foreach(x => timerTags += Tag(x, 0))
    })
    timerTags.filterNot(lt(limit, _)).foreach(pending.getOrElseUpdate(_, mutable.Map.empty))
    val ins = spec.nodes.indices.map(spec.inEdges).toVector
    val counts = Array.fill(spec.nodes.size)(0)
    val out = mutable.Map.empty[Int, Vector[Fired]].withDefaultValue(Vector.empty)
    while pending.nonEmpty do
      val (tag, msgs) = pending.head
      pending -= tag
      spec.nodes.zipWithIndex.foreach { (node, j) =>
        val timer = node.timer.exists { (o, p) =>
          tag.microstep == 0 && tag.time >= o && (if p == 0 then tag.time == o
                                                  else (tag.time - o) % p == 0)
        }
        val chans = ins(j).indices.map(c => msgs.get((j, c))).toVector
        val act = msgs.get((j, -1))
        var written: Option[Int] = None
        node.reactions.zipWithIndex.foreach { (r, ri) =>
          val fires =
            (r.timer && timer) || r.inputs.exists(chans(_).isDefined) || (r.action && act.isDefined)
          if fires then
            counts(j) += 1
            val v =
              NetSpec.combine(j, ri, counts(j), r.timer && timer, act.filter(_ => r.action), chans)
            out(j) = out(j) :+ Fired(tag, ri, v)
            written = Some(v)
            if r.schedules && counts(j) % NetSpec.ScheduleEvery == 0 then
              post(tag.delay(node.action.get.ns), (j, -1), v)
        }
        // Connections carry the last value written at this tag.
        written.foreach { v =>
          spec.outEdges(j).foreach { e =>
            val key = (e.to, ins(e.to).indexOf(e))
            e.delay match
              case None    => msgs(key) = v
              case Some(d) => post(tag.delay(d.ns), key, v)
          }
        }
      }
    out.toMap

  /** Executions of node `j` as lines `tag rN value`, from a trace whose node prefix is `prefix`. */
  def fired(trace: Vector[TraceEntry], prefix: String, spec: NetSpec): Map[Int, String] =
    spec.nodes.indices.map { j =>
      val p = s"$prefix.${spec.path(j)}."
      j -> trace
        .filter(_.reaction.startsWith(p))
        .map { e =>
          val r = e.reaction.stripPrefix(p).stripPrefix("reaction_").toInt - 1
          val v = e.writes.collectFirst { case (port, v) if port == p + "out" => v }
          s"${e.tag} r$r ${v.getOrElse("-")}"
        }
        .mkString("\n")
    }.toMap

  def expected(spec: NetSpec, timeoutNs: Long): Map[Int, String] =
    val m = simulate(spec, timeoutNs)
    spec.nodes.indices.map(j => j -> m.getOrElse(j, Vector.empty).mkString("\n")).toMap
