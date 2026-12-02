package reactors

import org.scalacheck.Gen

import scala.collection.mutable

/** Random reactor networks for property tests, plus an independent reference simulator.
  *
  * A network has nodes `0 until n`. Each node has an optional periodic timer, one input per
  * incoming edge (`in0`, `in1`, ...), one output and a counter state. Its single reaction fires on
  * the timer or any input and writes [[NetSpec.combine]] of what it sees. Forward edges (`i < j`)
  * may be undelayed; backward edges always carry a delay, so the network has no causality loop.
  */
object RandomNetworks:

  /** `delay`: `None` = undelayed, `Some(ns)` = `after ns` (0 adds one microstep). */
  final case class Edge(from: Int, to: Int, delay: Option[Long])

  /** Timer `(offset, period)` in ns; period 0 fires once. */
  final case class NodeSpec(timer: Option[(Long, Long)], pure: Boolean)

  final case class NetSpec(nodes: Vector[NodeSpec], edges: Vector[Edge]):
    def inEdges(j: Int): Vector[Edge] = edges.filter(_.to == j)
    def outEdges(i: Int): Vector[Edge] = edges.filter(_.from == i)
    override def toString: String =
      val ns = nodes.zipWithIndex.map((s, i) => s"  n$i timer=${s.timer} pure=${s.pure}")
      val es = edges.map(e => s"  n${e.from} -> n${e.to} after ${e.delay}")
      (ns ++ es).mkString("NetSpec(\n", "\n", "\n)")

  object NetSpec:
    /** Output of a node: depends on node index, fire count, timer presence and every channel. */
    def combine(idx: Int, count: Int, timer: Boolean, ins: Vector[Option[Int]]): Int =
      ins.zipWithIndex.foldLeft(idx * 1000003 + count * 7919 + (if timer then 1 else 0)) {
        case (acc, (v, c)) => acc * 31 + v.fold(-1 - c)(_ * 17 + c)
      }

  private val ms = 1000000L

  /** With `loops`, backward edges may be undelayed, so causality loops are possible. */
  def genNet(maxNodes: Int = 8, loops: Boolean = false): Gen[NetSpec] =
    for
      n <- Gen.choose(1, maxNodes)
      fwd <- if n > 1 then Gen.listOf(genForward(n)).map(_.take(3 * n)) else Gen.const(Nil)
      bwd <- Gen.listOf(genBackward(n, loops)).map(_.take(n / 2))
      edges = (fwd ++ bwd).distinctBy(e => (e.from, e.to)).toVector
      nodes <- Gen.sequence[Vector[NodeSpec], NodeSpec](
        (0 until n).map(j => genNode(needsTimer = !edges.exists(_.to == j)))
      )
    yield NetSpec(nodes, edges)

  private def genNode(needsTimer: Boolean): Gen[NodeSpec] =
    for
      offset <- Gen.choose(0L, 10L).map(_ * ms)
      period <- Gen.frequency(1 -> Gen.const(0L), 4 -> Gen.choose(1L, 15L).map(_ * ms))
      hasTimer <- if needsTimer then Gen.const(true) else Gen.prob(0.3)
      pure <- Gen.prob(0.5)
    yield NodeSpec(Option.when(hasTimer)(offset -> period), pure)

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

  // ------------------------------------------------------------------ reactors

  final class RNode(idx: Int, spec: NodeSpec, width: Int) extends Reactor:
    override def className: String = s"N$idx"
    val ins: Vector[Input[Int]] = Vector.tabulate(width)(c => inputNamed[Int](s"in$c", "Int"))
    val out: Output[Int] = outputNamed[Int]("out", "Int")
    val t: Option[Timer] =
      spec.timer.map((o, p) => timerNamed("t", Duration.nanos(o), Option.when(p > 0)(p.ns)))
    val count: State[Int] = stateNamed[Int]("count", () => 0, reset = false, "Int", "0")
    private val triggers: Seq[TriggerRef] = ins ++ t.toList
    if spec.pure then
      reaction(triggers*).effects(out).pure { v =>
        val c = v(count) + 1
        (out := NetSpec.combine(idx, c, t.exists(v.present), ins.map(v(_)))) ++ (count := c)
      }
    else
      reaction(triggers*).effects(out) {
        count.update(_ + 1)
        out.set(NetSpec.combine(idx, count.get, t.exists(_.isPresent), ins.map(_.getOption)))
      }

  final class RNet(spec: NetSpec) extends Reactor:
    val nodes: Vector[RNode] = spec.nodes.zipWithIndex.map { (s, j) =>
      childNamed(s"n$j", RNode(j, s, spec.inEdges(j).size))
    }
    spec.nodes.indices.foreach { j =>
      spec.inEdges(j).zipWithIndex.foreach { (e, c) =>
        val dst = nodes(j).ins(c)
        e.delay match
          case None    => connect(nodes(e.from).out, dst)
          case Some(d) => connect(nodes(e.from).out, dst, d.ns)
      }
    }

  // ------------------------------------------------------------------ graph oracle

  /** Undelayed edges as `(from, to)`; one reaction per node, so these are the precedence edges. */
  def undelayed(spec: NetSpec): Set[(Int, Int)] =
    spec.edges.filter(_.delay.isEmpty).map(e => e.from -> e.to).toSet

  /** Level of each node: longest undelayed path that ends in it. `None` on a cycle. */
  def expectedLevels(spec: NetSpec): Option[Vector[Int]] =
    val succ = undelayed(spec).groupMap(_._1)(_._2).withDefaultValue(Set.empty)
    val n = spec.nodes.size
    // Bellman-Ford style relaxation: n rounds settle any DAG; change in round n+1 means a cycle.
    val lv = Array.fill(n)(0)
    def relax(): Boolean =
      var changed = false
      for i <- 0 until n; j <- succ(i) if lv(j) < lv(i) + 1 do
        lv(j) = lv(i) + 1
        changed = true
      changed
    (0 until n).foreach(_ => relax())
    Option.when(!relax())(lv.toVector)

  /** The same network as LF text (bodies empty), for differential tests of the LF tools. */
  def toLf(spec: NetSpec): String =
    def time(ns: Long) = Duration.nanos(ns).show
    val classes = spec.nodes.zipWithIndex.map { (s, j) =>
      val w = spec.inEdges(j).size
      val ins = (0 until w).map(c => s"  input in$c: Int")
      val timer = s.timer.map((o, p) => s"  timer t(${time(o)}, ${time(p)})")
      val trig = ((0 until w).map(c => s"in$c") ++ timer.map(_ => "t")).mkString(", ")
      (Vector(s"reactor N$j {") ++ ins ++ Vector("  output out: Int") ++ timer ++
        Vector("  state count: Int = 0", s"  reaction($trig) -> out {= =}", "}")).mkString("\n")
    }
    val insts = spec.nodes.indices.map(j => s"  n$j = new N$j()")
    val conns = spec.nodes.indices.flatMap { j =>
      spec.inEdges(j).zipWithIndex.map { (e, c) =>
        s"  n${e.from}.out -> n$j.in$c" + e.delay.fold("")(d => s" after ${time(d)}")
      }
    }
    (Vector("target Scala") ++ classes ++ Vector("main reactor {") ++ insts ++ conns ++ Vector("}"))
      .mkString("\n")

  // ------------------------------------------------------------------ reference model

  /** Expected writes to `main.n<j>.out`, by relative tag, for events up to `timeout` (inclusive,
    * microstep 0, as the runtime stops at `(timeout, 0)`). Written from the LF semantics, not from
    * the runtime code: a priority queue of tags; at each tag, nodes run in index order, which is a
    * topological order of the undelayed edges.
    */
  def simulate(spec: NetSpec, timeoutNs: Long): Map[Int, Vector[(Tag, Int)]] =
    val limit = Tag(timeoutNs, 0)
    val lt = Ordering[Tag].lt
    val pending = mutable.TreeMap.empty[Tag, mutable.Map[(Int, Int), Int]](using Ordering[Tag])
    // Handbook rule: an event that meets an event of the same channel at the same tag moves to
    // the next free microstep ("pile up"); nothing is overwritten.
    def post(tag: Tag, node: Int, ch: Int, v: Int): Unit =
      val free = Iterator
        .iterate(tag)(_.nextMicrostep)
        .find(t => !pending.get(t).exists(_.contains((node, ch))))
        .get
      if !lt(limit, free) then pending.getOrElseUpdate(free, mutable.Map.empty)((node, ch)) = v
    val timerTags = mutable.TreeSet.empty[Tag](using Ordering[Tag])
    spec.nodes.foreach(_.timer.foreach { (o, p) =>
      if p == 0 then timerTags += Tag(o, 0)
      else Iterator.iterate(o)(_ + p).takeWhile(_ <= timeoutNs).foreach(x => timerTags += Tag(x, 0))
    })
    timerTags.filterNot(lt(limit, _)).foreach(pending.getOrElseUpdate(_, mutable.Map.empty))
    val ins = spec.nodes.indices.map(spec.inEdges).toVector
    val counts = Array.fill(spec.nodes.size)(0)
    val out = mutable.Map.empty[Int, Vector[(Tag, Int)]].withDefaultValue(Vector.empty)
    while pending.nonEmpty do
      val (tag, msgs) = pending.head
      pending -= tag
      spec.nodes.indices.foreach { j =>
        val timer = spec.nodes(j).timer.exists { (o, p) =>
          tag.microstep == 0 && tag.time >= o && (if p == 0 then tag.time == o
                                                  else (tag.time - o) % p == 0)
        }
        val chans = ins(j).indices.map(c => msgs.get((j, c))).toVector
        if timer || chans.exists(_.isDefined) then
          counts(j) += 1
          val v = NetSpec.combine(j, counts(j), timer, chans)
          out(j) = out(j) :+ (tag -> v)
          spec.outEdges(j).foreach { e =>
            val ch = ins(e.to).indexOf(e)
            e.delay match
              case None    => msgs((e.to, ch)) = v
              case Some(d) => post(tag.delay(d.ns), e.to, ch, v)
          }
      }
    out.toMap
