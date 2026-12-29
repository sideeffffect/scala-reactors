package reactors.features.zio

import _root_.zio.blocks.async.*
import reactors.*
import reactors.cli.Lfs
import reactors.features.{AllSteps, Family, FeatureRunner, Outside, VirtualClock, VirtualRun}
import reactors.lf.LfParser
import reactors.zio.{Runtime, TcpTransport, given}

/** The ZIO family: zio-blocks runtime, hand-written parser, `lfs-zio`. */
object Zio extends Family:
  def name = "zio"
  given parser: LfParser = reactors.lf.zio.Parser
  def lfs: Lfs = reactors.cli.zio.Main.lfs
  def runtimePackage = "reactors.zio"

  def runSync(main: Reactor, cfg: RunConfig, bodyTime: BodyTime): RunResult =
    Runtime.run(main, cfg, bodyTime).block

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
    Runtime.federationResults(main, cfg, transport, startDelay, bodyTime).block

  def runFederationTcp(
      main: Federation,
      cfg: RunConfig,
      addresses: Map[Int, Host],
      wrap: Transport => Transport
  ): Vector[RunResult] =
    TcpTransport.resource(addresses, addresses.keySet).use { t =>
      Runtime.federationResults(main, cfg, wrap(t)).block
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
      val rti = Rti(asm, t, Duration.Zero, () => ())
      val ender = Thread.ofVirtual().start { () =>
        try
          while rti.startTime.isEmpty do Thread.sleep(1)
          Thread.sleep(after.toNanos / 1000000L)
          if abort then rti.abort() else rti.close()
        catch case _: InterruptedException => ()
      }
      try
        val feds =
          asm.federates.indices.toVector.map(i => Runtime.runFederate(asm, i, cfg, t).start)
        Async.collectAll(feds).block.toVector
      finally ender.interrupt()
    addresses.fold(go(transport))(a => TcpTransport.resource(a, a.keySet).use(go))

  def runFederationSync(main: Federation, cfg: RunConfig, bodyTime: BodyTime): RunResult =
    Runtime.runFederation(main, cfg, bodyTime = bodyTime).block

/** The glue class Cucumber instantiates: every step, on the ZIO family. */
class Glue extends AllSteps:
  def family: Family = Zio

class ZioFeaturesSuite extends FeatureRunner:
  def gluePackage = "reactors.features.zio"
