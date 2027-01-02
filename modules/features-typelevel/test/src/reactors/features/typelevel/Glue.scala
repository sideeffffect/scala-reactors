package reactors.features.typelevel

import cats.effect.IO
import cats.effect.testkit.TestControl
import cats.syntax.all.*
import cats.effect.unsafe.implicits.global
import reactors.*
import reactors.cli.Lfs
import reactors.features.{AllSteps, Driven, Family, FeatureRunner, Outside, VirtualRun}
import reactors.lf.LfParser
import reactors.typelevel.{LfMain, Runtime, Running, TcpTransport}

import java.util.Base64
import scala.concurrent.duration.{FiniteDuration, MILLISECONDS, NANOSECONDS}

/** The Typelevel family: cats-effect runtime, cats-parse parser, `lfs-typelevel`. */
object Typelevel extends Family:
  def name = "typelevel"
  given parser: LfParser = reactors.lf.typelevel.Parser
  def lfs: Lfs = reactors.cli.typelevel.Main.lfs
  def runtimePackage = "reactors.typelevel"

  def runSync(main: Reactor, cfg: RunConfig, bodyTime: BodyTime): RunResult =
    Runtime.start(main, cfg, bodyTime).use(_.join).unsafeRunSync()

  def startSync(main: Reactor, cfg: RunConfig, watch: (Tag, String, Any) => Unit)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult =
    Runtime
      .start(main, cfg, BodyTime.Real, watch)
      .use { run =>
        IO.blocking(
          drive((a, v) => run.schedule(a, v).unsafeRunSync(), () => run.stop.unsafeRunSync())
        ) *> run.join
      }
      .unsafeRunSync()

  /** `TestControl` seeds are Base64 of a decimal `Long`. */
  def runVirtual(
      main: Reactor,
      cfg: RunConfig,
      seed: Long,
      outside: Vector[Outside],
      cost: (String, Tag) => Duration
  ): VirtualRun =
    val prog = Runtime
      .start(main, cfg, BodyTime.Virtual(cost))
      .use { run =>
        outside.traverse_ {
          case Outside.Sleep(d)       => IO.sleep(FiniteDuration(d.toNanos, NANOSECONDS))
          case Outside.Schedule(a, v) => run.schedule(a.asInstanceOf[Action[Any]], v)
          case Outside.Stop           => run.stop
        } *> run.join
      }
      .flatMap(r => IO.realTime.map(t => VirtualRun(r, Duration.nanos(t.toNanos))))
    val s = Base64.getEncoder.encodeToString(seed.toString.getBytes)
    TestControl.executeEmbed(prog, seed = Some(s)).unsafeRunSync()

  def runFederation(
      main: Federation,
      cfg: RunConfig,
      transport: Transport,
      startDelay: Duration,
      bodyTime: BodyTime
  ): Vector[RunResult] =
    Runtime.federationResults(main, cfg, transport, startDelay, bodyTime).unsafeRunSync()

  def runFederationTcp(
      main: Federation,
      cfg: RunConfig,
      addresses: Map[Int, Host],
      wrap: Transport => Transport
  ): Vector[RunResult] =
    TcpTransport
      .resource(addresses, addresses.keySet)
      .use(t => Runtime.federationResults(main, cfg, wrap(t)))
      .unsafeRunSync()

  def runFederationRtiEnds(
      main: Federation,
      cfg: RunConfig,
      transport: Transport,
      addresses: Option[Map[Int, Host]],
      after: Duration,
      abort: Boolean
  ): Vector[RunResult] =
    def go(t: Transport): IO[Vector[RunResult]] =
      IO(Assembly.of(main)).flatMap { asm =>
        IO(Rti(asm, t, Duration.Zero, _ => ())).flatMap { rti =>
          def started: IO[Unit] = IO(rti.startTime).flatMap(
            _.fold(IO.sleep(FiniteDuration(1, MILLISECONDS)) >> started)(_ => IO.unit)
          )
          val end = started >> IO.sleep(FiniteDuration(after.toNanos, NANOSECONDS)) >>
            IO(if abort then rti.abort() else rti.close())
          end.background.surround(
            asm.federates.indices.toVector.parTraverse(i => Runtime.runFederate(asm, i, cfg, t))
          )
        }
      }
    addresses
      .fold(go(transport))(a => TcpTransport.resource(a, a.keySet).use(go))
      .unsafeRunSync()

  private def driven(run: Running): Driven =
    Driven((a, v) => run.schedule(a, v).unsafeRunSync(), () => run.stop.unsafeRunSync())

  def startRelease(main: Reactor, cfg: RunConfig)(inside: Driven => Unit): () => RunResult =
    val end = Runtime
      .start(main, cfg)
      .use(run => IO.blocking(inside(driven(run))).as(run.join))
      .unsafeRunSync()
    () => end.unsafeRunSync()

  def federateRelease(asm: Assembly, i: Int, cfg: RunConfig, transport: Transport)(
      inside: () => Unit
  ): () => RunResult =
    val started = Runtime
      .startFederate(asm, i, cfg, transport)
      .use(s => IO.blocking(inside()).as(s))
      .unsafeRunSync()
    () => started.flatMap(_.join).unsafeRunSync()

  def driveFederation(main: Federation, cfg: RunConfig, transport: Transport)(
      drive: Vector[Driven] => Unit
  ): Vector[RunResult] =
    val asm = Assembly.of(main)
    Runtime
      .rti(asm, transport, Duration.Zero)
      .use { end =>
        asm.federates.indices.toVector
          .traverse(i => Runtime.startFederate(asm, i, cfg, transport))
          .use { starts =>
            for
              runs <- starts.sequence
              _ <- IO.blocking(drive(runs.map(driven)))
              rs <- runs.traverse(_.join)
            yield rs
          } <* end.map(RtiEnd.check)
      }
      .unsafeRunSync()

  def rtiRelease(asm: Assembly, transport: Transport)(
      inside: (() => RtiEnd) => Unit
  ): () => RtiEnd =
    val end = Runtime
      .rti(asm, transport, Duration.Zero)
      .use(e => IO.blocking(inside(() => e.unsafeRunSync())).as(e))
      .unsafeRunSync()
    () => end.unsafeRunSync()

  def federationMain(main: Federation, cfg: RunConfig, args: Array[String]): Unit =
    LfMain.runFederation(main, cfg, args)

  def runFederationSync(main: Federation, cfg: RunConfig, bodyTime: BodyTime): RunResult =
    Runtime.runFederation(main, cfg, bodyTime = bodyTime).unsafeRunSync()

/** The glue class Cucumber instantiates: every step, on the Typelevel family. Experimental as
  * [[AllSteps]].
  */
@scala.annotation.experimental
class Glue extends AllSteps:
  def family: Family = Typelevel

class TypelevelFeaturesSuite extends FeatureRunner:
  def gluePackage = "reactors.features.typelevel"
