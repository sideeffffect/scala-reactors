package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

/** Programs ported from the LF test suite (`test/C/src/multiport`). The checks of the LF reactors
  * become values on a `got` port that the scenarios compare.
  */
object BankUpstreamPrograms:

  val show: Vector[Option[Int]] -> String = vs => vs.map(_.fold("-")(_.toString)).mkString(", ")

  // MultiportFromHierarchy.lf

  /** `Source`: timer `t(0, 200 ms)` writes `s++` on each channel. */
  final class CountingSource(width: Int) extends Reactor:
    val out: MultiOutput[Int]^ = multiOutputNamed("out", "Int", width, width.toString)
    private val t: Timer^ = timerNamed("t", Duration.Zero, Some(200.ms))
    private val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    reaction(t).effects(out).writes(s) {
      var i = 0
      while i < out.width do
        out.set(i, s.get)
        s.update(_ + 1)
        i += 1
    }

  /** `Destination`: writes the sum of the present channels. */
  final class SumDestination(width: Int) extends Reactor:
    val in: MultiInput[Int]^ = multiInputNamed("in", "Int", width, width.toString)
    val got: Output[Int]^ = outputNamed("got", "Int")
    reaction(in).effects(got)(got.set(in.values.flatten.sum))

  final class InsideContainer(width: Int) extends Reactor:
    val out: MultiOutput[Int]^ = multiOutputNamed("out", "Int", width, width.toString)
    private val src: CountingSource^ = childNamed("src", CountingSource(width))
    connect(src.out, out)

  final class Container(width: Int) extends Reactor:
    val out: MultiOutput[Int]^ = multiOutputNamed("out", "Int", width, width.toString)
    private val src: InsideContainer^ = childNamed("src", InsideContainer(width))
    connect(src.out, out)

  final class MultiportFromHierarchy(width: Int) extends Reactor:
    val a: Container^ = childNamed("a", Container(width))
    val b: SumDestination^ = childNamed("b", SumDestination(width))
    connect(a.out, b.in)

  // InterleavedHierarchy.lf

  final class TwoCounter extends Reactor:
    val out: MultiOutput[Int]^ = multiOutputNamed("out", "Int", 2, "2")
    private val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    private val t: Timer^ = timerNamed("t", Duration.Zero, Some(10.ms))
    reaction(t).effects(out).writes(count) {
      var i = 0
      while i < out.width do
        out.set(i, count.get)
        count.update(_ + 1)
        i += 1
    }

  /** Writes the values of its multiport `in`. */
  final class Gather(width: Int) extends Reactor:
    val in: MultiInput[Int]^ = multiInputNamed("in", "Int", width, width.toString)
    val got: Output[String]^ = outputNamed("got", "String")
    reaction(in).effects(got)(got.set(show(in.values)))

  final class InterleavedHierarchy extends Reactor:
    val a: Bank^ = bankNamed("a", 3)(_ => TwoCounter())
    val b: Bank^ = bankNamed("b", 2)(_ => new Gather(3))
    connect(a.outputs[TwoCounter](_.out), interleaved(b.inputs[Gather](_.in)))

  // NestedInterleavedBanks.lf

  final class NestedA(outer: Int, index: Int) extends Reactor:
    val p: MultiOutput[Int]^ = multiOutputNamed("p", "Int", 2, "2")
    reaction(startup).effects(p) {
      p.set(0, outer * 4 + index * 2 + 1)
      p.set(1, outer * 4 + index * 2 + 2)
    }

  final class NestedB(index: Int) extends Reactor:
    val q: MultiOutput[Int]^ = multiOutputNamed("q", "Int", 4, "4")
    private val a: Bank^ = bankNamed("a", 2)(i => NestedA(index, i))
    connect(interleaved(a.outputs[NestedA](_.p)), q)

  final class NestedInterleavedBanks extends Reactor:
    val b: Bank^ = bankNamed("b", 2)(NestedB(_))
    val c: Gather^ = childNamed("c", new Gather(8))
    connect(b.outputs[NestedB](_.q), c.in)

  // BroadcastAfter.lf, MultiportToBankAfter.lf

  final class Startup42 extends Reactor:
    val out: Output[Int]^ = outputNamed("out", "Int")
    reaction(startup).effects(out)(out.set(42))

  /** `Destination` with one input: writes the value it receives. */
  final class Echo extends Reactor:
    val in: Input[Int]^ = inputNamed("in", "Int")
    val got: Output[Int]^ = outputNamed("got", "Int")
    reaction(in).effects(got)(got.set(in.get))

  final class BroadcastAfter extends Reactor:
    val a: Startup42^ = childNamed("a", Startup42())
    val b: Bank^ = bankNamed("b", 4)(_ => Echo())
    connectAll(Vector(a.out), Vector(b.inputs[Echo](_.in)), iterated = true, Some(1000.ms), false)

  /** `Source` of `MultiportToBankAfter` and `MultiportToMultiport2`: writes `i` on channel `i`. */
  final class IndexSource(width: Int) extends Reactor:
    val out: MultiOutput[Int]^ = multiOutputNamed("out", "Int", width, width.toString)
    reaction(startup).effects(out) {
      var i = 0
      while i < width do
        out.set(i, i)
        i += 1
    }

  final class MultiportToBankAfter(width: Int) extends Reactor:
    val a: IndexSource^ = childNamed("a", IndexSource(width))
    val b: Bank^ = bankNamed("b", width)(_ => Echo())
    connect(a.out, b.inputs[Echo](_.in), 1000.ms)

  // DualBanks.lf: `Hello` and `World` extend `Base`. LF `bank_index` is a constructor parameter.

  abstract class Base extends Reactor:
    val i: Input[Boolean]^ = inputNamed("I", "Boolean")
    val got: Output[String]^ = outputNamed("got", "String")

  final class Hello(index: Int) extends Base:
    reaction(i).effects(got)(got.set(s"Hello $index"))

  final class World(index: Int) extends Base:
    reaction(i).effects(got)(got.set(s"World $index"))

  final class DualBanks extends Reactor:
    val hellos: Bank^ = bankNamed("hellos", 3)(Hello(_))
    val worlds: Bank^ = bankNamed("worlds", 3)(World(_))
    // The LF port is `I` (field `i`): the selector macro takes field names, so name it.
    private val hi: MultiInput[Boolean]^ = hellos.inputsNamed[Boolean]("Hello", "I")
    private val wi: MultiInput[Boolean]^ = worlds.inputsNamed[Boolean]("World", "I")
    reaction(startup).effects(hi, wi) {
      var k = 0
      while k < hi.width do
        hi.set(k, true)
        k += 1
      k = 0
      while k < wi.width do
        wi.set(k, true)
        k += 1
    }

  // MultiportToMultiport2.lf

  final class MultiportToMultiport2 extends Reactor:
    val a1: IndexSource^ = childNamed("a1", IndexSource(3))
    val a2: IndexSource^ = childNamed("a2", IndexSource(2))
    val b: Gather^ = childNamed("b", new Gather(5))
    connectAll(Vector(a1.out, a2.out), Vector(b.in), iterated = false, None, false)

  // BankIndexInitializer.lf: `value = table[bank_index]`.

  final class ValueSource(value: Int) extends Reactor:
    val out: Output[Int]^ = outputNamed("out", "Int")
    reaction(startup).effects(out)(out.set(value))

  final class BankIndexInitializer extends Reactor:
    private val table = Vector(4, 3, 2, 1)
    val source: Bank^ = bankNamed("source", 4)(i => ValueSource(table(i)))
    val sink: Gather^ = childNamed("sink", new Gather(4))
    connect(source.outputs[ValueSource](_.out), sink.in)

  // NestedBanks.lf

  final class NestedBanksB(aIndex: Int, index: Int) extends Reactor:
    val y: MultiOutput[Int]^ = multiOutputNamed("y", "Int", 2, "2")
    reaction(startup).effects(y) {
      val base = aIndex * 4 + index * 2
      y.set(0, base)
      y.set(1, base + 1)
    }

  final class NestedBanksA(index: Int) extends Reactor:
    val x: MultiOutput[Int]^ = multiOutputNamed("x", "Int", 4, "4")
    private val b: Bank^ = bankNamed("b", 2)(NestedBanksB(index, _))
    connect(b.outputs[NestedBanksB](_.y), x)

  final class NestedBanksC extends Reactor:
    val z: MultiInput[Int]^ = multiInputNamed("z", "Int", 2, "2")
    val f: Echo^ = childNamed("f", Echo())
    val g: Echo^ = childNamed("g", Echo())
    connectAll(Vector(z), Vector(f.in, g.in), iterated = false, None, false)

  final class NestedBanks extends Reactor:
    val a: Bank^ = bankNamed("a", 2)(NestedBanksA(_))
    val c: Bank^ = bankNamed("c", 3)(_ => NestedBanksC())
    val d: Gather^ = childNamed("d", new Gather(2))
    val e: Gather^ = childNamed("e", new Gather(8))
    connectAll(
      Vector(a.outputs[NestedBanksA](_.x)),
      Vector(c.inputs[NestedBanksC](_.z), d.in, e.in),
      iterated = true,
      None,
      false
    )

  // ReactionToContainedBank.lf, ReactionToContainedBank2.lf, ReactionToContainedBankMultiport.lf

  /** `TestCount`: writes each value it receives, counted from 1. */
  final class TestCount extends Reactor:
    val in: Input[Int]^ = inputNamed("in", "Int")
    val got: Output[Int]^ = outputNamed("got", "Int")
    reaction(in).effects(got)(got.set(in.get))

  final class ReactionToContainedBank(width: Int) extends Reactor:
    private val t: Timer^ = timerNamed("t", Duration.Zero, Some(100.ms))
    private val count = stateNamed[Int]("count", () => 1, false, "Int", "1")
    val test: Bank^ = bankNamed("test", width)(_ => TestCount())
    private val ins: MultiInput[Int]^ = test.inputs[TestCount](_.in)
    reaction(t).effects(ins).writes(count) {
      var i = 0
      while i < ins.width do
        ins.set(i, count.get)
        i += 1
      count.update(_ + 1)
    }

  final class ReactionToContainedBank2 extends Reactor:
    val a: ReactionToContainedBank^ = childNamed("a", ReactionToContainedBank(2))
    val b: ReactionToContainedBank^ = childNamed("b", ReactionToContainedBank(4))

  final class ReactionToContainedBankMultiport(width: Int) extends Reactor:
    private val t: Timer^ = timerNamed("t", Duration.Zero, Some(100.ms))
    private val count = stateNamed[Int]("count", () => 1, false, "Int", "1")
    val test: Bank^ = bankNamed("test", width)(_ => new Gather(width))
    private val ins: MultiInput[Int]^ = test.inputs[Gather](_.in)
    reaction(t).effects(ins).writes(count) {
      var j = 0
      while j < width do
        var m = 0
        while m < width do
          ins.set(m, j, count.get)
          m += 1
        count.update(_ + 1)
        j += 1
    }

  // Sparse.lf: two channels per tag, the higher one written first.

  final class SparseSource(width: Int) extends Reactor:
    val out: MultiOutput[Int]^ = multiOutputNamed("out", "Int", width, width.toString)
    private val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    private val t: Timer^ = timerNamed("t", Duration.Zero, Some(1.ms))
    reaction(t).effects(out).writes(count) {
      val next = if count.get + 1 >= width then 0 else count.get + 1
      out.set(next, next)
      out.set(count.get, count.get)
      count.set(next)
    }

  /** Writes the present channels in the order the reaction sees them, as `channel=value`. */
  final class SparseSink(width: Int) extends Reactor:
    val in: MultiInput[Int]^ = multiInputNamed("in", "Int", width, width.toString)
    val got: Output[String]^ = outputNamed("got", "String")
    reaction(in).effects(got)(
      got.set(in.presentChannels.map(c => s"${c}=${in.get(c)}").mkString(" "))
    )

  final class Sparse(width: Int) extends Reactor:
    val s: SparseSource^ = childNamed("s", SparseSource(width))
    val d: SparseSink^ = childNamed("d", SparseSink(width))
    connect(s.out, d.in)
