package reactors.zio

import reactors.*
import _root_.zio.blocks.async.*

class ZioContractSuite extends RuntimeContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).block

  def startSync(main: Reactor, cfg: RunConfig)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult =
    Runtime.start(main, cfg).use { run =>
      drive((a, v) => run.schedule(a, v), () => run.stop())
      run.join.block
    }
