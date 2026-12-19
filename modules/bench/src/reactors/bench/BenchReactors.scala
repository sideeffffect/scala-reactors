package reactors.bench

import language.experimental.captureChecking

import reactors.{Duration, ns}
import reactors.cap.*

// Capability-DSL reactors of [[ReactionBench]]. The benchmark class stays in a file without capture
// checking: `block` of zio-blocks crashes the checker (CyclicReference on `Async`, P3-F11).

/** Emits 1, 2, ... at every tag (timer period 1 ns). */
final class Source extends Reactor:
  val out: Output[Long]^ = output[Long]
  val t: Timer^ = timer(Duration.Zero, 1.ns)
  val n: State.Of[Long, this.type]^ = state(0L)
  reaction(t).effects(out).writes(n) {
    n.update(_ + 1)
    out.set(n.get)
  }

/** A trivial reaction body. */
final class Inc extends Reactor:
  val in: Input[Long]^ = input[Long]
  val out: Output[Long]^ = output[Long]
  reaction(in).effects(out)(out.set(in.get + 1))

/** A body of about `work` xorshift steps of CPU work (20 000 ≈ 20 µs on the benchmark machine). */
final class Busy(work: Int) extends Reactor:
  val in: Input[Long]^ = input[Long]
  val out: Output[Long]^ = output[Long]
  reaction(in).effects(out) {
    var x = in.get | 1L
    var i = 0
    while i < work do
      x ^= x << 13
      x ^= x >>> 7
      x ^= x << 17
      i += 1
    out.set(x)
  }

/** `Source` then `width` reactions of [[Busy]] in one level. */
final class HeavyFan(width: Int, work: Int) extends Reactor:
  val src: Source^ = child(Source())
  private var i = 0
  while i < width do
    val b: Busy^ = childNamed(s"busy$i", Busy(work))
    connect(src.out, b.in)
    i += 1

/** `Source` then `depth` reactions in sequence: one reaction per level. */
final class Chain(depth: Int) extends Reactor:
  val src: Source^ = child(Source())
  private def link(prev: Output[Long]^, i: Int): Unit =
    if i < depth then
      val inc: Inc^ = childNamed(s"inc$i", Inc())
      connect(prev, inc.in)
      link(inc.out, i + 1)
  link(src.out, 0)

/** `Source` then `width` reactions in one level. */
final class Fan(width: Int) extends Reactor:
  val src: Source^ = child(Source())
  private var i = 0
  while i < width do
    val inc: Inc^ = childNamed(s"inc$i", Inc())
    connect(src.out, inc.in)
    i += 1
