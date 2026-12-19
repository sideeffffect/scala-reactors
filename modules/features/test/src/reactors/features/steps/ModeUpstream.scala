package reactors.features.steps

import reactors.*
import reactors.features.steps.ModeUpstreamPrograms.*

/** Programs ported from the LF test suite (`test/C/src/modal_models`, `concurrent`). Names follow
  * the LF files; the trace checks of `TraceTesting` become port values in the scenarios.
  */
object ModeUpstream:

  /** The programs by LF file name, with the run configuration of the LF target. */
  val programs: Map[String, (() => Any, RunConfig)] =
    def fast(d: Duration, keepalive: Boolean = false) =
      RunConfig(fast = true, timeout = Some(d), keepalive = keepalive)
    Map(
      "MultipleOutputFeeder_2Connections" -> (() => FeederMain(viaReaction = false), fast(2000.ms)),
      "MultipleOutputFeeder_ReactionConnections" -> (
        () => FeederMain(viaReaction = true),
        fast(2000.ms)
      ),
      "ModalStartupShutdown" -> (() => StartupShutdownMain(), fast(3000.ms)),
      "ModalAfter" -> (() => AfterMain(), fast(4000.ms)),
      "ModalCycleBreaker" -> (() => CycleBreakerMain(), fast(1000.ms)),
      "ModalMultiport" -> (() => MultiportMain(2, 1), fast(1.ms)),
      "ModalMultiportBank" -> (() => MultiportMain(4, 2), fast(1.ms)),
      "BanksModalStateReset" -> (() => BanksStateResetMain(), fast(4000.ms)),
      "ModesWithWatchdog" -> (() => WatchdogMain(), fast(1000.ms, keepalive = true))
    )
