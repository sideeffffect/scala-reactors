package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors of features/033-warnings (capture-checked, safe mode). */
object WarningReactors:

  final class Narrow extends Stateless:
    val out: MultiPort[Int] = MultiPort.output[Int](2)
    override def outputs = Vector(out)

  final class Wide extends Stateless:
    val in: MultiPort[Int] = MultiPort.input[Int](3)
    override def inputs = Vector(in)

  final class Sized(width: Int) extends Stateless:
    val in: MultiPort[Int] = MultiPort.input[Int](width)
    override def inputs = Vector(in)

  /** Widths 2 and 3: a width mismatch. */
  final class Mismatch extends Stateless:
    val nR: Narrow = Narrow()
    val n: Child.One[Narrow] = Child(nR)
    val wR: Wide = Wide()
    val w: Child.One[Wide] = Child(wR)
    override def children = Vector(n, w)
    override def connections = Vector(nR.out ~> wR.in)

  /** Widths 2 and `width`, the connection allowing `allow`. */
  final class Pair(width: Int, allow: Set[Warning]) extends Stateless:
    val nR: Narrow = Narrow()
    val n: Child.One[Narrow] = Child(nR)
    val wR: Sized = Sized(width)
    val w: Child.One[Sized] = Child(wR)
    override def children = Vector(n, w)
    override def connections = Vector((nR.out ~> wR.in).allowing(allow.toSeq*))

  /** Two instances of [[Pair]]: widths 2 and 2 (no warning), 2 and 3 (a width mismatch). */
  final class Pairs extends Stateless:
    val fitsR: Pair = Pair(2, Set(Warning.WidthMismatch))
    val fits: Child.One[Pair] = Child(fitsR)
    val wideR: Pair = Pair(3, Set(Warning.WidthMismatch))
    val wide: Child.One[Pair] = Child(wideR)
    override def children = Vector(fits, wide)
