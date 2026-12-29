package reactors.features.steps

import reactors.*
import reactors.features.Steps

import FederationSupport.*

/** Steps of the federations ported from the LF test suite ([[FedPorts]]), shared by features
  * 016-019.
  */
trait FedPortSteps extends FederationSteps:

  private var knobs = FedPorts.Knobs()

  private def port(name: String, c: String): Unit =
    val p = FedPorts.ports.getOrElse(name, throw AssertionError(s"no ported federation $name"))
    val coord = coordination(c)
    customFederation = Some(() => p.fed(coord, knobs))
    customTwin = p.twin
    customBodyTime = p.bodyTime
    fedCoordination = Some(coord)

  Given("""the federation {word} ported from LF, with {word} coordination""") {
    (name: String, c: String) => port(name, c)
  }

  Given("""the federation {word} with {word} coordination""") { (name: String, c: String) =>
    port(name, c)
  }

  Given("""its receiving federate has maxwait {duration}""") { (d: Duration) =>
    knobs = knobs.copy(maxwait = Some(d))
  }

  When("""the federation runs in memory in fast mode until it stops""") { () =>
    runFed(RunConfig(fast = true))
  }

  When("""the federation runs in memory in real time until it stops""") { () =>
    runFed(RunConfig())
  }

  Then("""federated port {string} has, at any tags, the values {string}""") {
    (port: String, exp: String) =>
      Steps.equal(
        fedMerged.valuesOf(port).map(_._2.toString).mkString(", "),
        exp,
        s"values of $port"
      )
  }

  Then("""federated port {string} has each value at a time after {duration}""") {
    (port: String, d: Duration) =>
      val vs = fedMerged.valuesOf(port)
      Steps.check(vs.nonEmpty, s"no value on $port")
      vs.foreach((t, v) => Steps.check(t.time > d.toNanos, s"$v at $t, not after $d"))
  }

  Then("""federated port {string} has the values 1, 2, 3 and so on, without gaps""") {
    (port: String) =>
      val vs = fedMerged.valuesOf(port).map(_._2)
      Steps.equal(vs, (1 to vs.size).toVector, s"values of $port")
  }

  Then("""the federation stops without a timeout, every federate at one tag""") { () =>
    val _ = fedMerged
    Steps.equal(
      fedResults.map(_.finalTag).distinct.size,
      1,
      s"final tags ${fedResults.map(_.finalTag)}"
    )
  }

  Then("""the federate with port {string} ends one microstep after its last value there""") {
    (port: String) =>
      val r = fedResults
        .find(_.valuesOf(port).nonEmpty)
        .getOrElse(throw AssertionError(s"no federate has a value on $port"))
      Steps.equal(r.finalTag, r.valuesOf(port).last._1.nextMicrostep, "final tag")
  }

  Then("""federated port {string} has the values of federated port {string}, at the same tags""") {
    (a: String, b: String) =>
      val r = fedMerged
      Steps.check(r.valuesOf(b).nonEmpty, s"no value on $b")
      Steps.equal(showValues(r.valuesOf(a)), showValues(r.valuesOf(b)), s"$a vs $b")
  }

  Then("""federated port {string} has no value""") { (port: String) =>
    Steps.equal(showValues(fedMerged.valuesOf(port)), "", s"values of $port")
  }

  Then("""every federate ends at \({duration}, {int})""") { (d: Duration, m: Int) =>
    val _ = fedMerged
    Steps.equal(
      fedResults.map(_.finalTag).distinct,
      Vector(Tag(d.toNanos, m.toLong)),
      "final tags of the federates"
    )
  }

  Then("""federated port {string} has the values {string} before the stop tag""") {
    (port: String, exp: String) =>
      val stop = requestedStopTag
      Steps.equal(
        showValues(fedMerged.valuesOf(port).filter((t, _) => Ordering[Tag].lt(t, stop))),
        showValues(parseValues(exp)),
        s"values of $port before $stop"
      )
  }

  Then("""federated reaction {string} runs before {string} at the tags {string}""") {
    (first: String, second: String, tags: String) =>
      val got = fedMerged.trace
        .filter(e => e.reaction == first || e.reaction == second)
        .groupBy(_.tag)
        .toVector
        .sortBy(_._1)
        .collect { case (t, es) if es.size == 2 => t -> es.map(_.reaction) }
      val want = tags.split(", ").toVector.map { d =>
        Tag(if d == "0" then 0L else Steps.duration(d).toNanos, 0) -> Vector(first, second)
      }
      Steps.equal(got, want, s"order of $first and $second")
  }

  Then("""federated port {string} has the values {string}""") { (port: String, exp: String) =>
    Steps.equal(
      showValues(fedMerged.valuesOf(port)),
      showValues(parseValues(exp)),
      s"values of $port"
    )
  }
