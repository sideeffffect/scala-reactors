package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

object SafeDslStepsPrograms:

  /** Static form of [[SafeDslSteps.Keeper]] with capture checking: keeping the closure over the
    * context does not compile (phase 3 compile-time proof).
    */
  val keeperStatic: String =
    """class Keeper extends Reactor:
      |  val later = state(Option.empty[() => Unit])
      |  val out: Output[Int]^ = output[Int]
      |  reaction(startup).effects(out).writes(later) { later.set(Some(() => out.set(1))) }
      |""".stripMargin

  /** Sends a mutable array without a copy (`give`). */
  final class ArraySender extends Reactor:
    val out: Output[Array[Int]]^ = output[Array[Int]]
    reaction(startup).effects(out)(out.give(Array(1, 2)))

  /** Changes its own copy (`take`) and writes the changed element. */
  final class ArrayChanger extends Reactor:
    val in: Input[Array[Int]]^ = input[Array[Int]]
    val got: Output[Int]^ = output[Int]
    reaction(in).effects(got) {
      val a = in.take
      a(0) = 9
      got.set(a(0))
    }

  /** Writes the first element of the message it receives. */
  final class ArrayObserver extends Reactor:
    val in: Input[Array[Int]]^ = input[Array[Int]]
    val got: Output[Int]^ = output[Int]
    reaction(in).effects(got)(got.set(in.get(0)))

  /** One array message to two readers; the changer runs first. */
  final class SharedArray extends Reactor:
    val s: ArraySender^ = child(ArraySender())
    val c: ArrayChanger^ = child(ArrayChanger())
    val o: ArrayObserver^ = child(ArrayObserver())
    connect(s.out, c.in)
    connect(s.out, o.in)

  /** A node with an input and an output. */
  final class Node extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]

  /** Connects the input of a child to the input of another child: a reversed level. */
  final class InputToInput extends Reactor:
    val a: Node^ = child(Node())
    val b: Node^ = child(Node())
    connect(a.in, b.in)

  /** A node inside a container. */
  final class Mid extends Reactor:
    val d: Node^ = child(Node())

  /** Connects the output of a grandchild to the input of a child: it skips a level. */
  final class SkipLevel extends Reactor:
    val m: Mid^ = child(Mid())
    val n: Node^ = child(Node())
    connect(m.d.out, n.in)

  /** A plain connection between the reactors of two federates (not a `link`). */
  final class PlainFederation extends Federation():
    private val ra: Node^ = Node()
    private val rb: Node^ = Node()
    val a: Federate[Node] = federate[Node](ra)
    val b: Federate[Node] = federate[Node](rb)
    connect(ra.out, rb.in)

  /** A container whose connections each span one level: own input to a child, own input to own
    * output.
    */
  final class LevelMid extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val d: Node^ = child(Node())
    connect(in, d.in)
    connect(in, out)

  /** Child to child connections, each of one level. */
  final class LevelCorrect extends Reactor:
    val a: Node^ = child(Node())
    val m: LevelMid^ = child(LevelMid())
    val b: Node^ = child(Node())
    connect(a.out, m.in)
    connect(m.out, b.in)

  /** Two federates connected by `link`. */
  final class LinkedFederation extends Federation():
    val a: Federate[Node] = federate[Node](Node())
    val b: Federate[Node] = federate[Node](Node())
    link(a.out(_.out), b.in(_.in))
