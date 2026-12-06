package reactors.bench

import cats.effect.unsafe.implicits.global
import org.openjdk.jmh.annotations.*
import reactors.{BodyTime, Duration, Reactor, RunConfig, RunResult, ns}
import _root_.zio.blocks.async.block

import java.util.concurrent.TimeUnit

/** Emits 1, 2, ... at every tag (timer period 1 ns). */
final class Source extends Reactor:
  val out = output[Long]
  val t = timer(Duration.Zero, 1.ns)
  val n = state(0L)
  reaction(t).effects(out) {
    n.update(_ + 1)
    out.set(n.get)
  }

/** A trivial reaction body. */
final class Inc extends Reactor:
  val in = input[Long]
  val out = output[Long]
  reaction(in).effects(out)(out.set(in.get + 1))

/** A body of about `work` xorshift steps of CPU work (20 000 ≈ 20 µs on the benchmark machine). */
final class Busy(work: Int) extends Reactor:
  val in = input[Long]
  val out = output[Long]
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
  val src = child(Source())
  val busy = Vector.fill(width)(child(Busy(work)))
  busy.foreach(b => connect(src.out, b.in))

/** `Source` then `depth` reactions in sequence: one reaction per level. */
final class Chain(depth: Int) extends Reactor:
  val src = child(Source())
  val incs = Vector.fill(depth)(child(Inc()))
  connect(src.out, incs.head.in)
  incs.zip(incs.tail).foreach((a, b) => connect(a.out, b.in))

/** `Source` then `width` reactions in one level. */
final class Fan(width: Int) extends Reactor:
  val src = child(Source())
  val incs = Vector.fill(width)(child(Inc()))
  incs.foreach(i => connect(src.out, i.in))

/** Many short reactions in fast mode, without trace: the cost per reaction of each runtime.
  * `typelevelReal` is the Typelevel runtime as it runs real-time bodies; `typelevelVirtual` runs
  * the same bodies as plain `IO` (`BodyTime.Virtual` takes this path when no body sleeps). Each
  * invocation runs `ticks * 11` reactions (`heavy`: `ticks / 100 * 11`).
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(2)
class ReactionBench:

  /** `chain`: 1 + 10 levels of 1 reaction. `fan`: 1 + 1 level of 10 reactions. `heavy`: 1 + 1 level
    * of 10 [[Busy]] reactions (~20 µs each), `ticks / 100` tags. `W4`: with 4 workers.
    */
  @Param(Array("chain", "chainW4", "fan", "fanW4", "heavy", "heavyW4"))
  var shape: String = scala.compiletime.uninitialized

  @Param(Array("10000"))
  var ticks: Int = scala.compiletime.uninitialized

  private def heavy: Boolean = shape.startsWith("heavy")

  private def main: Reactor =
    if shape.startsWith("chain") then Chain(10)
    else if heavy then HeavyFan(10, 20000)
    else Fan(10)

  private def cfg: RunConfig = RunConfig(
    fast = true,
    timeout = Some(Duration.nanos((if heavy then ticks / 100 else ticks) - 1L)),
    workers = if shape.endsWith("W4") then 4 else 1,
    trace = false
  )

  @Benchmark
  def typelevelReal(): RunResult =
    _root_.reactors.typelevel.Runtime.start(main, cfg, BodyTime.Real).use(_.join).unsafeRunSync()

  @Benchmark
  def typelevelVirtual(): RunResult =
    _root_.reactors.typelevel.Runtime.start(main, cfg, BodyTime.Virtual).use(_.join).unsafeRunSync()

  @Benchmark
  def zio(): RunResult = _root_.reactors.zio.Runtime.run(main, cfg).block
