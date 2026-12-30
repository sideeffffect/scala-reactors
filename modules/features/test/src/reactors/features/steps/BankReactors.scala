package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*
import reactors.RandomReactors.*

// Reactors of features/011-banks-and-multiports (capture-checked, safe mode).

/** Writes its bank index on `out` at startup. LF `bank_index` is the constructor index. */
final class BankIndexSource(index: Int) extends Stateless:
  val out: Output[Int] = Output[Int]
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(out)((s, _) => (s, out := index))
  )

/** Writes `value` on `out` at startup. */
final class BankValueSource(value: Int) extends Stateless:
  val out: Output[Int] = Output[Int]
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(out)((s, _) => (s, out := value))
  )

/** At startup writes `10 * index + j` on each channel `j` of `out` that is in `only`. */
final class BankMultiSource(index: Int, width: Int, only: Set[Int]) extends Stateless:
  val out: MultiPort[Int] = MultiPort.output[Int](width)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S]
      .on(startup)
      .effects(out)((s, _) =>
        (s, Effects.all((0 until width).filter(only).map(j => out(j) := 10 * index + j)))
      )
  )

/** Reads a multiport: writes the channel values (`-` when absent) and the present channels. */
final class BankGather(width: Int) extends Stateless:
  val in: MultiPort[Int] = MultiPort.input[Int](width)
  val got: Output[String] = Output[String]
  val present: Output[String] = Output[String]
  override def inputs = Vector(in)
  override def outputs = Vector(got, present)
  override def reactions = Vector(
    Reaction[S].on(in).effects(got, present) { (s, v) =>
      (
        s,
        (got := v.values(in).map(_.fold("-")(_.toString)).mkString(", ")) ++
          (present := v.presentChannels(in).mkString(", "))
      )
    }
  )

/** A member of a mesh: sends `10 * idx + j` on channel `j`, writes what it receives. */
final class BankNode(idx: Int, n: Int) extends Stateless:
  val in: MultiPort[Int] = MultiPort.input[Int](n)
  val out: MultiPort[Int] = MultiPort.output[Int](n)
  val got: Output[String] = Output[String]
  override def inputs = Vector(in)
  override def outputs = Vector(out, got)
  override def reactions = Vector(
    Reaction[S]
      .on(startup)
      .effects(out)((s, _) => (s, Effects.all((0 until n).map(j => out(j) := 10 * idx + j)))),
    Reaction[S]
      .on(in)
      .effects(got)((s, v) => (s, got := v.values(in).map(_.fold("-")(_.toString)).mkString(", ")))
  )

/** A bank `b` of sources and a multiport reader `g`, connected (or broadcast) as the steps say. */
final class BankTopology(
    width: Int,
    make: Int -> Reactor^{caps.fresh},
    port: (r: Reactor^) -> PortSet[Int]^{r},
    gatherWidth: Int,
    broadcastIt: Boolean,
    allow: Set[Warning] = Set.empty
) extends Stateless:
  val b: Bank[Reactor] = Bank(width)(make)
  val gR: BankGather = BankGather(gatherWidth)
  val g: Child.One[BankGather] = Child.named("g", gR)
  override def children = Vector[Child[?]](b, g)
  override def connections =
    val c = (b.ports(port) ~> gR.in).allowing(allow.toSeq*)
    Vector(if broadcastIt then c.asBroadcast else c)

/** A bank of [[BankNode]]s connected to itself: `nodes.out -> interleaved(nodes.in)`. */
final class BankMesh(n: Int) extends Stateless:
  val nodes: Bank[BankNode] = Bank(n)(BankNode(_, n))
  override def children = Vector(nodes)
  override def connections = Vector(nodes.ports(_.out) ~> interleaved(nodes.ports(_.in)))

/** `k` copies of a random network in a bank, one level deeper. */
final class BankOfNetworks(spec: NetSpec, k: Int) extends Stateless:
  val b: Bank[RNet] = Bank(k)(_ => RNet(spec))
  override def children = Vector(b)

/** A child that holds a bank of [[BankUpstreamReactors.TestCount]]. */
final class BankHolder extends Stateless:
  val test: Bank[BankUpstreamReactors.TestCount] = Bank(2)(_ => BankUpstreamReactors.TestCount())
  override def children = Vector(test)

/** A reaction that writes the inputs of the bank of its child [[BankHolder]]. */
final class BankGrandchildWriter extends Stateless:
  val hR: BankHolder = BankHolder()
  val h: Child.One[BankHolder] = Child.named("h", hR)
  // A field: the effect the reaction declares and the channels its body writes are one value.
  val testIn: BankPorts[Int] = hR.test.ports(_.in)
  override def children = Vector(h)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(testIn) { (s, _) =>
      (s, Effects.all(testIn.channels.map(_ := 1)))
    }
  )
