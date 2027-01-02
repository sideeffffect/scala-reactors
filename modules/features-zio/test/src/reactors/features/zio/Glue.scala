package reactors.features.zio

import _root_.zio.blocks.async.*
import reactors.*
import reactors.cli.Lfs
import reactors.features.{
  AllSteps,
  Driven,
  Family,
  FeatureRunner,
  Outside,
  VirtualClock,
  VirtualRun
}
import reactors.lf.LfParser
import reactors.zio.{LfMain, Runtime, Running, TcpTransport, given}

import java.util.concurrent.atomic.AtomicReference

/** The ZIO family: zio-blocks runtime, hand-written parser, `lfs-zio`. */
object Zio extends Family:
  def name = "zio"
  given parser: LfParser = reactors.lf.zio.Parser
  def lfs: Lfs = reactors.cli.zio.Main.lfs
  def runtimePackage = "reactors.zio"

  def runSync(main: Reactor, cfg: RunConfig, bodyTime: BodyTime): RunResult =
    Runtime.run(main, cfg, bodyTime)

  def startSync(main: Reactor, cfg: RunConfig, watch: (Tag, String, Any) => Unit)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult =
    Runtime.start(main, cfg, BodyTime.Real, watch).use { run =>
      drive((a, v) => run.schedule(a, v), () => run.stop())
      run.join.block
    }

  /** zio-blocks has no virtual time: the shared engine under [[VirtualClock]]. */
  def runVirtual(
      main: Reactor,
      cfg: RunConfig,
      seed: Long,
      outside: Vector[Outside],
      cost: (String, Tag) => Duration
  ): VirtualRun =
    VirtualClock.run(main, cfg, seed, outside, cost)

  def runFederation(
      main: Federation,
      cfg: RunConfig,
      transport: Transport,
      startDelay: Duration,
      bodyTime: BodyTime
  ): Vector[RunResult] =
    Runtime.federationResults(main, cfg, transport, startDelay, bodyTime)

  def runFederationTcp(
      main: Federation,
      cfg: RunConfig,
      addresses: Map[Int, Host],
      wrap: Transport => Transport
  ): Vector[RunResult] =
    TcpTransport.resource(addresses, addresses.keySet).use { t =>
      Runtime.federationResults(main, cfg, wrap(t))
    }

  def runFederationRtiEnds(
      main: Federation,
      cfg: RunConfig,
      transport: Transport,
      addresses: Option[Map[Int, Host]],
      after: Duration,
      abort: Boolean
  ): Vector[RunResult] =
    def go(t: Transport): Vector[RunResult] =
      val asm = Assembly.of(main)
      val rti = Rti(asm, t, Duration.Zero, _ => ())
      val ender = Thread.ofVirtual().start { () =>
        try
          while rti.startTime.isEmpty do Thread.sleep(1)
          Thread.sleep(after.toNanos / 1000000L)
          if abort then rti.abort() else rti.close()
        catch case _: InterruptedException => ()
      }
      try
        Runtime
          .inParallel(
            asm.federates.indices.toVector.map(i => () => Runtime.runFederate(asm, i, cfg, t))
          )
          .map(_.fold(throw _, identity))
      finally ender.interrupt()
    addresses.fold(go(transport))(a => TcpTransport.resource(a, a.keySet).use(go))

  private def driven(run: Running): Driven =
    Driven((a, v) => run.schedule(a, v), () => run.stop())

  // The handles leave their resource on purpose: the scenarios wait on them after the release.
  private final class Escaped[A]:
    private val ref = AtomicReference[Option[Async[A]]](None)
    def set(a: Async[A]): Unit = ref.set(Some(a))
    def get: Async[A] = ref.get.get

  def startRelease(main: Reactor, cfg: RunConfig)(inside: Driven => Unit): () => RunResult =
    val end = Escaped[RunResult]()
    Runtime.start(main, cfg).use { run =>
      end.set(run.join)
      inside(driven(run))
    }
    () => end.get.block

  def federateRelease(asm: Assembly, i: Int, cfg: RunConfig, transport: Transport)(
      inside: () => Unit
  ): () => RunResult =
    val started = Escaped[Running]()
    Runtime.startFederate(asm, i, cfg, transport).use { s =>
      started.set(s)
      inside()
    }
    () => started.get.block.join.block

  def driveFederation(main: Federation, cfg: RunConfig, transport: Transport)(
      drive: Vector[Driven] => Unit
  ): Vector[RunResult] =
    val asm = Assembly.of(main)
    def go(i: Int, runs: Vector[Async[Running]]): Vector[RunResult] =
      if i < asm.federates.size then
        Runtime.startFederate(asm, i, cfg, transport).use(r => go(i + 1, runs :+ r))
      else
        val rs = runs.map(_.block)
        drive(rs.map(driven))
        rs.map(_.join.block)
    Runtime.rti(asm, transport, Duration.Zero).use { end =>
      val rs = go(0, Vector.empty)
      RtiEnd.check(end.block)
      rs
    }

  def rtiRelease(asm: Assembly, transport: Transport)(
      inside: (() => RtiEnd) => Unit
  ): () => RtiEnd =
    val end = Escaped[RtiEnd]()
    Runtime.rti(asm, transport, Duration.Zero).use { e =>
      end.set(e)
      inside(() => end.get.block)
    }
    () => end.get.block

  def federationMain(main: Federation, cfg: RunConfig, args: Array[String]): Unit =
    LfMain.runFederation(main, cfg, args)

  def runFederationSync(main: Federation, cfg: RunConfig, bodyTime: BodyTime): RunResult =
    Runtime.runFederation(main, cfg, bodyTime = bodyTime)

/** The glue class Cucumber instantiates: every step, on the ZIO family. */
class Glue extends AllSteps:
  def family: Family = Zio

class ZioFeaturesSuite extends FeatureRunner:
  def gluePackage = "reactors.features.zio"
