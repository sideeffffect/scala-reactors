package reactors

import munit.ScalaCheckSuite

/** Behaviour every runtime module must have. Each runtime's tests extend it with a blocking
  * `runSync`. Cross-runtime trace equality on the LF conformance programs is in `crosscheck`.
  */
abstract class RuntimeContract extends ScalaCheckSuite:

  /** Runs `main` to the end and returns the result, or throws the run's error. */
  def runSync(main: Reactor, cfg: RunConfig): RunResult

  /** Starts `main`, calls `drive(schedule, stop)` on this thread, then waits for the result. */
  def startSync(main: Reactor, cfg: RunConfig)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult

  override def scalaCheckTestParameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(100).withMaxSize(8)


