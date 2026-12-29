package reactors.features.steps

import reactors.*
import reactors.features.{Family, Outside, Steps, VirtualRun, World}

/** Runs the program of a scenario under a virtual clock ([[reactors.features.Family.runVirtual]]):
  * physical time starts at 0 and moves only when every task waits. Steps of a feature add to
  * `outside` the script of the outside world; each step gets the instance of the main reactor.
  * `bodyCost` gives the reaction bodies their virtual run time.
  */
trait VirtualClockSteps extends World:

  /** The outside world, built from the main reactor of the run. */
  var outside: Vector[Reactor => Outside] = Vector.empty
  var virtualRun: Option[VirtualRun] = None

  /** The virtual time each reaction body takes, by reaction fqn and relative tag. */
  var bodyCost: (String, Tag) => Duration = Family.noCost

  /** Runs `program` under a virtual clock with `cfg` and `seed`; keeps the result or the error. */
  def runVirtualProgram(cfg: RunConfig, seed: Long = 0L): Unit =
    val main = program.getOrElse(sys.error("no program: a Given step must build one"))()
    try
      val r = family.runVirtual(main, cfg, seed, outside.map(_(main)), cost = bodyCost)
      virtualRun = Some(r)
      result = Some(r.result)
    catch case e: Exception => failure = Some(e)

  When("""the program runs under a virtual clock in real time with timeout {duration}""") {
    (d: Duration) => runVirtualProgram(RunConfig(timeout = Some(d)))
  }

  When(
    """the program runs under a virtual clock in real time with keepalive and timeout {duration}"""
  ) { (d: Duration) =>
    runVirtualProgram(RunConfig(keepalive = true, timeout = Some(d)))
  }

  When("""the program runs under a virtual clock in fast mode with timeout {duration}""") {
    (d: Duration) => runVirtualProgram(RunConfig(fast = true, timeout = Some(d)))
  }

  Then("""the virtual clock shows {duration} at the end of the run""") { (d: Duration) =>
    val r = virtualRun.getOrElse(sys.error(s"no virtual run: ${failure.getOrElse("not run")}"))
    Steps.equal(r.end, d, "virtual physical time at the end")
  }
