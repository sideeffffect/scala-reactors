package reactors.bench

import language.experimental.captureChecking
import language.experimental.safe

import reactors.{Source as _, *}

import scala.annotation.tailrec

// Reactors of the benchmarks (capture-checked, safe mode). The fan-out children are pure views
// (`Elements.tabulate`): a fresh element in a `Vector` does not type-check.

/** Emits 1, 2, ... at every tag (timer period 1 ns). */
final class Source extends Reactor:
  type S <: Rec { val n: Long; def withN(v: Long): S }
  def initial: S = Rec.of[S](n = 0L)
  val out: Output[Long] = Output[Long]
  val t: Timer = Timer(Duration.Zero, 1.ns)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).effects(out)((s, _) => (s.withN(s.n + 1), out := s.n + 1))
  )

/** A trivial reaction body. */
final class Inc extends Stateless:
  val in: Input[Long] = Input[Long]
  val out: Output[Long] = Output[Long]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in) + 1))
  )

/** A body of about `work` xorshift steps of CPU work (20 000 ≈ 20 µs on the benchmark machine). */
final class Busy(work: Int) extends Stateless:
  val in: Input[Long] = Input[Long]
  val out: Output[Long] = Output[Long]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(in).effects(out)((s, v) => (s, out := Busy.spin(v.get(in) | 1L, work)))
  )

object Busy:
  /** `n` xorshift steps from `x`. */
  @tailrec def spin(x: Long, n: Int): Long =
    if n <= 0 then x
    else
      val a = x ^ (x << 13)
      val b = a ^ (a >>> 7)
      spin(b ^ (b << 17), n - 1)

/** `Source` then `width` reactions of [[Busy]] in one level. */
final class HeavyFan(width: Int, work: Int) extends Stateless:
  val srcR: Source = Source()
  val src: Child.One[Source] = Child(srcR)
  private val busyR: Vector[Busy ^ {}] = Elements.tabulate(width)(_ => Busy(work))
  val busy: Vector[Child[?]] =
    Elements.map(busyR.zipWithIndex)((b, i) => Child.named(s"busy$i", b): Child[?])
  override def children = src +: busy
  override def connections = busyR.map(b => srcR.out ~> b.in)

/** `Source` then `depth` reactions in sequence: one reaction per level. */
final class Chain(depth: Int) extends Stateless:
  val srcR: Source = Source()
  val src: Child.One[Source] = Child(srcR)
  private val incR: Vector[Inc ^ {}] = Elements.tabulate(depth)(_ => Inc())
  val incs: Vector[Child[?]] =
    Elements.map(incR.zipWithIndex)((r, i) => Child.named(s"inc$i", r): Child[?])
  override def children = src +: incs
  override def connections =
    (srcR.out ~> incR.head.in) +: incR.zip(incR.tail).map((a, b) => a.out ~> b.in)

/** `Source` then `width` reactions in one level. */
final class Fan(width: Int) extends Stateless:
  val srcR: Source = Source()
  val src: Child.One[Source] = Child(srcR)
  private val incR: Vector[Inc ^ {}] = Elements.tabulate(width)(_ => Inc())
  val incs: Vector[Child[?]] =
    Elements.map(incR.zipWithIndex)((r, i) => Child.named(s"inc$i", r): Child[?])
  override def children = src +: incs
  override def connections = incR.map(r => srcR.out ~> r.in)
