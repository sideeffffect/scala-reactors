package reactors.zio

import reactors.*
import _root_.zio.blocks.async.*

class ZioInterplaySuite extends InterplayContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).block

  def runFederation(main: Federation, cfg: RunConfig, transport: Transport): Vector[RunResult] =
    Runtime.federationResults(main, cfg, transport).block

  def runFederationTcp(
      main: Federation,
      cfg: RunConfig,
      addresses: Map[Int, Host]
  ): Vector[RunResult] =
    TcpTransport.resource(addresses, addresses.keySet).use { t =>
      Runtime.federationResults(main, cfg, t).block
    }
