package reactors.bench

import cats.effect.unsafe.implicits.global
import org.openjdk.jmh.annotations.*
import reactors.{Mode as _, Source as _, *}
import _root_.zio.blocks.async.block

import java.util.concurrent.TimeUnit
import scala.annotation.tailrec

/** Emits 1, 2, ... at every tag (timer period 1 ns). */
final class Source extends Reactor:
  type S <: Rec { val n: Long; def withN(v: Long): S }
  def initial: S = Rec.of[S](n = 0L)
  val out = Output[Long]
  val t = Timer(Duration.Zero, 1.ns)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s.withN(s.n + 1), out := s.n + 1))
  )

/** A trivial reaction body. */
final class Inc extends Stateless:
  val in = Input[Long]
  val out = Output[Long]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in) + 1))
  )

/** A body of about `work` xorshift steps of CPU work (20 000 ≈ 20 µs on the benchmark machine). */
final class Busy(work: Int) extends Stateless:
  val in = Input[Long]
  val out = Output[Long]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(in), effects = Vector(out))((s, v) =>
      (s, out := Busy.spin(v.get(in) | 1L, work))
    )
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
  val src = Child(Source())
  val busy = Vector.tabulate(width)(i => Child.named(s"busy$i", Busy(work)))
  override def children = src +: busy
  override def connections = busy.map(b => src(_.out) ~> b(_.in))

/** `Source` then `depth` reactions in sequence: one reaction per level. */
final class Chain(depth: Int) extends Stateless:
  val src = Child(Source())
  val incs = Vector.tabulate(depth)(i => Child.named(s"inc$i", Inc()))
  override def children = src +: incs
  override def connections =
    (src(_.out) ~> incs.head(_.in)) +: incs.zip(incs.tail).map((a, b) => a(_.out) ~> b(_.in))

/** `Source` then `width` reactions in one level. */
final class Fan(width: Int) extends Stateless:
  val src = Child(Source())
  val incs = Vector.tabulate(width)(i => Child.named(s"inc$i", Inc()))
  override def children = src +: incs
  override def connections = incs.map(i => src(_.out) ~> i(_.in))

/** Many short reactions in fast mode, without trace: the cost per reaction of each runtime.
  * `typelevelReal` is the Typelevel runtime as it runs real-time bodies; `typelevelVirtual` runs
  * the same bodies as plain `IO` (`BodyTime.Virtual` with zero cost takes this path). Each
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
  // JMH sets `@Param` fields after construction, so they must be `var`s.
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
    _root_.reactors.typelevel.Runtime
      .start(main, cfg, BodyTime.Virtual())
      .use(_.join)
      .unsafeRunSync()

  @Benchmark
  def zio(): RunResult = _root_.reactors.zio.Runtime.run(main, cfg).block
