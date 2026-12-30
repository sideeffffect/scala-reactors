package reactors.bench

import cats.effect.unsafe.implicits.global
import org.openjdk.jmh.annotations.*
import reactors.{BodyTime, Duration, Reactor, RunConfig, RunResult}
import _root_.zio.blocks.async.block

import java.util.concurrent.TimeUnit

/** Level parallelism inside one reactor (E4): [[Quad]] (4 reactions of ~20 µs on one timer), 100
  * tags, so 400 reactions per op. `serial`: no footprints (4 levels), 4 workers; `quad`: footprints
  * (1 level), 1 worker; `quadW4`: footprints, 4 workers.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(2)
class QuadBench:

  @Param(Array("serial", "quad", "quadW4"))
  var shape: String = scala.compiletime.uninitialized

  private def main: Reactor = Quad(20000, footprints = shape != "serial")

  private def cfg: RunConfig = RunConfig(
    fast = true,
    timeout = Some(Duration.nanos(99L)),
    workers = if shape == "quad" then 1 else 4,
    trace = false
  )

  @Benchmark
  def typelevelReal(): RunResult =
    _root_.reactors.typelevel.Runtime.start(main, cfg, BodyTime.Real).use(_.join).unsafeRunSync()

  @Benchmark
  def zio(): RunResult = _root_.reactors.zio.Runtime.run(main, cfg).block
