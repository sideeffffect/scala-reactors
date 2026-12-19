package literature

import language.experimental.captureChecking

import _root_.zio.blocks.async.*
import reactors.{Duration, RunConfig, RunResult, sec}
import reactors.cap.{Federation, Program, Reactor}
import reactors.zio.{Running, Runtime, given}

/** How the examples run a program on the zio-blocks runtime. */
object Run:

  /** Fast mode: logical time does not wait for physical time. Deterministic. */
  def fast(main: Reactor, timeout: Duration, workers: Int = 1): RunResult =
    Runtime
      .run(Program.coreOf(main), RunConfig(fast = true, timeout = Some(timeout), workers = workers))
      .block

  /** Real time: logical time waits for physical time, as on a device. */
  def realTime(main: Reactor, timeout: Duration, workers: Int = 1): RunResult =
    Runtime.run(Program.coreOf(main), RunConfig(timeout = Some(timeout), workers = workers)).block

  /** Real time, with `drive` feeding physical actions from outside while the program runs.
    * `keepalive`: an empty event queue does not end the program, a physical action may still come.
    * `seed` seeds [[reactors.Rng]].
    */
  def interactive(main: Reactor, timeout: Duration, seed: Long = 0L)(
      drive: Running => Unit
  ): RunResult =
    Runtime
      .start(
        Program.coreOf(main),
        RunConfig(timeout = Some(timeout), keepalive = true, seed = seed)
      )
      .use { run =>
        drive(run)
        run.join.block
      }

  /** Real time, every federate of `main` and its RTI in this JVM, connected in memory. The start
    * tag is 1 s after the last federate is ready, as reactor-c's `DELAY_START`: without it the
    * first tag is late in physical time (startup and JIT), and deadlines at it are missed.
    */
  def federation(main: Federation, timeout: Duration): RunResult =
    Runtime
      .runFederation(
        Program.coreOf(main).asInstanceOf[reactors.Federation],
        RunConfig(timeout = Some(timeout)),
        startDelay = 1.sec
      )
      .block

  /** Prints the trace, one executed reaction per line. */
  def print(r: RunResult): Unit =
    r.trace.foreach(println)
    println(s"final tag: ${r.finalTag}")
