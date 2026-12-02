package reactors.typelevel

import cats.effect.{IO, Resource}
import cats.effect.std.Dispatcher
import cats.syntax.all.*
import reactors.*
import reactors.Engine.{Buffer, Next, Scheduler}

import java.util.concurrent.TimeUnit
import scala.concurrent.duration.FiniteDuration

/** A program that is running. */
trait Running:

  /** Schedules a physical action from outside the program. */
  def schedule[T](a: Action[T], v: T, extra: Duration = Duration.Zero): IO[Unit]

  /** Feeds a stream of values into a physical action. */
  def feed[T](a: Action[T], values: fs2.Stream[IO, T]): IO[Unit] =
    values.evalMap(schedule(a, _)).compile.drain

  /** Asks the program to stop at the next microstep. */
  def stop: IO[Unit]
  def join: IO[RunResult]

/** The reactor runtime on cats-effect: one fiber per enclave drives the shared [[Engine]]. Physical
  * time is `IO.realTime`, so `TestControl` runs programs in virtual time.
  */
object Runtime:

  /** Assembles and runs `main` until it stops. */
  def run(main: Reactor, cfg: RunConfig = RunConfig()): IO[RunResult] =
    IO(Assembly.of(main)).flatMap(run(_, cfg))

  def run(asm: Assembly, cfg: RunConfig): IO[RunResult] = start(asm, cfg).use(_.join)

  /** Starts a program in the background. The resource cancels it on release. */
  def start(main: Reactor, cfg: RunConfig): Resource[IO, Running] =
    Resource.eval(IO(Assembly.of(main))).flatMap(start(_, cfg))

  def start(asm: Assembly, cfg: RunConfig): Resource[IO, Running] =
    for
      dispatcher <- Dispatcher.parallel[IO](await = false)
      startTime <- Resource.eval(now)
      prog = Engine.program(asm, cfg, startTime, platform(dispatcher))
      fiber <- prog.schedulers.parTraverse(Driver(_).loop).map(prog.merge).background
    yield new Running:
      def schedule[T](a: Action[T], v: T, extra: Duration): IO[Unit] =
        now.flatMap(t => IO(prog.schedule(a, v, extra, t)))
      def stop: IO[Unit] = IO(prog.stop())
      def join: IO[RunResult] = fiber.flatMap(_.embed(IO.raiseError(ReactorError("run cancelled"))))

  private val now: IO[Long] = IO.realTime.map(_.toNanos)

  /** Background work through the run's `Dispatcher`. After the run it is released; work submitted
    * then (a late callback of a foreign thread) is dropped.
    */
  private def platform(d: Dispatcher[IO]): Platform = new Platform:
    private def fire(io: IO[Unit]): Unit =
      try d.unsafeRunAndForget(io)
      catch case _: IllegalStateException => ()
    def submit(f: Long => Unit): Unit = fire(now.flatMap(t => IO(f(t))))
    def submitBlocking(f: Long => Unit): Unit = fire(now.flatMap(t => IO.blocking(f(t))))

  /** The loop of one enclave, as described in [[Engine]]. */
  private final class Driver(s: Scheduler):

    def loop: IO[RunResult] =
      IO(s.resetSignal()) *> now.flatMap(t => IO(s.next(t)).map(t -> _)).flatMap {
        case (_, Next.Await)         => awaitSignal *> loop
        case (_, Next.Finish(t))     => finish(t)
        case (n, Next.Step(t, last)) =>
          IO(s.canProcess(t, n)).flatMap { ok =>
            if !ok then awaitSignal *> loop
            else
              waitUntil(t.time).flatMap { early =>
                IO(!early && s.begin(t)).flatMap { go =>
                  if !go then loop
                  else if last then finish(t)
                  else processTag(t, last = false) *> loop
                }
              }
          }
      }

    private def finish(t: Tag): IO[RunResult] = processTag(t, last = true) *> IO(s.finishRun(t))

    private def processTag(g: Tag, last: Boolean): IO[Unit] =
      now.flatMap(t => IO(s.beginTag(g, t, last))) *> runLevels *> IO(s.endOfTag(g))

    private def runOne(rid: Int): IO[(Int, Buffer)] = now.flatMap(t => IO(s.runOne(rid, t)))

    private def runLevels: IO[Unit] = IO(s.nextBatch()).flatMap { batch =>
      if batch.isEmpty then IO.unit
      else
        val exec =
          if s.workers > 1 && batch.size > 1 then IO.parTraverseN(s.workers)(batch)(runOne)
          else batch.traverse(runOne)
        exec.flatMap(bufs => now.flatMap(t => IO(s.commit(bufs, t)))) *> runLevels
    }

    /** Waits until physical time reaches `t`. True if woken early by an external event. */
    private def waitUntil(t: Long): IO[Boolean] =
      if s.fast then IO.pure(false)
      else
        now.flatMap { n =>
          val d = t - n
          if d <= 0 then IO.pure(false)
          else
            IO.race(IO.sleep(FiniteDuration(d, TimeUnit.NANOSECONDS)), awaitSignal).map(_.isRight)
        }

    /** Completes after a wake since the last `resetSignal`. */
    private def awaitSignal: IO[Unit] = IO.async[Unit] { cb =>
      IO {
        val f = () => cb(Right(()))
        s.onWake(f)
        Some(IO(s.cancelWake(f)))
      }
    }

/** Entry point used by generated `main` objects of the Typelevel runtime. */
object LfMain:
  def run(main: Reactor, base: RunConfig, args: Array[String]): Unit =
    import cats.effect.unsafe.implicits.global
    LfOptions.main(base, args)(cfg => Runtime.run(main, cfg).unsafeRunSync())
