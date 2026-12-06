package reactors

import munit.ScalaCheckSuite
import org.scalacheck.{Gen, Prop}
import org.scalacheck.Prop.forAll

/** Incremental level recomputation equals full recomputation: on random graphs ([[Dag]]) and on
  * random mutation sequences of a reactor program ([[Assembly.reassemble]] vs [[Assembly.of]]).
  */
class IncrementalLevelsSuite extends ScalaCheckSuite:

  override def scalaCheckTestParameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(300)

  // Graphs over Int nodes 0 until n.

  private def genWeights(n: Int): Gen[Map[Int, Int]] =
    Gen.listOfN(n, Gen.oneOf(0, 1, 1, 2)).map(_.zipWithIndex.map((w, i) => i -> w).toMap)

  /** Forward edges only (i < j): acyclic. */
  private def genDagEdges(n: Int): Gen[Set[(Int, Int)]] =
    if n < 2 then Gen.const(Set.empty)
    else
      Gen
        .listOf(for i <- Gen.choose(0, n - 2); j <- Gen.choose(i + 1, n - 1) yield i -> j)
        .map(_.toSet)

  private def genEdges(n: Int): Gen[Set[(Int, Int)]] =
    if n < 1 then Gen.const(Set.empty)
    else Gen.listOf(Gen.zip(Gen.choose(0, n - 1), Gen.choose(0, n - 1))).map(_.toSet)

  private val genCase = for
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
    n,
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
  private def expected(w: Map[Int, Int], e: Set[(Int, Int)], d: DagDelta[Int]) =
    val gone = d.removeNodes -- d.addNodes.keySet
    val nodes = w -- gone ++ d.addNodes
    val edges =
      (e -- d.removeEdges ++ d.addEdges).filter((a, b) => nodes.contains(a) && nodes.contains(b))
    Dag.build(nodes, edges)

  property("Dag.update equals Dag.build on random graphs and changes"):
    forAll(genCase) { (_, w, e, d) =>
      val base = Dag.build(w, e).fold(c => fail(s"forward edges are acyclic: $c"), identity)
      (base.update(d), expected(w, e, d)) match
        case (Right(a), Right(b)) =>
          assertEquals(a.level, b.level)
          assertEquals(a.edges.toSet, b.edges.toSet)
        case (Left(_), Left(_)) => ()
        case (a, b)             => fail(s"incremental $a, full $b")
    }

  property("Dag.update leaves levels of unreachable nodes alone"):
    forAll(genCase) { (_, w, e, d) =>
      val base = Dag.build(w, e).fold(_ => fail("acyclic"), identity)
      base.update(d).foreach { a =>
        assert(a.edges.forall((x, y) => a.level(y) >= a.level(x) + a.weight(x)))
      }
      Prop.passed
    }

  // Programs: a container with a mutation, workers created, connected, deleted at random.

  private final class Top extends Reactor:
    mutation(startup)(_ => Mutation.unit)

  private enum Op:
    case Create
    case Connect(from: Int, to: Int, delayed: Boolean)
    case Disconnect(k: Int)
    case Delete(k: Int)

  private val genOp: Gen[Op] = Gen.frequency(
    3 -> Gen.const(Op.Create),
    5 -> Gen
      .zip(Gen.choose(0, 20), Gen.choose(0, 20), Gen.oneOf(false, false, true))
      .map(Op.Connect.apply),
    2 -> Gen.choose(0, 20).map(Op.Disconnect.apply),
    1 -> Gen.choose(0, 20).map(Op.Delete.apply)
  )

  private def summary(a: Assembly): (Map[String, Int], Set[(String, String)]) =
    val name = a.reactions.map(_.reaction.fqn)
    (
      a.reactions.map(ri => ri.reaction.fqn -> ri.level).toMap,
      a.precedence.map((x, y) => name(x) -> name(y)).toSet
    )

  property("Assembly.reassemble equals Assembly.of after random mutations"):
    forAll(Gen.listOf(genOp)) { ops =>
      val top = Top()
      var cur = Assembly.of(top)
      var workers = Vector.empty[Worker]
      var conns = Vector.empty[Connection]
      var next = 0
      ops.foreach { op =>
        val undo: () => Unit = op match
          case Op.Create =>
            val w = Worker(next)
            top.adoptDynamic(w, s"w$next", None)
            next += 1
            workers :+= w
            () => ()
          case Op.Connect(i, j, delayed) if workers.nonEmpty =>
            val (a, b) = (workers(i % workers.size), workers(j % workers.size))
            if conns.exists(_.right.head eq b.in) then () => ()
            else
              val c = Connection(
                top,
                None,
                Vector(a.out),
                Vector(b.in),
                false,
                Option.when(delayed)(1.ms),
                false
              )
              top.addConnectionDynamic(c)
              conns :+= c
              () =>
                val _ = top.removeConnections(_ eq c)
                conns = conns.filterNot(_ eq c)
          case Op.Disconnect(k) if conns.nonEmpty =>
            val c = conns(k % conns.size)
            val _ = top.removeConnections(_ eq c)
            conns = conns.filterNot(_ eq c)
            () => ()
          case Op.Delete(k) if workers.nonEmpty =>
            val w = workers(k % workers.size)
            top.removeChild(w)
            val gone = top.removeConnections(c =>
              (c.left.head.channels.head.owner eq w) ||
                (c.right.head.channels.head.owner eq w)
            )
            conns = conns.filterNot(c => gone.exists(_ eq c))
            workers = workers.filterNot(_ eq w)
            () => ()
          case _ => () => ()
        val inc = scala.util.Try(Assembly.reassemble(cur, Set(top)))
        val full = scala.util.Try(Assembly.of(top))
        (inc, full) match
          case (scala.util.Success(a), scala.util.Success(b)) =>
            assertEquals(summary(a), summary(b))
            cur = a
          case (scala.util.Failure(x), scala.util.Failure(y)) =>
            assert(x.getMessage.contains("causality loop"), x.getMessage)
            assert(y.getMessage.contains("causality loop"), y.getMessage)
            undo()
          case (a, b) => fail(s"incremental $a, full $b")
      }
      Prop.passed
    }
