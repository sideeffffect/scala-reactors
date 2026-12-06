package reactors

import cats.effect.unsafe.implicits.global
import reactors.typelevel.Runtime

class TypelevelMutationSuite extends MutationContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).unsafeRunSync()
