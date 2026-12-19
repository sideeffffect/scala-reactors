package reactors.features

import reactors.*
import reactors.cli.Lfs
import reactors.lf.LfParser

/** One library family: its runtime, LF parser and `lfs` tool. The steps run every scenario through
  * this seam, so each scenario runs once per family.
  */
trait Family:
  def name: String

  /** The LF parser of the family. */
  given parser: LfParser

  /** The `lfs` tool of the family. */
  def lfs: Lfs

  /** The package of the family's runtime (`reactors.typelevel`, `reactors.zio`). */
  def runtimePackage: String

  /** Runs `main` to the end and returns the result, or throws the run's error. */
  def runSync(main: Reactor, cfg: RunConfig): RunResult

  /** Starts `main`, calls `drive(schedule, stop)` on this thread, then waits for the result. */
  def startSync(main: Reactor, cfg: RunConfig)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult

  /** Runs `main` under a virtual clock that starts at 0 and moves only when every task waits.
    * `outside` runs beside the program; its sleeps follow the virtual clock. `seed` orders the
    * tasks that are ready at one instant. Typelevel: the runtime under cats-effect `TestControl`;
    * ZIO (no virtual time in zio-blocks): [[VirtualClock]] drives the shared engine.
    */
  def runVirtual(
      main: Reactor,
      cfg: RunConfig,
      seed: Long = 0L,
      outside: Vector[Outside] = Vector.empty
  ): VirtualRun

  /** Runs every federate of `main` over `transport`; one result per federate. The RTI fixes the
    * start time `startDelay` after the last hello (reactor-c `DELAY_START`).
    */
  def runFederation(
      main: Federation,
      cfg: RunConfig,
      transport: Transport,
      startDelay: Duration = Duration.Zero
  ): Vector[RunResult]

  /** Runs every federate of `main` over TCP on `addresses` (seen through `wrap`); one result per
    * federate.
    */
  def runFederationTcp(
      main: Federation,
      cfg: RunConfig,
      addresses: Map[Int, Host],
      wrap: Transport => Transport = identity
  ): Vector[RunResult]

  /** Runs every federate of `main` over `transport` (TCP on `addresses` when given) with an RTI
    * that, `after` it has sent the start time, ends early: `abort` (sends `Failed`, then closes) or
    * only closes its connections. One result per federate; the RTI's end is not awaited.
    */
  def runFederationRtiEnds(
      main: Federation,
      cfg: RunConfig,
      transport: Transport,
      addresses: Option[Map[Int, Host]],
      after: Duration,
      abort: Boolean
  ): Vector[RunResult]

  /** Runs `main` in memory and merges the federates' results, as a generated `main` does. */
  def runFederationSync(main: Federation, cfg: RunConfig): RunResult

  // The same for programs of the capability DSL (`reactors.cap`).
  private def core(r: cap.Reactor): Reactor = cap.Program.coreOf(r)
  private def coreFed(f: cap.Federation): Federation = core(f).asInstanceOf[Federation]

  def runSync(main: cap.Reactor, cfg: RunConfig): RunResult = runSync(core(main), cfg)
  def startSync(main: cap.Reactor, cfg: RunConfig)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult = startSync(core(main), cfg)(drive)
  def runVirtual(
      main: cap.Reactor,
      cfg: RunConfig,
      seed: Long,
      outside: Vector[Outside]
  ): VirtualRun =
    runVirtual(core(main), cfg, seed, outside)
  def runVirtual(main: cap.Reactor, cfg: RunConfig): VirtualRun = runVirtual(core(main), cfg)
  def runVirtual(main: cap.Reactor, cfg: RunConfig, seed: Long): VirtualRun =
    runVirtual(core(main), cfg, seed)
  def runFederation(main: cap.Federation, cfg: RunConfig, transport: Transport): Vector[RunResult] =
    runFederation(coreFed(main), cfg, transport)
  def runFederation(
      main: cap.Federation,
      cfg: RunConfig,
      transport: Transport,
      startDelay: Duration
  ): Vector[RunResult] = runFederation(coreFed(main), cfg, transport, startDelay)
  def runFederationTcp(
      main: cap.Federation,
      cfg: RunConfig,
      addresses: Map[Int, Host]
  ): Vector[RunResult] =
    runFederationTcp(coreFed(main), cfg, addresses)
  def runFederationTcp(
      main: cap.Federation,
      cfg: RunConfig,
      addresses: Map[Int, Host],
      wrap: Transport => Transport
  ): Vector[RunResult] = runFederationTcp(coreFed(main), cfg, addresses, wrap)
  def runFederationRtiEnds(
      main: cap.Federation,
      cfg: RunConfig,
      transport: Transport,
      addresses: Option[Map[Int, Host]],
      after: Duration,
      abort: Boolean
  ): Vector[RunResult] =
    runFederationRtiEnds(coreFed(main), cfg, transport, addresses, after, abort)
  def runFederationSync(main: cap.Federation, cfg: RunConfig): RunResult =
    runFederationSync(coreFed(main), cfg)
