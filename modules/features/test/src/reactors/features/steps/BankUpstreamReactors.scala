package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors ported from the LF test suite (test/C/src/multiport) for features/011 (capture-checked,
  * safe mode).
  */
object BankUpstreamReactors:

  private def show(vs: Vector[Option[Int]]): String = vs.map(_.fold("-")(_.toString)).mkString(", ")

  /** State of a reactor with one counter `s` (LF `state s: int`). */
  type SShape[S] = Rec { val s: Int; def withS(v: Int): S }

  /** State of a reactor with one counter `count` (LF `state count: int`). */
  type CountShape[S] = Rec { val count: Int; def withCount(v: Int): S }

  // MultiportFromHierarchy.lf

  /** `Source`: timer `t(0, 200 ms)` writes `s++` on each channel. */
  final class CountingSource(width: Int) extends Reactor:
    type S <: SShape[S]
    def initial: S = Rec.of[S](s = 0)
    val out: MultiPort[Int] = MultiPort.output[Int](width)
    private val t: Timer = Timer(Duration.Zero, 200.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out) { (s, _) =>
        val es = out.channels.zipWithIndex.map((c, i) => c := s.s + i)
        (s.withS(s.s + out.width), Effects.all(es))
      }
    )

  /** `Destination`: writes the sum of the present channels. */
  final class SumDestination(width: Int) extends Stateless:
    val in: MultiPort[Int] = MultiPort.input[Int](width)
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) => (s, got := v.values(in).flatten.sum))
    )

  final class InsideContainer(width: Int) extends Stateless:
    val out: MultiPort[Int] = MultiPort.output[Int](width)
    private val srcR: CountingSource = CountingSource(width)
    private val src: Child.One[CountingSource] = Child(srcR)
    override def outputs = Vector(out)
    override def children = Vector(src)
    override def connections = Vector(srcR.out ~> out)

  final class Container(width: Int) extends Stateless:
    val out: MultiPort[Int] = MultiPort.output[Int](width)
    private val srcR: InsideContainer = InsideContainer(width)
    private val src: Child.One[InsideContainer] = Child(srcR)
    override def outputs = Vector(out)
    override def children = Vector(src)
    override def connections = Vector(srcR.out ~> out)

  final class MultiportFromHierarchy(width: Int) extends Stateless:
    val aR: Container = Container(width)
    val a: Child.One[Container] = Child(aR)
    val bR: SumDestination = SumDestination(width)
    val b: Child.One[SumDestination] = Child(bR)
    override def children = Vector(a, b)
    override def connections = Vector(aR.out ~> bR.in)

  // InterleavedHierarchy.lf

  final class TwoCounter extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 0)
    val out: MultiPort[Int] = MultiPort.output[Int](2)
    private val t: Timer = Timer(Duration.Zero, 10.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out) { (s, _) =>
        val es = out.channels.zipWithIndex.map((c, i) => c := s.count + i)
        (s.withCount(s.count + out.width), Effects.all(es))
      }
    )

  /** Writes the values of its multiport `in`. */
  final class Gather(width: Int) extends Stateless:
    val in: MultiPort[Int] = MultiPort.input[Int](width)
    val got: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) => (s, got := show(v.values(in))))
    )

  // NestedInterleavedBanks.lf

  final class NestedA(outer: Int, index: Int) extends Stateless:
    val p: MultiPort[Int] = MultiPort.output[Int](2)
    override def outputs = Vector(p)
    override def reactions = Vector(
      Reaction[S]
        .on(startup)
        .effects(p)((s, _) =>
          (s, Effects.all((0 until 2).map(i => p(i) := outer * 4 + index * 2 + i + 1)))
        )
    )

  // BroadcastAfter.lf, MultiportToBankAfter.lf

  final class Startup42 extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := 42))
    )

  /** `Destination` with one input: writes the value it receives. */
  final class Echo extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) => (s, got := v.get(in)))
    )

  /** `Source` of `MultiportToBankAfter` and `MultiportToMultiport2`: writes `i` on channel `i`. */
  final class IndexSource(width: Int) extends Stateless:
    val out: MultiPort[Int] = MultiPort.output[Int](width)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S]
        .on(startup)
        .effects(out)((s, _) => (s, Effects.all((0 until width).map(i => out(i) := i))))
    )

  // DualBanks.lf: `Hello` and `World` extend `Base`. LF `bank_index` is the constructor index.

  abstract class Base(index: Int) extends Stateless:
    val i: Input[Boolean] = Input.named[Boolean]("I", "Boolean")
    val got: Output[String] = Output[String]
    val greeting: String
    override def inputs = Vector(i)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(i).effects(got)((s, _) => (s, got := s"$greeting $index"))
    )

  final class Hello(index: Int) extends Base(index):
    val greeting: String = "Hello"

  final class World(index: Int) extends Base(index):
    val greeting: String = "World"

  // MultiportToMultiport2.lf

  final class MultiportToMultiport2 extends Stateless:
    val a1R: IndexSource = IndexSource(3)
    val a1: Child.One[IndexSource] = Child(a1R)
    val a2R: IndexSource = IndexSource(2)
    val a2: Child.One[IndexSource] = Child(a2R)
    val bR: Gather = Gather(5)
    val b: Child.One[Gather] = Child(bR)
    override def children = Vector(a1, a2, b)
    override def connections = Vector(Connection.of(a1R.out, a2R.out)(bR.in))

  // BankIndexInitializer.lf: `value = table[bank_index]`.

  final class ValueSource(value: Int) extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := value))
    )

  // NestedBanks.lf

  final class NestedBanksB(aIndex: Int, index: Int) extends Stateless:
    val y: MultiPort[Int] = MultiPort.output[Int](2)
    override def outputs = Vector(y)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(y) { (s, _) =>
        val base = aIndex * 4 + index * 2
        (s, (y(0) := base) ++ (y(1) := base + 1))
      }
    )

  final class NestedBanksC extends Stateless:
    val z: MultiPort[Int] = MultiPort.input[Int](2)
    val fR: Echo = Echo()
    val f: Child.One[Echo] = Child(fR)
    val gR: Echo = Echo()
    val g: Child.One[Echo] = Child(gR)
    override def inputs = Vector(z)
    override def children = Vector(f, g)
    override def connections = Vector(Connection.of(z)(fR.in, gR.in))

  // ReactionToContainedBank.lf, ReactionToContainedBank2.lf, ReactionToContainedBankMultiport.lf

  /** `TestCount`: writes each value it receives, counted from 1. */
  final class TestCount extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) => (s, got := v.get(in)))
    )

  // Sparse.lf: two channels per tag, the higher one written first.

  final class SparseSource(width: Int) extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 0)
    val out: MultiPort[Int] = MultiPort.output[Int](width)
    private val t: Timer = Timer(Duration.Zero, 1.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out) { (s, _) =>
        val next = if s.count + 1 >= width then 0 else s.count + 1
        (s.withCount(next), (out(next) := next) ++ (out(s.count) := s.count))
      }
    )

  /** Writes the present channels in the order the reaction sees them, as `channel=value`. */
  final class SparseSink(width: Int) extends Stateless:
    val in: MultiPort[Int] = MultiPort.input[Int](width)
    val got: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S]
        .on(in)
        .effects(got)((s, v) =>
          (s, got := v.presentChannels(in).map(c => s"${c}=${v.get(in(c))}").mkString(" "))
        )
    )

  final class Sparse(width: Int) extends Stateless:
    val sR: SparseSource = SparseSource(width)
    val s: Child.One[SparseSource] = Child(sR)
    val dR: SparseSink = SparseSink(width)
    val d: Child.One[SparseSink] = Child(dR)
    override def children = Vector(s, d)
    override def connections = Vector(sR.out ~> dR.in)

  // Bank parents. A reaction that writes member inputs declares the bank port held in a field
  // (`testIn`) and writes its channels: one value, so capture checking relates the two.

  final class InterleavedHierarchy extends Stateless:
    val a: Bank[TwoCounter] = Bank(3)(_ => TwoCounter())
    val b: Bank[Gather] = Bank(2)(_ => Gather(3))
    override def children = Vector(a, b)
    override def connections = Vector(a.ports(_.out) ~> interleaved(b.ports(_.in)))

  final class NestedB(index: Int) extends Stateless:
    val q: MultiPort[Int] = MultiPort.output[Int](4)
    private val a: Bank[NestedA] = Bank(2)(i => NestedA(index, i))
    override def outputs = Vector(q)
    override def children = Vector(a)
    override def connections = Vector(interleaved(a.ports(_.p)) ~> q)

  final class NestedInterleavedBanks extends Stateless:
    val b: Bank[NestedB] = Bank(2)(NestedB(_))
    val cR: Gather = Gather(8)
    val c: Child.One[Gather] = Child(cR)
    override def children = Vector[Child[?]](b, c)
    override def connections = Vector(b.ports(_.q) ~> cR.in)

  final class BroadcastAfter extends Stateless:
    val aR: Startup42 = Startup42()
    val a: Child.One[Startup42] = Child(aR)
    val b: Bank[Echo] = Bank(4)(_ => Echo())
    override def children = Vector[Child[?]](a, b)
    override def connections = Vector((aR.out ~> b.ports(_.in)).asBroadcast.after(1000.ms))

  final class MultiportToBankAfter(width: Int) extends Stateless:
    val aR: IndexSource = IndexSource(width)
    val a: Child.One[IndexSource] = Child(aR)
    val b: Bank[Echo] = Bank(width)(_ => Echo())
    override def children = Vector[Child[?]](a, b)
    override def connections = Vector((aR.out ~> b.ports(_.in)).after(1000.ms))

  final class DualBanks extends Stateless:
    val hellos: Bank[Hello] = Bank(3)(Hello(_))
    val worlds: Bank[World] = Bank(3)(World(_))
    val hellosI: BankPorts[Boolean] = hellos.ports(_.i)
    val worldsI: BankPorts[Boolean] = worlds.ports(_.i)
    override def children = Vector[Child[?]](hellos, worlds)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(hellosI, worldsI) { (s, _) =>
        (s, Effects.all(hellosI.channels.map(_ := true)) ++ Effects.all(worldsI.channels.map(_ := true)))
      }
    )

  final class BankIndexInitializer extends Stateless:
    private val table = Vector(4, 3, 2, 1)
    val source: Bank[ValueSource] = Bank(4)(i => ValueSource(table(i)))
    val sinkR: Gather = Gather(4)
    val sink: Child.One[Gather] = Child(sinkR)
    override def children = Vector[Child[?]](source, sink)
    override def connections = Vector(source.ports(_.out) ~> sinkR.in)

  final class NestedBanksA(index: Int) extends Stateless:
    val x: MultiPort[Int] = MultiPort.output[Int](4)
    private val b: Bank[NestedBanksB] = Bank(2)(NestedBanksB(index, _))
    override def outputs = Vector(x)
    override def children = Vector(b)
    override def connections = Vector(b.ports(_.y) ~> x)

  final class NestedBanks extends Stateless:
    val a: Bank[NestedBanksA] = Bank(2)(NestedBanksA(_))
    val c: Bank[NestedBanksC] = Bank(3)(_ => NestedBanksC())
    val dR: Gather = Gather(2)
    val d: Child.One[Gather] = Child(dR)
    val eR: Gather = Gather(8)
    val e: Child.One[Gather] = Child(eR)
    override def children = Vector[Child[?]](a, c, d, e)
    override def connections = Vector(
      Connection.of(a.ports(_.x))(c.ports(_.z), dR.in, eR.in).asBroadcast
    )

  final class ReactionToContainedBank(width: Int) extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 1)
    private val t: Timer = Timer(Duration.Zero, 100.ms)
    val test: Bank[TestCount] = Bank(width)(_ => TestCount())
    val testIn: BankPorts[Int] = test.ports(_.in)
    override def timers = Vector(t)
    override def children = Vector(test)
    override def reactions = Vector(
      Reaction[S].on(t).effects(testIn) { (s, _) =>
        (s.withCount(s.count + 1), Effects.all(testIn.channels.map(_ := s.count)))
      }
    )

  final class ReactionToContainedBank2 extends Stateless:
    val a: Child.One[ReactionToContainedBank] = Child(ReactionToContainedBank(2))
    val b: Child.One[ReactionToContainedBank] = Child(ReactionToContainedBank(4))
    override def children = Vector(a, b)

  final class ReactionToContainedBankMultiport(width: Int) extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 1)
    private val t: Timer = Timer(Duration.Zero, 100.ms)
    val test: Bank[Gather] = Bank(width)(_ => Gather(width))
    // Bank-major: channel `i` of member `m` is `testIn.channels(m * width + i)`.
    val testIn: BankPorts[Int] = test.ports(_.in)
    override def timers = Vector(t)
    override def children = Vector(test)
    override def reactions = Vector(
      Reaction[S].on(t).effects(testIn) { (s, _) =>
        val es = (0 until width).map { i =>
          Effects.all[{testIn}]((0 until width).map(m => testIn.channels(m * width + i) := s.count + i))
        }
        (s.withCount(s.count + width), Effects.all[{testIn}](es))
      }
    )
