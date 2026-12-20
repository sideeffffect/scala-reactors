package reactors.bench

import language.experimental.captureChecking

import reactors.{Duration, ns}
import reactors.cap.*

/** One reactor with 4 reactions on one timer; each writes its own state and output and burns
  * about `work` xorshift steps. The declarations are separate, so the assembly puts all 4 on one
  * level (the old DSL chained them in priority order: 4 levels).
  */
final class Quad(work: Int) extends Reactor:
  val t: Timer^ = timer(Duration.Zero, 1.ns)
  val o0: Output[Long]^ = output[Long]
  val o1: Output[Long]^ = output[Long]
  val o2: Output[Long]^ = output[Long]
  val o3: Output[Long]^ = output[Long]
  val s0: State.Of[Long, this.type]^ = state(0L)
  val s1: State.Of[Long, this.type]^ = state(1L)
  val s2: State.Of[Long, this.type]^ = state(2L)
  val s3: State.Of[Long, this.type]^ = state(3L)
  reaction(t).effects(o0).writes(s0) { s0.set(Quad.spin(s0.get, work)); o0.set(s0.get) }
  reaction(t).effects(o1).writes(s1) { s1.set(Quad.spin(s1.get, work)); o1.set(s1.get) }
  reaction(t).effects(o2).writes(s2) { s2.set(Quad.spin(s2.get, work)); o2.set(s2.get) }
  reaction(t).effects(o3).writes(s3) { s3.set(Quad.spin(s3.get, work)); o3.set(s3.get) }

object Quad:
  /** `n` xorshift steps from `seed`. */
  def spin(seed: Long, n: Int): Long =
    var x = seed | 1L
    var i = 0
    while i < n do
      x ^= x << 13
      x ^= x >>> 7
      x ^= x << 17
      i += 1
    x
