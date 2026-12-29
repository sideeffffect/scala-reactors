package reactors.features.steps

import reactors.*

/** Programs ported from the LF test suite (`test/C/src/multiport`). The checks of the LF reactors
  * become values on a `got` port that the scenarios compare.
  */
object BankUpstream:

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
    private val t = Timer(Duration.Zero, 200.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out)) { (s, _) =>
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
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) =>
        (s, got := v.values(in).flatten.sum)
      )
    )

  final class InsideContainer(width: Int) extends Stateless:
    val out: MultiPort[Int] = MultiPort.output[Int](width)
    private val src = Child(CountingSource(width))
    override def outputs = Vector(out)
    override def children = Vector(src)
    override def connections = Vector(src(_.out) ~> out)

  final class Container(width: Int) extends Stateless:
    val out: MultiPort[Int] = MultiPort.output[Int](width)
    private val src = Child(InsideContainer(width))
    override def outputs = Vector(out)
    override def children = Vector(src)
    override def connections = Vector(src(_.out) ~> out)

  final class MultiportFromHierarchy(width: Int) extends Stateless:
    val a = Child(Container(width))
    val b = Child(SumDestination(width))
    override def children = Vector(a, b)
    override def connections = Vector(a(_.out) ~> b(_.in))

  // InterleavedHierarchy.lf

  final class TwoCounter extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 0)
    val out: MultiPort[Int] = MultiPort.output[Int](2)
    private val t = Timer(Duration.Zero, 10.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out)) { (s, _) =>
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
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) => (s, got := show(v.values(in))))
    )

  final class InterleavedHierarchy extends Stateless:
    val a: Bank[TwoCounter] = Bank(3)(_ => TwoCounter())
    val b: Bank[Gather] = Bank(2)(_ => Gather(3))
    override def children = Vector(a, b)
    override def connections = Vector(a.ports(_.out) ~> interleaved(b.ports(_.in)))

  // NestedInterleavedBanks.lf

  final class NestedA(outer: Int, index: Int) extends Stateless:
    val p: MultiPort[Int] = MultiPort.output[Int](2)
    override def outputs = Vector(p)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(p))((s, _) =>
        (s, Effects.all((0 until 2).map(i => p(i) := outer * 4 + index * 2 + i + 1)))
      )
    )

  final class NestedB(index: Int) extends Stateless:
    val q: MultiPort[Int] = MultiPort.output[Int](4)
    private val a = Bank(2)(i => NestedA(index, i))
    override def outputs = Vector(q)
    override def children = Vector(a)
    override def connections = Vector(interleaved(a.ports(_.p)) ~> q)

  final class NestedInterleavedBanks extends Stateless:
    val b: Bank[NestedB] = Bank(2)(NestedB(_))
    val c = Child(Gather(8))
    override def children = Vector(b, c)
    override def connections = Vector(b.ports(_.q) ~> c(_.in))

  // BroadcastAfter.lf, MultiportToBankAfter.lf

  final class Startup42 extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 42))
    )

  /** `Destination` with one input: writes the value it receives. */
  final class Echo extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) => (s, got := v.get(in)))
    )

  final class BroadcastAfter extends Stateless:
    val a = Child(Startup42())
    val b: Bank[Echo] = Bank(4)(_ => Echo())
    override def children = Vector(a, b)
    override def connections = Vector((a(_.out) ~> b.ports(_.in)).asBroadcast.after(1000.ms))

  /** `Source` of `MultiportToBankAfter` and `MultiportToMultiport2`: writes `i` on channel `i`. */
  final class IndexSource(width: Int) extends Stateless:
    val out: MultiPort[Int] = MultiPort.output[Int](width)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) =>
        (s, Effects.all((0 until width).map(i => out(i) := i)))
      )
    )

  final class MultiportToBankAfter(width: Int) extends Stateless:
    val a = Child(IndexSource(width))
    val b: Bank[Echo] = Bank(width)(_ => Echo())
    override def children = Vector(a, b)
    override def connections = Vector((a(_.out) ~> b.ports(_.in)).after(1000.ms))

  // DualBanks.lf: `Hello` and `World` extend `Base`. LF `bank_index` is the constructor index.

  abstract class Base(index: Int) extends Stateless:
    val i: Input[Boolean] = Input.named[Boolean]("I", "Boolean")
    val got: Output[String] = Output[String]
    protected def greeting: String
    override def inputs = Vector(i)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(i), effects = Vector(got))((s, _) => (s, got := s"$greeting $index"))
    )

  final class Hello(index: Int) extends Base(index):
    protected def greeting = "Hello"

  final class World(index: Int) extends Base(index):
    protected def greeting = "World"

  final class DualBanks extends Stateless:
    val hellos: Bank[Hello] = Bank(3)(Hello(_))
    val worlds: Bank[World] = Bank(3)(World(_))
    override def children = Vector(hellos, worlds)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(hellos.ports(_.i), worlds.ports(_.i))) {
        (s, _) =>
          (s, Effects.all((hellos.members ++ worlds.members).map(_.i := true)))
      }
    )

  // MultiportToMultiport2.lf

  final class MultiportToMultiport2 extends Stateless:
    val a1 = Child(IndexSource(3))
    val a2 = Child(IndexSource(2))
    val b = Child(Gather(5))
    override def children = Vector(a1, a2, b)
    override def connections = Vector(Connection(Vector(a1(_.out), a2(_.out)), Vector(b(_.in))))

  // BankIndexInitializer.lf: `value = table[bank_index]`.

  final class ValueSource(value: Int) extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := value))
    )

  final class BankIndexInitializer extends Stateless:
    private val table = Vector(4, 3, 2, 1)
    val source: Bank[ValueSource] = Bank(4)(i => ValueSource(table(i)))
    val sink = Child(Gather(4))
    override def children = Vector(source, sink)
    override def connections = Vector(source.ports(_.out) ~> sink(_.in))

  // NestedBanks.lf

  final class NestedBanksB(aIndex: Int, index: Int) extends Stateless:
    val y: MultiPort[Int] = MultiPort.output[Int](2)
    override def outputs = Vector(y)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(y)) { (s, _) =>
        val base = aIndex * 4 + index * 2
        (s, (y(0) := base) ++ (y(1) := base + 1))
      }
    )

  final class NestedBanksA(index: Int) extends Stateless:
    val x: MultiPort[Int] = MultiPort.output[Int](4)
    private val b = Bank(2)(NestedBanksB(index, _))
    override def outputs = Vector(x)
    override def children = Vector(b)
    override def connections = Vector(b.ports(_.y) ~> x)

  final class NestedBanksC extends Stateless:
    val z: MultiPort[Int] = MultiPort.input[Int](2)
    val f = Child(Echo())
    val g = Child(Echo())
    override def inputs = Vector(z)
    override def children = Vector(f, g)
    override def connections = Vector(Connection(Vector(z), Vector(f(_.in), g(_.in))))

  final class NestedBanks extends Stateless:
    val a: Bank[NestedBanksA] = Bank(2)(NestedBanksA(_))
    val c: Bank[NestedBanksC] = Bank(3)(_ => NestedBanksC())
    val d = Child(Gather(2))
    val e = Child(Gather(8))
    override def children = Vector(a, c, d, e)
    override def connections = Vector(
      Connection(Vector(a.ports(_.x)), Vector(c.ports(_.z), d(_.in), e(_.in))).asBroadcast
    )

  // ReactionToContainedBank.lf, ReactionToContainedBank2.lf, ReactionToContainedBankMultiport.lf

  /** `TestCount`: writes each value it receives, counted from 1. */
  final class TestCount extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) => (s, got := v.get(in)))
    )

  final class ReactionToContainedBank(width: Int) extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 1)
    private val t = Timer(Duration.Zero, 100.ms)
    val test: Bank[TestCount] = Bank(width)(_ => TestCount())
    override def timers = Vector(t)
    override def children = Vector(test)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(test.ports(_.in))) { (s, _) =>
        (s.withCount(s.count + 1), Effects.all(test.members.map(_.in := s.count)))
      }
    )

  final class ReactionToContainedBank2 extends Stateless:
    val a = Child(ReactionToContainedBank(2))
    val b = Child(ReactionToContainedBank(4))
    override def children = Vector(a, b)

  final class ReactionToContainedBankMultiport(width: Int) extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 1)
    private val t = Timer(Duration.Zero, 100.ms)
    val test: Bank[Gather] = Bank(width)(_ => Gather(width))
    override def timers = Vector(t)
    override def children = Vector(test)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(test.ports(_.in))) { (s, _) =>
        val es = (0 until width).map(i => Effects.all(test.members.map(_.in(i) := s.count + i)))
        (s.withCount(s.count + width), Effects.all(es))
      }
    )

  // Sparse.lf: two channels per tag, the higher one written first.

  final class SparseSource(width: Int) extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 0)
    val out: MultiPort[Int] = MultiPort.output[Int](width)
    private val t = Timer(Duration.Zero, 1.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out)) { (s, _) =>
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
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) =>
        (s, got := v.presentChannels(in).map(c => s"${c}=${v.get(in(c))}").mkString(" "))
      )
    )

  final class Sparse(width: Int) extends Stateless:
    val s = Child(SparseSource(width))
    val d = Child(SparseSink(width))
    override def children = Vector(s, d)
    override def connections = Vector(s(_.out) ~> d(_.in))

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
