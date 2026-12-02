package reactors

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import reactors.typelevel.Runtime

class TypelevelContractSuite extends RuntimeContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).unsafeRunSync()

  def startSync(main: Reactor, cfg: RunConfig)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult =
    Runtime
      .start(main, cfg)
      .use { run =>
        IO.blocking(
          drive((a, v) => run.schedule(a, v).unsafeRunSync(), () => run.stop.unsafeRunSync())
        )
          *> run.join
      }
      .unsafeRunSync()
