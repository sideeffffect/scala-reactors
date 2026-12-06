package reactors.features.steps

import reactors.*
import reactors.features.Steps

import FederationSupport.*

/** Steps of the federations ported from the LF test suite ([[FedPorts]]), shared by features
  * 016-019.
  */
trait FedPortSteps extends FederationSteps:

  Given("""the federation {word} ported from LF, with {word} coordination""") {
    (name: String, c: String) =>
      val p = FedPorts.ports.getOrElse(name, throw AssertionError(s"no ported federation $name"))
      val coord = coordination(c)
      customFederation = Some(() => p.fed(coord))
      customTwin = p.twin
      fedCoordination = Some(coord)
  }

  When("""the federation runs in memory in fast mode until it stops""") { () =>
    runFed(RunConfig(fast = true))
  }

  When("""the federation runs in memory in real time until it stops""") { () =>
    runFed(RunConfig())
  }

  Then("""every federate ends at \({duration}, {int})""") { (d: Duration, m: Int) =>
    val _ = fedMerged
    Steps.equal(
      fedResults.map(_.finalTag).distinct,
      Vector(Tag(d.toNanos, m.toLong)),
      "final tags of the federates"
    )
  }

  Then("""federated port {string} has the values {string}""") { (port: String, exp: String) =>
    Steps.equal(
      showValues(fedMerged.valuesOf(port)),
      showValues(parseValues(exp)),
      s"values of $port"
    )
  }
