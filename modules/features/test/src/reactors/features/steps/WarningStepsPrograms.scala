package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

object WarningStepsPrograms:

  final class Narrow extends Reactor:
    val out: MultiOutput[Int]^ = multiOutput[Int](2)

  final class Wide extends Reactor:
    val in: MultiInput[Int]^ = multiInput[Int](3)

  final class Sized(width: Int) extends Reactor:
    val in: MultiInput[Int]^ = multiInput[Int](width)

  /** Widths 2 and 3: a width mismatch. */
  final class Mismatch extends Reactor:
    val n: Narrow^ = child(Narrow())
    val w: Wide^ = child(Wide())
    connect(n.out, w.in)

  /** Widths 2 and `width`, the connection allowing `allow`. */
  final class Pair(width: Int, allow: Set[Warning]) extends Reactor:
    val n: Narrow^ = child(Narrow())
    val w: Sized^ = child(Sized(width))
    connect(n.out, w.in, allow = allow)

  /** Two instances of [[Pair]]: widths 2 and 2 (no warning), 2 and 3 (a width mismatch). */
  final class Pairs extends Reactor:
    val fits: Pair^ = child(Pair(2, Set(Warning.WidthMismatch)))
    val wide: Pair^ = child(Pair(3, Set(Warning.WidthMismatch)))
