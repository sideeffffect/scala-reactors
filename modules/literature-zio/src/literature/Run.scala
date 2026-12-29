package literature

import _root_.zio.blocks.async.*
import reactors.*
import reactors.zio.{Running, Runtime, given}

/** How the examples run a program on the zio-blocks runtime. `bodyTime`: the execution time of the
  * reaction bodies, a property of the platform, not code in the bodies (the LF sources model it
  * with `lf_sleep`). See [[Run.costs]].
  */
object Run:

  /** Fast mode: logical time does not wait for physical time. Deterministic. */
  def fast(
      main: Reactor,
      timeout: Duration,
      workers: Int = 1,
      bodyTime: BodyTime = BodyTime.Real
  ): RunResult =
    Runtime
      .run(main, RunConfig(fast = true, timeout = Some(timeout), workers = workers), bodyTime)
      .block

  /** Real time: logical time waits for physical time, as on a device. */
  def realTime(
      main: Reactor,
      timeout: Duration,
      workers: Int = 1,
      bodyTime: BodyTime = BodyTime.Real
  ): RunResult =
    Runtime.run(main, RunConfig(timeout = Some(timeout), workers = workers), bodyTime).block

  /** Real time, with `drive` feeding physical actions from outside while the program runs.
    * `keepalive`: an empty event queue does not end the program, a physical action may still come.
    * `watch` sees each port write when it commits: the driver's console output.
    */
  def interactive(main: Reactor, timeout: Duration, watch: Runtime.Watch = (_, _, _) => ())(
      drive: Running => Unit
  ): RunResult =
    val cfg = RunConfig(timeout = Some(timeout), keepalive = true)
    Runtime.start(main, cfg, BodyTime.Real, watch).use { run =>
      drive(run)
      run.join.block
    }

  /** Real time, every federate of `main` and its RTI in this JVM, connected in memory. The start
    * tag is 1 s after the last federate is ready, as reactor-c's `DELAY_START`: without it the
    * first tag is late in physical time (startup and JIT), and deadlines at it are missed.
    */
  def federation(
      main: Federation,
      timeout: Duration,
      bodyTime: BodyTime = BodyTime.Real
  ): RunResult =
    Runtime
      .runFederation(
        main,
        RunConfig(timeout = Some(timeout)),
        startDelay = 1.sec,
        bodyTime = bodyTime
      )
      .block

  /** Each listed reaction (fully qualified name) takes its duration of physical time after its
    * body, at every tag; the others take none.
    */
  def costs(byReaction: (String, Duration)*): BodyTime =
    val m = byReaction.toMap
    BodyTime.Virtual((fqn, _) => m.getOrElse(fqn, Duration.Zero))

  /** Prints the trace, one executed reaction per line. */
  def print(r: RunResult): Unit =
    r.trace.foreach(println)
    println(s"final tag: ${r.finalTag}")
