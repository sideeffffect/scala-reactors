package reactors.bench

import cats.effect.{IO, Resource}
import cats.effect.unsafe.implicits.global
import org.openjdk.jmh.annotations.*

import java.util.concurrent.{Executors, TimeUnit}
import scala.concurrent.ExecutionContext

/** The cost of running a trivial body, as the Typelevel driver can: `IO.delay` on the compute pool,
  * `IO.blocking` on the compute pool (one hand-off per body), and `IO.delay` on an own thread
  * (`evalOn` a single-thread executor, as `Runtime.onOwnThreads`). Each invocation runs `bodies`
  * bodies in sequence.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(2)
class BodyBench:

  // JMH sets `@Param` fields after construction, so they must be `var`s; `n` is the side effect
  // that the measured body performs.
  @Param(Array("100000"))
  var bodies: Int = scala.compiletime.uninitialized

  var n: Long = 0L
  private def body(): Unit = n += 1

  private def loop(run: IO[Unit]): IO[Unit] =
    def go(i: Int): IO[Unit] = if i == 0 then IO.unit else run >> go(i - 1)
    go(bodies)

  @Benchmark
  def computeDelay(): Unit = loop(IO(body())).unsafeRunSync()

  @Benchmark
  def computeBlocking(): Unit = loop(IO.blocking(body())).unsafeRunSync()

  @Benchmark
  def ownThreadDelay(): Unit =
    Resource
      .make(IO(Executors.newFixedThreadPool(1)))(e => IO(e.shutdown()))
      .use(e => loop(IO(body())).evalOn(ExecutionContext.fromExecutor(e)))
      .unsafeRunSync()
