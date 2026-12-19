package literature

import language.experimental.captureChecking

import reactors.cap.*

/** A 2-channel output connected to a 3-channel input (for `AssemblySuite`). */
object WidthMismatch:
  final class Pair extends Reactor:
    val out: MultiOutput[Int]^ = multiOutput[Int](2)
  final class Triple extends Reactor:
    val in: MultiInput[Int]^ = multiInput[Int](3)
  final class Main extends Reactor:
    val p: Pair^ = child(Pair())
    val t: Triple^ = child(Triple())
    connect(p.out, t.in)
