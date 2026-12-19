package reactors.features.steps

import reactors.*
import reactors.features.{Outside, Steps, VirtualRun, World}

/** Runs the program of a scenario under a virtual clock ([[reactors.features.Family.runVirtual]]):
  * physical time starts at 0 and moves only when every task waits. Steps of a feature add to
  * `outside` the script of the outside world; each step gets the instance of the main reactor.
  */
trait VirtualClockSteps extends World:

  /** The outside world, built from the main reactor of the run (as `program` gives it). */
  var outside: Vector[Any => Outside] = Vector.empty
  var virtualRun: Option[VirtualRun] = None

  /** Runs `program` under a virtual clock with `cfg` and `seed`; keeps the result or the error. */
  def runVirtualProgram(cfg: RunConfig, seed: Long = 0L): Unit =
    val user = program.getOrElse(sys.error("no program"))()
    val main = cap.Program.coreOf(user)
    try
      val r = family.runVirtual(main, cfg, seed, outside.map(_(user)))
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
