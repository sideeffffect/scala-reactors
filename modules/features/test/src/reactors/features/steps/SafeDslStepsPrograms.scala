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
