package reactors.bench

import cats.effect.unsafe.implicits.global
import org.openjdk.jmh.annotations.*
import reactors.{BodyTime, Duration, Reactor, RunConfig, RunResult}
import reactors.cap.Program
import _root_.zio.blocks.async.block

import java.util.concurrent.TimeUnit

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
    if shape.startsWith("chain") then Program.coreOf(Chain(10))
    else if heavy then Program.coreOf(HeavyFan(10, 20000))
    else Program.coreOf(Fan(10))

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
