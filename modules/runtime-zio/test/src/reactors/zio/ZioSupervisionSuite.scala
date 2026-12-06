package reactors.zio

import reactors.*
import _root_.zio.blocks.async.*

class ZioSupervisionSuite extends SupervisionContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).block
