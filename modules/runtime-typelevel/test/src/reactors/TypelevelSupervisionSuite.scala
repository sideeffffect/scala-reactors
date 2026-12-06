package reactors

import cats.effect.unsafe.implicits.global
import reactors.typelevel.Runtime

class TypelevelSupervisionSuite extends SupervisionContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).unsafeRunSync()
