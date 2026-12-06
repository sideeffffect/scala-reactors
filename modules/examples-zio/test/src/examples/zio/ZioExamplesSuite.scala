package examples.zio

import _root_.zio.blocks.async.*
import reactors.*
import reactors.lf.LfParser

class ZioExamplesSuite extends examples.ExamplesContract:
  given parser: LfParser = reactors.lf.zio.Parser

  def runSync(main: Reactor, cfg: RunConfig): RunResult =
    reactors.zio.Runtime.run(main, cfg).block

  def runFederationSync(main: Federation, cfg: RunConfig): RunResult =
    reactors.zio.Runtime.runFederation(main, cfg).block
