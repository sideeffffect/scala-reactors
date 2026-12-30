package reactors.features.steps

import reactors.*

/** Federations ported from the LF test suite (`test/C/src/federated`, the oracle). Each port has
  * the same reactors as the LF test, at the same tags; the LF checks become scenario steps.
  */
object FedPorts:
  export FedPortReactors.*

  /** A ported federation and the same reactors without federates (None: no twin). */
  /** A ported federation, its program without federates, and the execution time of its bodies (a
    * cost of the platform: a pure body cannot sleep).
    */
  final case class Port(
      fed: (Coordination, Knobs) => Federation,
      twin: Option[() => Reactor],
      bodyTime: BodyTime = BodyTime.Real
  )

  private def plain(
      f: Coordination => Federation,
      twin: () => Reactor,
      bodyTime: BodyTime = BodyTime.Real
  ): Port =
    Port((c, _) => f(c), Some(twin), bodyTime)

  /** Body time where the element with fqn suffix `suffix` takes `d` at the tags `when` accepts. */
  private def costOf(suffix: String, d: Duration, when: Tag => Boolean = _ => true): BodyTime =
    BodyTime.Virtual((f, t) => if f.endsWith(suffix) && when(t) then d else Duration.Zero)

  // DistributedStop.lf, DistributedStopDecentralized.lf

  /** `sender.send` of [[SlowStopSender]] takes 50 ms at (1 us, `slowAt`). */
  def slowSend(slowAt: Long): BodyTime =
    costOf(".sender.send", 50.ms, _ == Tag(1.us.toNanos, slowAt))

  // DistributedStopZero.lf, DistributedStopZeroDecentralized.lf

  // lib/LoopedActionSender.lf, DistributedLoopedAction.lf: 10 values in superdense time, then a
  // break (400 ms upstream, 40 ms here).

  // DistributedLoopedActionDecentralized.lf: the outer reaction's tardy handler handles a tardy
  // message and forwards the value; the inner reaction runs its body, not its tardy handler.

  // DecentralizedMicrosteps.lf: a zero-delay cycle Gather -> 4 x Pi -> Gather that advances one
  // microstep per round; Gather requests stop after 5 rounds.

  // A tardy message for (10 ms, 0) that arrives while the receiver is at (10 ms, 1): the tags
  // differ only in the microstep (reactor-c compares whole tags, `lf_tag_compare`).

  /** `sink.work` of [[BusySink]] takes 100 ms. */
  val busyWork: BodyTime = costOf(".sink.work", 100.ms)

  // LoopDistributedCentralizedPrecedence.lf: a zero-delay cycle left <-> right; reaction(in) must
  // run before the second reaction(t) at every tag (period 1 s upstream, 10 ms here).

  // Tardy handlers at two levels (reactor-c `_lf_worker_handle_STP_violation_for_reaction`,
  // `schedule_output_reactions`): a one-shot message for (10 ms, 0) that comes 50 ms late to a
  // federate with maxwait 0 is tardy there; the outer reaction forwards it to an inner reactor.

  // Physical links (LF `~>`).

  /** A source that starts a daemon thread; from the start time on (where the startup reaction of
    * the LF test starts its thread), the thread runs `body` with the action's handle.
    */
  private def threadSource[T](body: PhysicalHandle[T] => Unit): Source[T] =
    Source.callback { h =>
      val th = Thread(() =>
        try
          val wait = h.startTime - Engine.wallNanos()
          if wait > 0 then Thread.sleep(wait / 1000000L, (wait % 1000000L).toInt)
          body(h)
        catch case _: InterruptedException => ()
      )
      th.setDaemon(true)
      th.start()
      () => th.interrupt()
    }

  /** The physical action of [[LateSource]]: 7, 50 ms after the start. */
  val lateFeed: Source[Int] = threadSource { h =>
    Thread.sleep(50)
    h.schedule(7)
  }

  /** The physical action of [[R]]: 0 to 9, one every 10 ms. */
  val tenFeed: Source[Int] = threadSource { h =>
    for i <- 0 until 10 do
      Thread.sleep(10)
      h.schedule(i)
  }

  /** `d.forward` of [[Delay]] takes 20 ms. */
  val delayCost: BodyTime = costOf(".d.forward", 20.ms)

  // For the RTI fed by hand: src -> m, and m <-> d without delays (a zero-delay cycle with an
  // upstream outside it).

  /** The handler of `w.wd` of [[SlowWatchdog]] takes 8 ms. */
  val slowHandler: BodyTime = costOf(".w.wd", 8.ms)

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
    "BusyMicrosteps" -> Port(BusyMicrosteps(_, _), None, busyWork),
    "PhysicalActionToOutput" -> Port((c, _) => PhysicalNet(c, toOutput = true), None),
    "PhysicalActionWithoutOutput" -> Port((c, _) => PhysicalNet(c, toOutput = false), None),
    "WatchdogNet" -> Port((c, _) => WatchdogNet(c), None, slowHandler),
    "IdlePhysicalSender" -> Port((c, _) => IdlePhysicalTicking(c), None),
    "IdlePhysicalSenderQuietReceiver" -> Port((c, _) => IdlePhysicalQuiet(c), None),
    "DeadlinePriorityFederation" ->
      plain(DeadlinePriorityFederation(_), () => DeadlinePriorityFederationTwin()),
    "SlowAtRequestedStop" ->
      plain(SlowStop(_, stop = true), () => SlowStopTwin(stop = true), slowSend(1L)),
    "SlowAtTimeout" ->
      plain(SlowStop(_, stop = false), () => SlowStopTwin(stop = false), slowSend(0L)),
    "DecentralizedLagging" ->
      plain(DecentralizedLagging(_), () => DecentralizedLaggingTwin()),
    "MultipleSTP" -> Port((c, _) => MultipleSTP(c), None),
    "STPParameter" -> Port((c, _) => STPParameter(c), None),
    "DecentralizedP2PSTPViolation" ->
      Port((c, _) => DecentralizedP2PSTPViolation(c), None, delayCost),
    "StpViolation" -> Port((c, _) => StpViolation(c, tenFeed), None),
    "StopAtShutdown" -> plain(StopAtShutdown(_), () => StopAtShutdownTwin()),
    "PingPongDistributed" -> plain(PingPongDistributed(_), () => PingPongDistributedTwin()),
    "DisconnectedInput" -> Port(DisconnectedInput(_, _), Some(() => DisconnectedInputTwin())),
    "OuterHandlesTardy" -> Port(TwoLevelTardy(_, _, handler = true), None),
    "OuterWithoutTardyHandler" -> Port(TwoLevelTardy(_, _, handler = false), None),
    "DistributedCountPhysical" -> Port((c, _) => DistributedCountPhysical(c), None),
    "DistributedCountPhysicalAfterDelay" ->
      Port((c, _) => DistributedCountPhysicalAfterDelay(c), None),
    "PingPongDistributedPhysical" -> Port((c, _) => PingPongDistributedPhysical(c), None),
    "LateSender" -> Port((c, _) => LateSender(c, lateFeed), None),
    "DecentralizedP2PUnbalancedTimeoutPhysical" ->
      Port((c, _) => DecentralizedP2PUnbalancedTimeoutPhysical(c), None),
    "DistributedLoopedPhysicalAction" ->
      Port((c, _) => DistributedLoopedPhysicalAction(c), None),
    "LoopDistributedCentralizedPrecedence" -> plain(
      LoopDistributedCentralizedPrecedence(_),
      () => LoopDistributedCentralizedPrecedenceTwin()
    )
  )
