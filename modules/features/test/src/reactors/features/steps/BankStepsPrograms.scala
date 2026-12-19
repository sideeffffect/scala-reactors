package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

/** Programs of `features/011-banks-and-multiports` with static reactions. */
object BankStepsPrograms:

  /** Writes its bank index (a constructor parameter, as LF `bank_index`) on `out` at startup. */
  final class BankIndexSource(index: Int) extends Reactor:
    val out: Output[Int]^ = outputNamed("out", "Int")
    reaction(startup).effects(out)(out.set(index))

  /** Writes `value` on `out` at startup. */
  final class BankValueSource(value: Int) extends Reactor:
    val out: Output[Int]^ = outputNamed("out", "Int")
    reaction(startup).effects(out)(out.set(value))

  /** At startup writes `10 * index + j` on each channel `j` of `out` that is in `only`. */
  final class BankMultiSource(index: Int, width: Int, only: Set[Int]) extends Reactor:
    val out: MultiOutput[Int]^ = multiOutputNamed("out", "Int", width, width.toString)
    reaction(startup).effects(out) {
      var j = 0
      while j < width do
        if only.contains(j) then out.set(j, 10 * index + j)
        j += 1
    }

  /** Reads a multiport: writes the channel values (`-` when absent) and the present channels. */
  final class BankGather(width: Int) extends Reactor:
    val in: MultiInput[Int]^ = multiInputNamed("in", "Int", width, width.toString)
    val got: Output[String]^ = outputNamed("got", "String")
    val present: Output[String]^ = outputNamed("present", "String")
    reaction(in).effects(got, present) {
      got.set(in.values.map(_.fold("-")(_.toString)).mkString(", "))
      present.set(in.presentChannels.mkString(", "))
    }

  /** A member of a mesh: sends `10 * idx + j` on channel `j`, writes what it receives. */
  final class BankNode(idx: Int, n: Int) extends Reactor:
    val in: MultiInput[Int]^ = multiInputNamed("in", "Int", n, n.toString)
    val out: MultiOutput[Int]^ = multiOutputNamed("out", "Int", n, n.toString)
    val got: Output[String]^ = outputNamed("got", "String")
    reaction(startup).effects(out) {
      var j = 0
      while j < n do
        out.set(j, 10 * idx + j)
        j += 1
    }
    reaction(in).effects(got)(got.set(in.values.map(_.fold("-")(_.toString)).mkString(", ")))

  /** A bank of [[BankNode]]s connected to itself: `nodes.out -> interleaved(nodes.in)`. */
  final class BankMesh(n: Int) extends Reactor:
    val nodes: Bank^ = bankNamed("nodes", n)(BankNode(_, n))
    connect(nodes.outputs[BankNode](_.out), interleaved(nodes.inputs[BankNode](_.in)))

  /** A child that holds a bank of [[BankUpstreamPrograms.TestCount]]. */
  final class BankHolder extends Reactor:
    val test: Bank^ = bankNamed("test", 2)(_ => BankUpstreamPrograms.TestCount())
    val ins: MultiInput[Int]^ = test.inputs[BankUpstreamPrograms.TestCount](_.in)

  /** A reaction that writes the inputs of the bank of its child [[BankHolder]]. */
  final class BankGrandchildWriter extends Reactor:
    val h: BankHolder^ = childNamed("h", BankHolder())
    reaction(startup).effects(h.ins) {
      h.ins.set(0, 1)
      h.ins.set(1, 1)
    }

  /** A reaction that writes the inputs of its child bank without declaring them. The compiler
    * rejects that for a static reaction; a dynamic reaction is checked by the engine.
    */
  final class BankUndeclaredWriter extends Reactor:
    val test: Bank^ = bankNamed("test", 2)(_ => BankUpstreamPrograms.TestCount())
    private val ins: MultiInput[Int]^ = test.inputs[BankUpstreamPrograms.TestCount](_.in)
    dynamicReaction().trigger(startup) {
      ins.set(0, 1)
      ins.set(1, 1)
    }

  /** A bank member: doubles its input. */
  final class SplitWorker(val index: Int) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(in).effects(out)(out.set(in.get * 2))

  /** A bank of two workers fed through a split view of the bank's inputs: each member by its own
    * reaction, in one `par` group; all outputs read through one bank view.
    */
  final class SplitFarm extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 1.ms)
    val ws: Bank^ = bank(2)(i => SplitWorker(i))
    val ins: Split2[Int]^ = ws.inputs[SplitWorker](_.in).split2()
    val outs: MultiOutput[Int]^ = ws.outputs[SplitWorker](_.out)
    val g0: Output[Int]^ = output[Int]
    val g1: Output[Int]^ = output[Int]
    val k0: State.Of[Int, this.type]^ = state(0)
    val k1: State.Of[Int, this.type]^ = state(0)
    par(
      reaction(t).effects(ins.c0).writes(k0) { k0.update(_ + 1); ins.c0.set(k0.get) },
      reaction(t).effects(ins.c1).writes(k1) { k1.update(_ + 2); ins.c1.set(k1.get) }
    )
    reaction(outs).effects(g0, g1) { g0.set(outs(0).get); g1.set(outs(1).get) }

  /** Two views of one bank port: the program fails when it is built. */
  final class TwoViews extends Reactor:
    val ws: Bank^ = bank(2)(i => SplitWorker(i))
    val a: MultiInput[Int]^ = ws.inputs[SplitWorker](_.in)
    val b: MultiInput[Int]^ = ws.inputs[SplitWorker](_.in)

  /** `split2` of a multiport of width 3: the program fails when it is built. */
  final class BadSplit extends Reactor:
    val out: Split2[Int]^ = multiOutput[Int](3).split2()
