package reactors

import cats.effect.unsafe.implicits.global
import reactors.typelevel.Runtime

class TypelevelFederationSuite extends FederationContract:
  def runSync(main: Reactor, cfg: RunConfig): RunResult = Runtime.run(main, cfg).unsafeRunSync()

  def runFederation(main: Federation, cfg: RunConfig, transport: Transport): Vector[RunResult] =
    Runtime.federationResults(main, cfg, transport).unsafeRunSync()
