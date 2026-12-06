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
  * `typelevelBlocking` is the Typelevel runtime as it runs real-time bodies; `typelevelDelay` runs
  * the same bodies as plain `IO` (`BodyTime.Virtual` takes this path when no body sleeps). Each
  * invocation runs `ticks * 11` reactions.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(2)
class ReactionBench:

  /** `chain`: 1 + 10 levels of 1 reaction. `fan`: 1 + 1 level of 10 reactions, `fanW4` with 4
    * workers.
    */
  @Param(Array("chain", "fan", "fanW4"))
  var shape: String = scala.compiletime.uninitialized

  @Param(Array("10000"))
  var ticks: Int = scala.compiletime.uninitialized

  private def main: Reactor = shape match
    case "chain" => Chain(10)
    case _       => Fan(10)

  private def cfg: RunConfig = RunConfig(
    fast = true,
    timeout = Some(Duration.nanos(ticks - 1L)),
    workers = if shape == "fanW4" then 4 else 1,
    trace = false
  )

  @Benchmark
  def typelevelBlocking(): RunResult =
    _root_.reactors.typelevel.Runtime.start(main, cfg, BodyTime.Real).use(_.join).unsafeRunSync()

  @Benchmark
  def typelevelDelay(): RunResult =
    _root_.reactors.typelevel.Runtime.start(main, cfg, BodyTime.Virtual).use(_.join).unsafeRunSync()

  @Benchmark
  def zio(): RunResult = _root_.reactors.zio.Runtime.run(main, cfg).block
