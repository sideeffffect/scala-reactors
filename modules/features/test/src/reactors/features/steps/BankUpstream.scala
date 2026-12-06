package reactors.features.steps

import reactors.*

/** Programs ported from the LF test suite (`test/C/src/multiport`). The checks of the LF reactors
  * become values on a `got` port that the scenarios compare.
  */
object BankUpstream:

  private def show(vs: Vector[Option[Int]]): String = vs.map(_.fold("-")(_.toString)).mkString(", ")

  // MultiportFromHierarchy.lf

  /** `Source`: timer `t(0, 200 ms)` writes `s++` on each channel. */
  final class CountingSource(width: Int) extends Reactor:
    val out: MultiPort[Int] = multiportNamed("out", "Int", isInput = false, width, width.toString)
    private val t = timerNamed("t", Duration.Zero, Some(200.ms))
    private val s = stateNamed[Int]("s", () => 0, false, "Int", "0")
    reaction(t).effects(out)(out.channels.foreach { c =>
      c.set(s.get)
      s.update(_ + 1)
    })

  /** `Destination`: writes the sum of the present channels. */
  final class SumDestination(width: Int) extends Reactor:
    val in: MultiPort[Int] = multiportNamed("in", "Int", isInput = true, width, width.toString)
    val got: Output[Int] = outputNamed("got", "Int")
    reaction(in).effects(got)(got.set(in.values.flatten.sum))

  final class InsideContainer(width: Int) extends Reactor:
    val out: MultiPort[Int] = multiportNamed("out", "Int", isInput = false, width, width.toString)
    private val src = childNamed("src", CountingSource(width))
    connect(src.out, out)

  final class Container(width: Int) extends Reactor:
    val out: MultiPort[Int] = multiportNamed("out", "Int", isInput = false, width, width.toString)
    private val src = childNamed("src", InsideContainer(width))
    connect(src.out, out)

  final class MultiportFromHierarchy(width: Int) extends Reactor:
    val a: Container = childNamed("a", Container(width))
    val b: SumDestination = childNamed("b", SumDestination(width))
    connect(a.out, b.in)

  // InterleavedHierarchy.lf

  final class TwoCounter extends Reactor:
    val out: MultiPort[Int] = multiportNamed("out", "Int", isInput = false, 2, "2")
    private val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    private val t = timerNamed("t", Duration.Zero, Some(10.ms))
    reaction(t).effects(out)(out.channels.foreach { c =>
      c.set(count.get)
      count.update(_ + 1)
    })

  /** Writes the values of its multiport `in`. */
  final class Gather(width: Int) extends Reactor:
    val in: MultiPort[Int] = multiportNamed("in", "Int", isInput = true, width, width.toString)
    val got: Output[String] = outputNamed("got", "String")
    reaction(in).effects(got)(got.set(show(in.values)))

  final class InterleavedHierarchy extends Reactor:
    val a: Bank[TwoCounter] = bankNamed("a", 3)(_ => TwoCounter())
    val b: Bank[Gather] = bankNamed("b", 2)(_ => Gather(3))
    connect(a.ports(_.out), interleaved(b.ports(_.in)))

  // NestedInterleavedBanks.lf

  final class NestedA(outer: Int, index: Int) extends Reactor:
    val p: MultiPort[Int] = multiportNamed("p", "Int", isInput = false, 2, "2")
    reaction(startup).effects(p)((0 until 2).foreach(i => p(i).set(outer * 4 + index * 2 + i + 1)))

  final class NestedB(index: Int) extends Reactor:
    val q: MultiPort[Int] = multiportNamed("q", "Int", isInput = false, 4, "4")
    private val a = bankNamed("a", 2)(i => NestedA(index, i))
    connect(interleaved(a.ports(_.p)), q)

  final class NestedInterleavedBanks extends Reactor:
    val b: Bank[NestedB] = bankNamed("b", 2)(NestedB(_))
    val c: Gather = childNamed("c", Gather(8))
    connect(b.ports(_.q), c.in)

  // BroadcastAfter.lf, MultiportToBankAfter.lf

  final class Startup42 extends Reactor:
    val out: Output[Int] = outputNamed("out", "Int")
    reaction(startup).effects(out)(out.set(42))

  /** `Destination` with one input: writes the value it receives. */
  final class Echo extends Reactor:
    val in: Input[Int] = inputNamed("in", "Int")
    val got: Output[Int] = outputNamed("got", "Int")
    reaction(in).effects(got)(got.set(in.get))

  final class BroadcastAfter extends Reactor:
    val a: Startup42 = childNamed("a", Startup42())
    val b: Bank[Echo] = bankNamed("b", 4)(_ => Echo())
    connectAll(Vector(a.out), Vector(b.ports(_.in)), iterated = true, Some(1000.ms), false)

  /** `Source` of `MultiportToBankAfter` and `MultiportToMultiport2`: writes `i` on channel `i`. */
  final class IndexSource(width: Int) extends Reactor:
    val out: MultiPort[Int] = multiportNamed("out", "Int", isInput = false, width, width.toString)
    reaction(startup).effects(out)((0 until width).foreach(i => out(i).set(i)))

  final class MultiportToBankAfter(width: Int) extends Reactor:
    val a: IndexSource = childNamed("a", IndexSource(width))
    val b: Bank[Echo] = bankNamed("b", width)(_ => Echo())
    connect(a.out, b.ports(_.in), 1000.ms)

  // DualBanks.lf: `Hello` and `World` extend `Base`.

  abstract class Base extends Reactor:
    val i: Input[Boolean] = inputNamed("I", "Boolean")
    val got: Output[String] = outputNamed("got", "String")

  final class Hello extends Base:
    reaction(i).effects(got)(got.set(s"Hello ${bankIndex.getOrElse(-1)}"))

  final class World extends Base:
    reaction(i).effects(got)(got.set(s"World ${bankIndex.getOrElse(-1)}"))

  final class DualBanks extends Reactor:
    val hellos: Bank[Hello] = bankNamed("hellos", 3)(_ => Hello())
    val worlds: Bank[World] = bankNamed("worlds", 3)(_ => World())
    reaction(startup).effects(hellos.ports(_.i), worlds.ports(_.i)) {
      hellos.members.foreach(_.i.set(true))
      worlds.members.foreach(_.i.set(true))
    }

  // MultiportToMultiport2.lf

  final class MultiportToMultiport2 extends Reactor:
    val a1: IndexSource = childNamed("a1", IndexSource(3))
    val a2: IndexSource = childNamed("a2", IndexSource(2))
    val b: Gather = childNamed("b", Gather(5))
    connectAll(Vector(a1.out, a2.out), Vector(b.in), iterated = false, None, false)

  // BankIndexInitializer.lf: `value = table[bank_index]`.

  final class ValueSource(value: Int) extends Reactor:
    val out: Output[Int] = outputNamed("out", "Int")
    reaction(startup).effects(out)(out.set(value))

  final class BankIndexInitializer extends Reactor:
    private val table = Vector(4, 3, 2, 1)
    val source: Bank[ValueSource] = bankNamed("source", 4)(i => ValueSource(table(i)))
    val sink: Gather = childNamed("sink", Gather(4))
    connect(source.ports(_.out), sink.in)

  // NestedBanks.lf

  final class NestedBanksB(aIndex: Int, index: Int) extends Reactor:
    val y: MultiPort[Int] = multiportNamed("y", "Int", isInput = false, 2, "2")
    reaction(startup).effects(y) {
      val base = aIndex * 4 + index * 2
      y(0).set(base)
      y(1).set(base + 1)
    }

  final class NestedBanksA(index: Int) extends Reactor:
    val x: MultiPort[Int] = multiportNamed("x", "Int", isInput = false, 4, "4")
    private val b = bankNamed("b", 2)(NestedBanksB(index, _))
    connect(b.ports(_.y), x)

  final class NestedBanksC extends Reactor:
    val z: MultiPort[Int] = multiportNamed("z", "Int", isInput = true, 2, "2")
    val f: Echo = childNamed("f", Echo())
    val g: Echo = childNamed("g", Echo())
    connectAll(Vector(z), Vector(f.in, g.in), iterated = false, None, false)

  final class NestedBanks extends Reactor:
    val a: Bank[NestedBanksA] = bankNamed("a", 2)(NestedBanksA(_))
    val c: Bank[NestedBanksC] = bankNamed("c", 3)(_ => NestedBanksC())
    val d: Gather = childNamed("d", Gather(2))
    val e: Gather = childNamed("e", Gather(8))
    connectAll(
      Vector(a.ports(_.x)),
      Vector(c.ports(_.z), d.in, e.in),
      iterated = true,
      None,
      false
    )

  // ReactionToContainedBank.lf, ReactionToContainedBank2.lf, ReactionToContainedBankMultiport.lf

  /** `TestCount`: writes each value it receives, counted from 1. */
  final class TestCount extends Reactor:
    val in: Input[Int] = inputNamed("in", "Int")
    val got: Output[Int] = outputNamed("got", "Int")
    reaction(in).effects(got)(got.set(in.get))

  final class ReactionToContainedBank(width: Int) extends Reactor:
    private val t = timerNamed("t", Duration.Zero, Some(100.ms))
    private val count = stateNamed[Int]("count", () => 1, false, "Int", "1")
    val test: Bank[TestCount] = bankNamed("test", width)(_ => TestCount())
    reaction(t).effects(test.ports(_.in)) {
      test.members.foreach(_.in.set(count.get))
      count.update(_ + 1)
    }

  final class ReactionToContainedBank2 extends Reactor:
    val a: ReactionToContainedBank = childNamed("a", ReactionToContainedBank(2))
    val b: ReactionToContainedBank = childNamed("b", ReactionToContainedBank(4))

  final class ReactionToContainedBankMultiport(width: Int) extends Reactor:
    private val t = timerNamed("t", Duration.Zero, Some(100.ms))
    private val count = stateNamed[Int]("count", () => 1, false, "Int", "1")
    val test: Bank[Gather] = bankNamed("test", width)(_ => Gather(width))
    reaction(t).effects(test.ports(_.in)) {
      (0 until width).foreach { i =>
        test.members.foreach(_.in(i).set(count.get))
        count.update(_ + 1)
      }
    }

  // Sparse.lf: two channels per tag, the higher one written first.

  final class SparseSource(width: Int) extends Reactor:
    val out: MultiPort[Int] = multiportNamed("out", "Int", isInput = false, width, width.toString)
    private val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    private val t = timerNamed("t", Duration.Zero, Some(1.ms))
    reaction(t).effects(out) {
      val next = if count.get + 1 >= width then 0 else count.get + 1
      out(next).set(next)
      out(count.get).set(count.get)
      count.set(next)
    }

  /** Writes the present channels in the order the reaction sees them, as `channel=value`. */
  final class SparseSink(width: Int) extends Reactor:
    val in: MultiPort[Int] = multiportNamed("in", "Int", isInput = true, width, width.toString)
    val got: Output[String] = outputNamed("got", "String")
    reaction(in).effects(got)(
      got.set(in.presentChannels.map(c => s"${c}=${in(c).get}").mkString(" "))
    )

  final class Sparse(width: Int) extends Reactor:
    val s: SparseSource = childNamed("s", SparseSource(width))
    val d: SparseSink = childNamed("d", SparseSink(width))
    connect(s.out, d.in)

  val programs: Map[String, (() => Reactor, RunConfig)] =
    def fast(d: Option[Duration]) = RunConfig(fast = true, timeout = d)
    Map(
      "MultiportFromHierarchy" -> (() => MultiportFromHierarchy(4), fast(Some(2000.ms))),
      "InterleavedHierarchy" -> (() => InterleavedHierarchy(), fast(Some(20.ms))),
      "NestedInterleavedBanks" -> (() => NestedInterleavedBanks(), fast(None)),
      "BroadcastAfter" -> (() => BroadcastAfter(), fast(Some(2000.ms))),
      "MultiportToBankAfter" -> (() => MultiportToBankAfter(3), fast(Some(2000.ms))),
      "DualBanks" -> (() => DualBanks(), fast(None)),
      "MultiportToMultiport2" -> (() => MultiportToMultiport2(), fast(None)),
      "BankIndexInitializer" -> (() => BankIndexInitializer(), fast(None)),
      "NestedBanks" -> (() => NestedBanks(), fast(None)),
      "ReactionToContainedBank" -> (() => ReactionToContainedBank(2), fast(Some(1000.ms))),
      "ReactionToContainedBank2" -> (() => ReactionToContainedBank2(), fast(Some(1000.ms))),
      "ReactionToContainedBankMultiport" -> (
        () => ReactionToContainedBankMultiport(2),
        fast(Some(1000.ms))
      ),
      "Sparse" -> (() => Sparse(20), fast(Some(20.ms)))
    )
