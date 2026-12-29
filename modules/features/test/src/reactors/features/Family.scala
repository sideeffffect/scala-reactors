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

  /** Runs `main` to the end and returns the result, or throws the run's error. `bodyTime`: the
    * execution time of the bodies (`BodyTime.Virtual`: a cost the driver waits after each body, in
    * real time; LF `@wcet`).
    */
  def runSync(main: Reactor, cfg: RunConfig, bodyTime: BodyTime = BodyTime.Real): RunResult

  /** Starts `main`, calls `drive(schedule, stop)` on this thread, then waits for the result.
    * `watch` sees each port write (relative tag, port fqn, value) when its level commits, on a
    * driver thread: a test driver follows the run there, not in a body. Not for programs with
    * mutations.
    */
  def startSync(main: Reactor, cfg: RunConfig, watch: (Tag, String, Any) => Unit)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult

  /** Runs `main` under a virtual clock that starts at 0 and moves only when every task waits.
    * `outside` runs beside the program; its sleeps follow the virtual clock. `seed` orders the
    * tasks that are ready at one instant. `cost`: the virtual time a reaction body takes, by fully
    * qualified reaction name and relative tag ([[BodyTime.Virtual]]). Typelevel: the runtime under
    * cats-effect `TestControl`; ZIO (no virtual time in zio-blocks): [[VirtualClock]] drives the
    * shared engine.
    */
  def runVirtual(
      main: Reactor,
      cfg: RunConfig,
      seed: Long = 0L,
      outside: Vector[Outside] = Vector.empty,
      cost: (String, Tag) => Duration = Family.noCost
  ): VirtualRun

  /** Runs every federate of `main` over `transport`; one result per federate. The RTI fixes the
    * start time `startDelay` after the last hello (reactor-c `DELAY_START`). `bodyTime` as in
    * [[runSync]].
    */
  def runFederation(
      main: Federation,
      cfg: RunConfig,
      transport: Transport,
      startDelay: Duration = Duration.Zero,
      bodyTime: BodyTime = BodyTime.Real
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
  def runFederationSync(
      main: Federation,
      cfg: RunConfig,
      bodyTime: BodyTime = BodyTime.Real
  ): RunResult

object Family:
  /** Bodies take no virtual time. */
  val noCost: (String, Tag) => Duration = (_, _) => Duration.Zero
