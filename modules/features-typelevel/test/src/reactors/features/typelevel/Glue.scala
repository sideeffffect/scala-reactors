package reactors.features.typelevel

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import reactors.*
import reactors.cli.Lfs
import reactors.features.{AllSteps, Family, FeatureRunner}
import reactors.lf.LfParser
import reactors.typelevel.{Runtime, TcpTransport}

/** The Typelevel family: cats-effect runtime, cats-parse parser, `lfs-typelevel`. */
object Typelevel extends Family:
  def name = "typelevel"
  given parser: LfParser = reactors.lf.typelevel.Parser
  def lfs: Lfs = reactors.cli.typelevel.Main.lfs
  def runtimePackage = "reactors.typelevel"

  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).unsafeRunSync()

  def startSync(main: Reactor, cfg: RunConfig)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult =
    Runtime
      .start(main, cfg)
      .use { run =>
        IO.blocking(
          drive((a, v) => run.schedule(a, v).unsafeRunSync(), () => run.stop.unsafeRunSync())
        ) *> run.join
      }
      .unsafeRunSync()

  def runFederation(main: Federation, cfg: RunConfig, transport: Transport): Vector[RunResult] =
    Runtime.federationResults(main, cfg, transport).unsafeRunSync()

  def runFederationTcp(
      main: Federation,
      cfg: RunConfig,
      addresses: Map[Int, Host]
  ): Vector[RunResult] =
    TcpTransport
      .resource(addresses, addresses.keySet)
      .use(t => Runtime.federationResults(main, cfg, t))
      .unsafeRunSync()

  def runFederationSync(main: Federation, cfg: RunConfig): RunResult =
    Runtime.runFederation(main, cfg).unsafeRunSync()

/** The glue class Cucumber instantiates: every step, on the Typelevel family. */
class Glue extends AllSteps:
  def family: Family = Typelevel

class TypelevelFeaturesSuite extends FeatureRunner:
  def gluePackage = "reactors.features.typelevel"
