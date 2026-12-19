package reactors.features.steps

import reactors.*
import reactors.cap.{Federation, Reactor}
import reactors.features.steps.FedPortsPrograms.*

/** Federations ported from the LF test suite (`test/C/src/federated`, the oracle). Each port has
  * the same reactors as the LF test, at the same tags; the LF checks become scenario steps.
  */
object FedPorts:

  /** Knobs of a port: the `@maxwait` of its receiving federate (None: forever). */
  final case class Knobs(maxwait: Option[Duration] = None)

  /** A ported federation and the same reactors without federates (None: no twin). */
  final case class Port(fed: (Coordination, Knobs) => Federation, twin: Option[() => Reactor])

  private def plain(f: Coordination => Federation, twin: () => Reactor): Port =
    Port((c, _) => f(c), Some(twin))

  // DistributedStop.lf, DistributedStopDecentralized.lf

  // DistributedStopZero.lf, DistributedStopZeroDecentralized.lf

  // lib/LoopedActionSender.lf, DistributedLoopedAction.lf: 10 values in superdense time, then a
  // break (400 ms upstream, 40 ms here).

  // DistributedLoopedActionDecentralized.lf: the outer reaction's tardy handler handles a tardy
  // message and forwards the value; the inner reaction runs its body, not its tardy handler.

  // DecentralizedMicrosteps.lf: a zero-delay cycle Gather -> 4 x Pi -> Gather that advances one
  // microstep per round; Gather requests stop after 5 rounds.

  // A tardy message for (10 ms, 0) that arrives while the receiver is at (10 ms, 1): the tags
  // differ only in the microstep (reactor-c compares whole tags, `lf_tag_compare`).

  // LoopDistributedCentralizedPrecedence.lf: a zero-delay cycle left <-> right; reaction(in) must
  // run before the second reaction(t) at every tag (period 1 s upstream, 10 ms here).

  // Tardy handlers at two levels (reactor-c `_lf_worker_handle_STP_violation_for_reaction`,
  // `schedule_output_reactions`): a one-shot message for (10 ms, 0) that comes 50 ms late to a
  // federate with maxwait 0 is tardy there; the outer reaction forwards it to an inner reactor.

  // Physical links (LF `~>`).

  // For the RTI fed by hand: src -> m, and m <-> d without delays (a zero-delay cycle with an
  // upstream outside it).

  val ports: Map[String, Port] = Map(
    "DistributedStop" -> plain(DistributedStop(_), () => DistributedStopTwin()),
    "DistributedStopZero" -> plain(DistributedStopZero(_), () => DistributedStopZeroTwin()),
    "DistributedLoopedAction" ->
      Port(DistributedLoopedAction(_, _), Some(() => DistributedLoopedActionTwin())),
    "DistributedLoopedActionDecentralized" -> Port(
      DistributedLoopedActionDecentralized(_, _),
      Some(() => DistributedLoopedActionDecentralizedTwin())
    ),
    "DecentralizedMicrosteps" ->
      Port(DecentralizedMicrosteps(_, _), Some(() => DecentralizedMicrostepsTwin())),
    "BusyMicrosteps" -> Port(BusyMicrosteps(_, _), None),
    "PhysicalActionToOutput" -> Port((c, _) => PhysicalNet(c, toOutput = true), None),
    "PhysicalActionWithoutOutput" -> Port((c, _) => PhysicalNet(c, toOutput = false), None),
    "WatchdogNet" -> Port((c, _) => WatchdogNet(c), None),
    "IdlePhysicalSender" -> Port((c, _) => IdlePhysicalTicking(c), None),
    "IdlePhysicalSenderQuietReceiver" -> Port((c, _) => IdlePhysicalQuiet(c), None),
    "DeadlinePriorityFederation" ->
      plain(DeadlinePriorityFederation(_), () => DeadlinePriorityFederationTwin()),
    "SlowAtRequestedStop" ->
      plain(SlowStop(_, 1L, stop = true), () => SlowStopTwin(1L, stop = true)),
    "SlowAtTimeout" -> plain(SlowStop(_, 0L, stop = false), () => SlowStopTwin(0L, stop = false)),
    "DecentralizedLagging" ->
      plain(DecentralizedLagging(_), () => DecentralizedLaggingTwin()),
    "MultipleSTP" -> Port((c, _) => MultipleSTP(c), None),
    "STPParameter" -> Port((c, _) => STPParameter(c), None),
    "DecentralizedP2PSTPViolation" -> Port((c, _) => DecentralizedP2PSTPViolation(c), None),
    "StpViolation" -> Port((c, _) => StpViolation(c), None),
    "StopAtShutdown" -> plain(StopAtShutdown(_), () => StopAtShutdownTwin()),
    "PingPongDistributed" -> plain(PingPongDistributed(_), () => PingPongDistributedTwin()),
    "DisconnectedInput" -> Port(DisconnectedInput(_, _), Some(() => DisconnectedInputTwin())),
    "OuterHandlesTardy" -> Port(TwoLevelTardy(_, _, handler = true), None),
    "OuterWithoutTardyHandler" -> Port(TwoLevelTardy(_, _, handler = false), None),
    "DistributedCountPhysical" -> Port((c, _) => DistributedCountPhysical(c), None),
    "DistributedCountPhysicalAfterDelay" ->
      Port((c, _) => DistributedCountPhysicalAfterDelay(c), None),
    "PingPongDistributedPhysical" -> Port((c, _) => PingPongDistributedPhysical(c), None),
    "LateSender" -> Port((c, _) => LateSender(c), None),
    "DecentralizedP2PUnbalancedTimeoutPhysical" ->
      Port((c, _) => DecentralizedP2PUnbalancedTimeoutPhysical(c), None),
    "DistributedLoopedPhysicalAction" ->
      Port((c, _) => DistributedLoopedPhysicalAction(c), None),
    "LoopDistributedCentralizedPrecedence" -> plain(
      LoopDistributedCentralizedPrecedence(_),
      () => LoopDistributedCentralizedPrecedenceTwin()
    )
  )
