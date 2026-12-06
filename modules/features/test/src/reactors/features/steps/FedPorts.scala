package reactors.features.steps

import reactors.*

/** Federations ported from the LF test suite (`test/C/src/federated`, the oracle). Each port has
  * the same reactors as the LF test, at the same tags; the LF checks become scenario steps.
  */
object FedPorts:

  /** The intended tag of `p`, relative to the start, as `10 ms microstep 0`. */
  private def intended[T](p: reactors.Port[T])(using ReactionContext): String =
    val t = intendedTag(p).get.relativeTo(startTime)
    s"${Duration.nanos(t.time).show} microstep ${t.microstep}"

  /** Knobs of a port: the `@maxwait` of its receiving federate (None: forever). */
  final case class Knobs(maxwait: Option[Duration] = None)

  /** A ported federation and the same reactors without federates (None: no twin). */
  final case class Port(fed: (Coordination, Knobs) => Federation, twin: Option[() => Reactor])

  private def plain(f: Coordination => Federation, twin: () => Reactor): Port =
    Port((c, _) => f(c), Some(twin))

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

  // lib/LoopedActionSender.lf, DistributedLoopedAction.lf: 10 values in superdense time, then a
  // break (400 ms upstream, 40 ms here).

  final class LoopedSender(breakAfter: Int = 10, breakInterval: Duration = 40.ms) extends Reactor:
    val out = output[Int]
    val act = logicalAction[Unit]()
    val sent = state(0)
    reaction(startup, act).effects(act, out) {
      out.set(sent.get)
      sent.update(_ + 1)
      if sent.get < breakAfter then act.schedule(())
      else
        sent.set(0)
        act.schedule((), breakInterval)
    }

  /** Records what it receives (`got`) and, in its tardy handler, the intended tag (`late`). */
  final class LoopedReceiver extends Reactor:
    val in = input[Int]
    val t = timer(Duration.Zero, 10.ms)
    val got = output[Int]
    val late = output[String]
    reaction(in)
      .effects(got, late)(got.set(in.get))
      .tardy(late.set(s"${in.get} intended ${intended(in)}"))
    reaction(t) {}

  final class DistributedLoopedAction(c: Coordination, k: Knobs) extends Federation(c):
    val sender = federate(LoopedSender())
    val receiver = federate(LoopedReceiver(), maxwait = k.maxwait)
    link(sender.out(_.out), receiver.in(_.in))

  final class DistributedLoopedActionTwin extends Reactor:
    val sender = child(LoopedSender())
    val receiver = child(LoopedReceiver())
    connect(sender.out, receiver.in)

  // DistributedLoopedActionDecentralized.lf: the outer reaction's tardy handler handles a tardy
  // message and forwards the value; the inner reaction runs its body, not its tardy handler.

  final class InnerReceiver extends Reactor:
    val in = input[Int]
    val got = output[Int]
    val late = output[String]
    reaction(in)
      .effects(got, late)(got.set(in.get))
      .tardy(late.set(s"${in.get} passed down"))

  final class StpReceiver extends Reactor:
    val in = input[Int]
    val receiver = child(InnerReceiver())
    val t = timer(Duration.Zero, 10.ms)
    val late = output[String]
    reaction(in)
      .effects(receiver.in, late)(receiver.in.set(in.get))
      .tardy {
        receiver.in.set(in.get)
        late.set(s"${in.get} intended ${intended(in)}")
      }
    reaction(t) {}

  final class DistributedLoopedActionDecentralized(c: Coordination, k: Knobs) extends Federation(c):
    val sender = federate(LoopedSender())
    val stpReceiver = federate(StpReceiver(), maxwait = k.maxwait)
    link(sender.out(_.out), stpReceiver.in(_.in))

  final class DistributedLoopedActionDecentralizedTwin extends Reactor:
    val sender = child(LoopedSender())
    val stpReceiver = child(StpReceiver())
    connect(sender.out, stpReceiver.in)

  // DecentralizedMicrosteps.lf: a zero-delay cycle Gather -> 4 x Pi -> Gather that advances one
  // microstep per round; Gather requests stop after 5 rounds.

  final class Pi extends Reactor:
    val trigger = input[Boolean]
    val out = output[Int]
    reaction(trigger).effects(out)(out.set(42))

  final class Gather extends Reactor:
    val in0 = input[Int]
    val in1 = input[Int]
    val in2 = input[Int]
    val in3 = input[Int]
    val next = output[Boolean]
    val a = logicalAction[Unit]()
    val count = state(0)
    val rounds = output[Int]
    reaction(startup, a).effects(next)(next.set(true))
    reaction(in0, in1, in2, in3).effects(a, rounds) {
      if !(in0.isPresent && in1.isPresent && in2.isPresent && in3.isPresent) then
        throw IllegalStateException(s"missing input at $tag")
      count.update(_ + 1)
      rounds.set(count.get)
      if count.get >= 5 then requestStop()
      a.schedule(())
    }

  final class DecentralizedMicrosteps(c: Coordination, k: Knobs) extends Federation(c):
    val p0 = federate(Pi())
    val p1 = federate(Pi())
    val p2 = federate(Pi())
    val p3 = federate(Pi())
    val g = federate(Gather(), maxwait = k.maxwait)
    link(p0.out(_.out), g.in(_.in0), absentAfter = 30.sec)
    link(p1.out(_.out), g.in(_.in1), absentAfter = 30.sec)
    link(p2.out(_.out), g.in(_.in2), absentAfter = 30.sec)
    link(p3.out(_.out), g.in(_.in3), absentAfter = 30.sec)
    Vector(p0, p1, p2, p3).foreach(p => link(g.out(_.next), p.in(_.trigger), absentAfter = 30.sec))

  final class DecentralizedMicrostepsTwin extends Reactor:
    val p0 = child(Pi())
    val p1 = child(Pi())
    val p2 = child(Pi())
    val p3 = child(Pi())
    val g = child(Gather())
    connect(p0.out, g.in0)
    connect(p1.out, g.in1)
    connect(p2.out, g.in2)
    connect(p3.out, g.in3)
    Vector(p0, p1, p2, p3).foreach(p => connect(g.next, p.trigger))

  // A tardy message for (10 ms, 0) that arrives while the receiver is at (10 ms, 1): the tags
  // differ only in the microstep (reactor-c compares whole tags, `lf_tag_compare`).

  final class OneShot extends Reactor:
    val out = output[Int]
    val t = timer(10.ms)
    reaction(t).effects(out)(out.set(7))

  /** At 10 ms: three microsteps of 100 ms of work each; records tardy inputs. */
  final class BusySink extends Reactor:
    val in = input[Int]
    val t = timer(10.ms)
    val act = logicalAction[Unit]()
    val got = output[Int]
    val late = output[String]
    reaction(t, act).effects(act) {
      Thread.sleep(100)
      if tag.microstep < 2 then act.schedule(())
    }
    reaction(in)
      .effects(got, late)(got.set(in.get))
      .tardy(late.set(s"${in.get} intended ${intended(in)}"))

  final class BusyMicrosteps(c: Coordination, k: Knobs) extends Federation(c):
    val src = federate(OneShot())
    val sink = federate(BusySink(), maxwait = k.maxwait)
    link(src.out(_.out), sink.in(_.in))

  // LoopDistributedCentralizedPrecedence.lf: a zero-delay cycle left <-> right; reaction(in) must
  // run before the second reaction(t) at every tag (period 1 s upstream, 10 ms here).

  final class Looper(incr: Int) extends Reactor:
    val in = input[Int]
    val out = output[Int]
    val t = timer(Duration.Zero, 10.ms)
    val count = state(0)
    val received = state(0)
    val seen = output[Int]
    reaction(t).effects(out) {
      out.set(count.get)
      count.update(_ + incr)
    }
    reaction(in).effects(seen) {
      seen.set(in.get)
      received.set(count.get)
    }
    reaction(t) {
      if received.get != count.get then
        throw IllegalStateException("reaction(t) ran before reaction(in): precedence not kept")
    }

  final class LoopDistributedCentralizedPrecedence(c: Coordination) extends Federation(c):
    val left = federate(Looper(1))
    val right = federate(Looper(-1))
    link(left.out(_.out), right.in(_.in))
    link(right.out(_.out), left.in(_.in))

  final class LoopDistributedCentralizedPrecedenceTwin extends Reactor:
    val left = child(Looper(1))
    val right = child(Looper(-1))
    connect(left.out, right.in)
    connect(right.out, left.in)

  // For the RTI fed by hand: src -> m, and m <-> d without delays (a zero-delay cycle with an
  // upstream outside it).

  final class Merge extends Reactor:
    val in1 = input[Int]
    val in2 = input[Int]
    val out = output[Int]
    val got = output[Int]
    reaction(in1).effects(out)(out.set(in1.get))
    reaction(in2).effects(got)(got.set(in2.get))

  final class SourcedLoop(c: Coordination) extends Federation(c):
    val src = federate(FedPrograms.Source(10.ms, 6))
    val m = federate(Merge())
    val d = federate(FedPrograms.FedDoubler())
    link(src.out(_.out), m.in(_.in1))
    link(m.out(_.out), d.in(_.in))
    link(d.out(_.out), m.in(_.in2))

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
    "LoopDistributedCentralizedPrecedence" -> plain(
      LoopDistributedCentralizedPrecedence(_),
      () => LoopDistributedCentralizedPrecedenceTwin()
    )
  )
