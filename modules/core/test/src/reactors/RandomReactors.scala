package reactors

import language.experimental.captureChecking
import language.experimental.safe

/** Specs and reactors of [[RandomNetworks]] (capture-checked, safe mode). */
object RandomReactors:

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

  // ------------------------------------------------------------------ reactors

  /** `deadline`: every reaction gets this deadline; its handler writes [[RNode.Late]]. `hints`:
    * deadline hints by (node, reaction), for deadline priority. Bodies are pure: jitter of body
    * durations is a cost of the platform (`BodyTime.Virtual`), given with the run.
    */
  final class RNode(
      idx: Int,
      spec: NodeSpec,
      width: Int,
      deadline: Option[Duration] = None,
      hints: Map[(Int, Int), Duration] = Map.empty
  ) extends Reactor:
    type S <: RNode.Shape[S]
    def initial: S = Rec.of[S](count = 0)
    override def className: String = s"N$idx"
    // Pure views: the triggers and effects of the reactions depend on the spec (data), so the
    // reactions are built by a fold and checked at assembly, not by capture checking.
    val ins: Vector[Input[Int]^{}] =
      Elements.tabulate(width)(c => Input.named[Int](s"in$c", "Int"))
    val out: Output[Int] = Output.named[Int]("out", "Int")
    val t: Option[Timer^{}] = Elements
      .map(spec.timer.toVector)((o, p) =>
        Timer.named("t", Duration.nanos(o), Option.when(p > 0)(p.ns))
      )
      .headOption
    val a: Option[Action[Int]^{}] = Elements
      .map(spec.action.toVector)(d =>
        Action.named[Int]("a", physical = false, Duration.nanos(d), None, Policy.Defer, "Int")
      )
      .headOption
    override def inputs = ins
    override def outputs = Vector(out)
    override def timers = t.toVector
    override def actions = a.toVector

    override def reactions: Vector[Reaction[S]] = spec.reactions.zipWithIndex.map { (rs, r) =>
      val trig: Vector[TriggerRef^{}] =
        rs.inputs.map(ins) ++ t.filter(_ => rs.timer) ++ a.filter(_ => rs.action)
      val uses: Vector[SourceRef^{}] = ins.indices.filterNot(rs.inputs.contains).map(ins).toVector
      val sched = a.filter(_ => rs.schedules)
      def due(c: Int) = c % NetSpec.ScheduleEvery == 0
      type B = ReactionBuilder[S, S, {out}, {out}]
      val b0: B = Reaction[S].effects(out)
      val b1 = trig.foldLeft(b0)((b: B, x) => b.on(x): B)
      val b2 = uses.foldLeft(b1)((b: B, x) => b.uses(x): B)
      val b3 = sched.foldLeft(b2)((b: B, x) => b.effects(x): B)
      val b4 = deadline.fold(b3)(d => b3.deadline(d)((s, _) => (s, out := RNode.Late)))
      val b5 = hints.get(idx -> r).fold(b4)(b4.deadlineHint)
      b5 { (s, v) =>
        val c = s.count + 1
        val act = a.filter(_ => rs.action).flatMap(x => v(x))
        val x =
          NetSpec.combine(idx, r, c, rs.timer && t.exists(y => v.present(y)), act, ins.map(v(_)))
        (s.withCount(c), (out := x) ++ Effects.all(sched.filter(_ => due(c)).map(_.scheduled(x))))
      }
    }

  object RNode:
    type Shape[S] = Rec { val count: Int; def withCount(v: Int): S }
    val Late: Int = Int.MinValue

  /** The reactor of scope `scope` (-1: the whole network; else composite `g<scope>`): its nodes and
    * composites, the pass-through ports `x<edge>` of a composite, and the connections that the
    * scope declares.
    */
  abstract class RScope(
      spec: NetSpec,
      scope: Int,
      deadline: Option[Duration],
      hints: Map[(Int, Int), Duration]
  ) extends Stateless:
    private val routes = spec.edges.indices.map(spec.route).toVector
    private val order = spec.edgeOrder

    private val inKeys = order.filter(k => routes(k)._3.contains(scope))
    private val outKeys = order.filter(k => routes(k)._1.contains(scope))
    private val xins: Vector[(Int, Input[Int]^{})] =
      inKeys.zip(Elements.map(inKeys)(k => Input.named[Int](s"x$k", "Int")))
    private val xouts: Vector[(Int, Output[Int]^{})] =
      outKeys.zip(Elements.map(outKeys)(k => Output.named[Int](s"x$k", "Int")))

    /** Pass-through ports of this composite, by edge. */
    val xin: Map[Int, Input[Int]^{}] = xins.toMap
    val xout: Map[Int, Output[Int]^{}] = xouts.toMap

    private val nodeIdx = spec.nodes.indices.toVector.filter(spec.groupOf(_) == scope)
    private val subIdx = spec.groupParent.indices.toVector.filter(spec.groupParent(_) == scope)
    private val nodeViews: Vector[RNode^{}] = Elements.map(nodeIdx)(j =>
      RNode(j, spec.nodes(j), spec.inEdges(j).size, deadline, hints)
    )
    private val subViews: Vector[RGroup^{}] =
      Elements.map(subIdx)(g => RGroup(spec, g, deadline, hints))
    // `Child[?]`: a `Child.One[RNode]` result of a lambda gets a fresh root in its type argument.
    private val nodeChildren: Vector[Child[?]] =
      Elements.map(nodeIdx.zip(nodeViews))((j, r) => Child.named(s"n$j", r): Child[?])
    private val subChildren: Vector[Child[?]] =
      Elements.map(subIdx.zip(subViews))((g, r) => Child.named(s"g$g", r): Child[?])

    val nodes: Map[Int, RNode^{}] = nodeIdx.zip(nodeViews).toMap
    val subs: Map[Int, RGroup^{}] = subIdx.zip(subViews).toMap

    private def source(k: Int) = nodes(spec.edges(k).from).out
    private def sink(k: Int) =
      val e = spec.edges(k)
      nodes(e.to).ins(spec.inEdges(e.to).indexOf(e))

    override def inputs = xins.map(_._2)
    override def outputs = xouts.map(_._2)
    override def children = nodeChildren ++ subChildren
    override def connections: Vector[Connection] = order.flatMap { k =>
      val (up, lca, down) = routes(k)
      val across = Option.when(lca == scope) {
        val src = up.lastOption.fold[PortSet[Int]^{}](source(k))(g => subs(g).xout(k))
        val dst = down.headOption.fold[PortSet[Int]^{}](sink(k))(g => subs(g).xin(k))
        val c = src ~> dst
        spec.edges(k).delay.fold(c)(d => c.after(d.ns))
      }
      val u = up.indexOf(scope)
      val leave = Option.when(u >= 0)(
        (if u == 0 then source(k) else subs(up(u - 1)).xout(k)) ~> xout(k)
      )
      val d = down.indexOf(scope)
      val enter = Option.when(d >= 0)(
        xin(k) ~> (if d == down.size - 1 then sink(k) else subs(down(d + 1)).xin(k))
      )
      across.toVector ++ leave ++ enter
    }

  /** Composite `g<id>` of a nested network. */
  final class RGroup(
      spec: NetSpec,
      id: Int,
      deadline: Option[Duration],
      hints: Map[(Int, Int), Duration]
  ) extends RScope(spec, id, deadline, hints):
    override def className: String = s"G$id"

  final class RNet(
      spec: NetSpec,
      deadline: Option[Duration] = None,
      hints: Map[(Int, Int), Duration] = Map.empty
  ) extends RScope(spec, -1, deadline, hints)

