package reactors.bench

import cats.effect.unsafe.implicits.global
import org.openjdk.jmh.annotations.*
import reactors.{BodyTime, Duration, Reactor, RunConfig, RunResult}
import reactors.cap.Program
import _root_.zio.blocks.async.block

import java.util.concurrent.TimeUnit

/** Level parallelism inside one reactor: [[Quad]] (4 reactions of ~20 µs on one timer), 100 tags,
  * so 400 reactions per op. `quad`: 1 worker; `quadW4`: 4 workers.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(2)
class QuadBench:

  @Param(Array("quad", "quadW4"))
  var shape: String = scala.compiletime.uninitialized

  private def main: Reactor = Program.coreOf(Quad(20000))

  private def cfg: RunConfig = RunConfig(
    fast = true,
    timeout = Some(Duration.nanos(99L)),
    workers = if shape.endsWith("W4") then 4 else 1,
    trace = false
  )

  @Benchmark
  def typelevelReal(): RunResult =
    _root_.reactors.typelevel.Runtime.start(main, cfg, BodyTime.Real).use(_.join).unsafeRunSync()

  @Benchmark
  def zio(): RunResult = _root_.reactors.zio.Runtime.run(main, cfg).block
