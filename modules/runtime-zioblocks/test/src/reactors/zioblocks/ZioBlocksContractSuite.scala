package reactors.zioblocks

import reactors.*
import zio.blocks.async.*

class ZioBlocksContractSuite extends RuntimeContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).block

  def startSync(main: Reactor, cfg: RunConfig)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult =
    Runtime.start(main, cfg).use { run =>
      drive((a, v) => run.schedule(a, v), () => run.stop())
      run.join.block
    }
