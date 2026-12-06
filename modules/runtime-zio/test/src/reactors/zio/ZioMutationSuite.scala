package reactors.zio

import reactors.*
import _root_.zio.blocks.async.*

class ZioMutationSuite extends MutationContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).block
