package examples.typelevel

import cats.effect.unsafe.implicits.global
import reactors.*
import reactors.lf.LfParser

class TypelevelExamplesSuite extends examples.ExamplesContract:
  given parser: LfParser = reactors.lf.typelevel.Parser

  def runSync(main: Reactor, cfg: RunConfig): RunResult =
    reactors.typelevel.Runtime.run(main, cfg).unsafeRunSync()

  def runFederationSync(main: Federation, cfg: RunConfig): RunResult =
    reactors.typelevel.Runtime.runFederation(main, cfg).unsafeRunSync()
