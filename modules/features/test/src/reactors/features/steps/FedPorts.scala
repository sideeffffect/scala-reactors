package reactors.features.steps

import reactors.*

/** Federations ported from the LF test suite (`test/C/src/federated`, the oracle). Each port has
  * the same reactors as the LF test, at the same tags; the LF checks become scenario steps.
  */
object FedPorts:

  /** A ported federation and the same reactors without federates (None: no twin). */
  final case class Port(fed: Coordination => Federation, twin: Option[() => Reactor])

  // DistributedStop.lf, DistributedStopDecentralized.lf

  /** Sends 42 every microsecond and at microstep 1 (through `act`); requests stop at 1 us. */
  final class StopSender extends Reactor:
    val out = output[Int]
    val t = timer(Duration.Zero, 1.us)
    val act = logicalAction[Unit]()
    reaction(t, act).effects(out, act) {
      out.set(42)
      if tag.microstep == 0 then act.schedule(())
      if elapsed == 1.us then requestStop()
    }

  /** Requests stop when it receives at 1 us. */
  final class StopReceiver extends Reactor:
    val in = input[Int]
    val got = output[Int]
    reaction(in).effects(got) {
      got.set(in.get)
      if elapsed == 1.us then requestStop()
    }

  final class DistributedStop(c: Coordination) extends Federation(c):
    val sender = federate(StopSender())
    val receiver = federate(StopReceiver())
    link(sender.out(_.out), receiver.in(_.in))

  final class DistributedStopTwin extends Reactor:
    val sender = child(StopSender())
    val receiver = child(StopReceiver())
    connect(sender.out, receiver.in)

  // DistributedStopZero.lf, DistributedStopZeroDecentralized.lf

  /** Sends 42 every microsecond; requests stop at (0, 0). */
  final class ZeroSender extends Reactor:
    val out = output[Int]
    val t = timer(Duration.Zero, 1.us)
    reaction(t).effects(out) {
      out.set(42)
      if tag.time == startTime && tag.microstep == 0 then requestStop()
    }

  /** Requests stop when it receives at (0, 0). */
  final class ZeroReceiver extends Reactor:
    val in = input[Int]
    val got = output[Int]
    reaction(in).effects(got) {
      got.set(in.get)
      if tag.time == startTime && tag.microstep == 0 then requestStop()
    }

  final class DistributedStopZero(c: Coordination) extends Federation(c):
    val sender = federate(ZeroSender())
    val receiver = federate(ZeroReceiver())
    link(sender.out(_.out), receiver.in(_.in))

  final class DistributedStopZeroTwin extends Reactor:
    val sender = child(ZeroSender())
    val receiver = child(ZeroReceiver())
    connect(sender.out, receiver.in)

  val ports: Map[String, Port] = Map(
    "DistributedStop" -> Port(DistributedStop(_), Some(() => DistributedStopTwin())),
    "DistributedStopZero" -> Port(DistributedStopZero(_), Some(() => DistributedStopZeroTwin()))
  )
