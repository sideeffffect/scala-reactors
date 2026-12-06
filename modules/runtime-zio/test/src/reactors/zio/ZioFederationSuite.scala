package reactors.zio

import reactors.*
import _root_.zio.blocks.async.*

class ZioFederationSuite extends FederationContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).block

  def runFederation(main: Federation, cfg: RunConfig, transport: Transport): Vector[RunResult] =
    Runtime.federationResults(main, cfg, transport).block
