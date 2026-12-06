package reactors

import cats.effect.unsafe.implicits.global
import reactors.typelevel.{Runtime, TcpTransport}

class TypelevelInterplaySuite extends InterplayContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).unsafeRunSync()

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
