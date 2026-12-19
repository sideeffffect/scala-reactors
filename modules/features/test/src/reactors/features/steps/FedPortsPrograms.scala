package reactors.features.steps

import language.experimental.captureChecking

import reactors.FedPrograms
import reactors.cap.*

object FedPortsPrograms:

  /** The intended tag of `p`, relative to the start, as `10 ms microstep 0`. */
  private def intended[T](p: Port[T])(using Ctx): String =
    val t = intendedTag(p).get.relativeTo(startTime)
    val d: Duration = Duration.nanos(t.time)
    s"${d.show} microstep ${t.microstep}"

  /** Sends 42 every microsecond and at microstep 1 (through `act`); requests stop at 1 us. */
  final class StopSender extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 1.us)
    val act: LogicalAction[Unit]^ = logicalAction[Unit]()
    reaction(t, act).effects(out, act) {
      out.set(42)
      if tag.microstep == 0 then act.schedule(())
      if elapsed == 1.us then requestStop()
    }

  /** Requests stop when it receives at 1 us. */
  final class StopReceiver extends Reactor:
    val in: Input[Int]^ = input[Int]
    val got: Output[Int]^ = output[Int]
    reaction(in).effects(got) {
      got.set(in.get)
      if elapsed == 1.us then requestStop()
    }

  /** As [[StopSender]], but at 1 us, microstep `slowAt`, it sleeps 50 ms before it sends; it
    * requests stop at 1 us only when `stop`.
    */
  final class SlowStopSender(slowAt: Long, stop: Boolean) extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 1.us)
    val act: LogicalAction[Unit]^ = logicalAction[Unit]()
    reaction(t, act).effects(out, act).withPhysicalTime {
      if elapsed == 1.us && tag.microstep == slowAt then sleep(50.ms)
      out.set(42)
      if tag.microstep == 0 then act.schedule(())
      if stop && elapsed == 1.us then requestStop()
    }

  final class GotReceiver extends Reactor:
    val in: Input[Int]^ = input[Int]
    val got: Output[Int]^ = output[Int]
    reaction(in).effects(got)(got.set(in.get))

  /** reactor-c waits 0 for unknown inputs at a stop tag from a stop request (microstep > 0): the
    * value sent 50 ms late at (1 us, 1) is lost there. A stop tag from the timeout keeps the wait.
    */
  final class SlowStop(c: Coordination, slowAt: Long, stop: Boolean) extends Federation(c):
    val sender: Federate[SlowStopSender] = federate[SlowStopSender](SlowStopSender(slowAt, stop))
    val receiver: Federate[GotReceiver] = federate[GotReceiver](GotReceiver())
    link(sender.out(_.out), receiver.in(_.in))

  final class SlowStopTwin(slowAt: Long, stop: Boolean) extends Reactor:
    val sender: SlowStopSender^ = child(SlowStopSender(slowAt, stop))
    val receiver: GotReceiver^ = child(GotReceiver())
    connect(sender.out, receiver.in)

  final class DistributedStop(c: Coordination) extends Federation(c):
    val sender: Federate[StopSender] = federate[StopSender](StopSender())
    val receiver: Federate[StopReceiver] = federate[StopReceiver](StopReceiver())
    link(sender.out(_.out), receiver.in(_.in))

  final class DistributedStopTwin extends Reactor:
    val sender: StopSender^ = child(StopSender())
    val receiver: StopReceiver^ = child(StopReceiver())
    connect(sender.out, receiver.in)

  /** Sends 42 every microsecond; requests stop at (0, 0). */
  final class ZeroSender extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 1.us)
    reaction(t).effects(out) {
      out.set(42)
      if tag.time == startTime && tag.microstep == 0 then requestStop()
    }

  /** Requests stop when it receives at (0, 0). */
  final class ZeroReceiver extends Reactor:
    val in: Input[Int]^ = input[Int]
    val got: Output[Int]^ = output[Int]
    reaction(in).effects(got) {
      got.set(in.get)
      if tag.time == startTime && tag.microstep == 0 then requestStop()
    }

  final class DistributedStopZero(c: Coordination) extends Federation(c):
    val sender: Federate[ZeroSender] = federate[ZeroSender](ZeroSender())
    val receiver: Federate[ZeroReceiver] = federate[ZeroReceiver](ZeroReceiver())
    link(sender.out(_.out), receiver.in(_.in))

  final class DistributedStopZeroTwin extends Reactor:
    val sender: ZeroSender^ = child(ZeroSender())
    val receiver: ZeroReceiver^ = child(ZeroReceiver())
    connect(sender.out, receiver.in)

  final class LoopedSender(breakAfter: Int = 10, breakInterval: Duration = 40.ms) extends Reactor:
    val out: Output[Int]^ = output[Int]
    val act: LogicalAction[Unit]^ = logicalAction[Unit]()
    val sent: State.Of[Int, this.type]^ = state(0)
    reaction(startup, act).writes(sent).effects(act, out) {
      out.set(sent.get)
      sent.update(_ + 1)
      if sent.get < breakAfter then act.schedule(())
      else
        sent.set(0)
        act.schedule((), breakInterval)
    }

  /** Records what it receives (`got`) and, in its tardy handler, the intended tag (`late`). */
  final class LoopedReceiver extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val got: Output[Int]^ = output[Int]
    val late: Output[String]^ = output[String]
    reaction(in)
      .effects(got, late)(got.set(in.get))
      .tardy(late.set(s"${in.get} intended ${intended(in)}"))
    reaction(t) {}

  final class DistributedLoopedAction(c: Coordination, k: FedPorts.Knobs) extends Federation(c):
    val sender: Federate[LoopedSender] = federate[LoopedSender](LoopedSender())
    val receiver: Federate[LoopedReceiver] = federate[LoopedReceiver](LoopedReceiver(), maxwait = k.maxwait)
    link(sender.out(_.out), receiver.in(_.in))

  final class DistributedLoopedActionTwin extends Reactor:
    val sender: LoopedSender^ = child(LoopedSender())
    val receiver: LoopedReceiver^ = child(LoopedReceiver())
    connect(sender.out, receiver.in)

  final class InnerReceiver extends Reactor:
    val in: Input[Int]^ = input[Int]
    val got: Output[Int]^ = output[Int]
    val late: Output[String]^ = output[String]
    reaction(in)
      .effects(got, late)(got.set(in.get))
      .tardy(late.set(s"${in.get} passed down"))

  final class StpReceiver extends Reactor:
    val in: Input[Int]^ = input[Int]
    val receiver: InnerReceiver^ = child(InnerReceiver())
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val late: Output[String]^ = output[String]
    reaction(in)
      .effects(receiver.in, late)(receiver.in.set(in.get))
      .tardy {
        receiver.in.set(in.get)
        late.set(s"${in.get} intended ${intended(in)}")
      }
    reaction(t) {}

  final class DistributedLoopedActionDecentralized(c: Coordination, k: FedPorts.Knobs) extends Federation(c):
    val sender: Federate[LoopedSender] = federate[LoopedSender](LoopedSender())
    val stpReceiver: Federate[StpReceiver] = federate[StpReceiver](StpReceiver(), maxwait = k.maxwait)
    link(sender.out(_.out), stpReceiver.in(_.in))

  final class DistributedLoopedActionDecentralizedTwin extends Reactor:
    val sender: LoopedSender^ = child(LoopedSender())
    val stpReceiver: StpReceiver^ = child(StpReceiver())
    connect(sender.out, stpReceiver.in)

  final class Pi extends Reactor:
    val trigger: Input[Boolean]^ = input[Boolean]
    val out: Output[Int]^ = output[Int]
    reaction(trigger)
      .effects(out)(out.set(42))
      .tardy(throw IllegalStateException(s"STP violation at Pi at $tag"))

  /** `stopAfter`: requests stop after that many rounds (None: never). */
  final class Gather(minDelay: Duration = Duration.Zero, stopAfter: Option[Int] = Some(5))
      extends Reactor:
    val in0: Input[Int]^ = input[Int]
    val in1: Input[Int]^ = input[Int]
    val in2: Input[Int]^ = input[Int]
    val in3: Input[Int]^ = input[Int]
    val next: Output[Boolean]^ = output[Boolean]
    val a: LogicalAction[Unit]^ = logicalAction[Unit](minDelay)
    val count: State.Of[Int, this.type]^ = state(0)
    val rounds: Output[Int]^ = output[Int]
    reaction(startup, a).effects(next)(next.set(true))
    reaction(in0, in1, in2, in3).writes(count)
      .effects(a, rounds) {
        if !(in0.isPresent && in1.isPresent && in2.isPresent && in3.isPresent) then
          throw IllegalStateException(s"missing input at $tag")
        count.update(_ + 1)
        rounds.set(count.get)
        if stopAfter.exists(count.get >= _) then requestStop()
        a.schedule(())
      }
      .tardy(throw IllegalStateException(s"STP violation at Gather at $tag"))

  final class DecentralizedMicrosteps(c: Coordination, k: FedPorts.Knobs) extends Federation(c):
    val p0: Federate[Pi] = federate[Pi](Pi())
    val p1: Federate[Pi] = federate[Pi](Pi())
    val p2: Federate[Pi] = federate[Pi](Pi())
    val p3: Federate[Pi] = federate[Pi](Pi())
    val g: Federate[Gather] = federate[Gather](Gather(), maxwait = k.maxwait)
    link(p0.out(_.out), g.in(_.in0), absentAfter = 30.sec)
    link(p1.out(_.out), g.in(_.in1), absentAfter = 30.sec)
    link(p2.out(_.out), g.in(_.in2), absentAfter = 30.sec)
    link(p3.out(_.out), g.in(_.in3), absentAfter = 30.sec)
    link(g.out(_.next), p0.in(_.trigger), absentAfter = 30.sec)
    link(g.out(_.next), p1.in(_.trigger), absentAfter = 30.sec)
    link(g.out(_.next), p2.in(_.trigger), absentAfter = 30.sec)
    link(g.out(_.next), p3.in(_.trigger), absentAfter = 30.sec)

  final class DecentralizedMicrostepsTwin extends Reactor:
    val p0: Pi^ = child(Pi())
    val p1: Pi^ = child(Pi())
    val p2: Pi^ = child(Pi())
    val p3: Pi^ = child(Pi())
    val g: Gather^ = child(Gather())
    connect(p0.out, g.in0)
    connect(p1.out, g.in1)
    connect(p2.out, g.in2)
    connect(p3.out, g.in3)
    connect(g.next, p0.trigger)
    connect(g.next, p1.trigger)
    connect(g.next, p2.trigger)
    connect(g.next, p3.trigger)

  final class OneShot extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(10.ms)
    reaction(t).effects(out)(out.set(7))

  /** At 10 ms: three microsteps of 100 ms of work each; records tardy inputs. */
  final class BusySink extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer(10.ms)
    val act: LogicalAction[Unit]^ = logicalAction[Unit]()
    val got: Output[Int]^ = output[Int]
    val late: Output[String]^ = output[String]
    reaction(t, act).effects(act).withPhysicalTime {
      sleep(100.ms)
      if tag.microstep < 2 then act.schedule(())
    }
    reaction(in)
      .effects(got, late)(got.set(in.get))
      .tardy(late.set(s"${in.get} intended ${intended(in)}"))

  final class BusyMicrosteps(c: Coordination, k: FedPorts.Knobs) extends Federation(c):
    val src: Federate[OneShot] = federate[OneShot](OneShot())
    val sink: Federate[BusySink] = federate[BusySink](BusySink(), maxwait = k.maxwait)
    link(src.out(_.out), sink.in(_.in))

  final class Looper(incr: Int) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val count: State.Of[Int, this.type]^ = state(0)
    val received: State.Of[Int, this.type]^ = state(0)
    val seen: Output[Int]^ = output[Int]
    reaction(t).writes(count).effects(out) {
      out.set(count.get)
      count.update(_ + incr)
    }
    reaction(in).reads(count).writes(received).effects(seen) {
      seen.set(in.get)
      received.set(count.get)
    }
    reaction(t).reads(count, received) {
      if received.get != count.get then
        throw IllegalStateException("reaction(t) ran before reaction(in): precedence not kept")
    }

  final class LoopDistributedCentralizedPrecedence(c: Coordination) extends Federation(c):
    val left: Federate[Looper] = federate[Looper](Looper(1))
    val right: Federate[Looper] = federate[Looper](Looper(-1))
    link(left.out(_.out), right.in(_.in))
    link(right.out(_.out), left.in(_.in))

  final class LoopDistributedCentralizedPrecedenceTwin extends Reactor:
    val left: Looper^ = child(Looper(1))
    val right: Looper^ = child(Looper(-1))
    connect(left.out, right.in)
    connect(right.out, left.in)

  /** Forwards its input to an inner [[InnerReceiver]]; with or without its own tardy handler. */
  final class Outer(handler: Boolean) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val receiver: InnerReceiver^ = child(InnerReceiver())
    val late: Output[String]^ = output[String]
    private val r = reaction(in).effects(receiver.in, late)(receiver.in.set(in.get))
    if handler then
      r.tardy {
        receiver.in.set(in.get)
        late.set(s"${in.get} intended ${intended(in)}")
      }
    // Brings the federate to (10 ms, 0) (upstream: "force advancement of logical time").
    val t: Timer^ = timer(10.ms)
    reaction(t) {}

  final class TwoLevelTardy(c: Coordination, k: FedPorts.Knobs, handler: Boolean) extends Federation(c):
    val src: Federate[OneShot] = federate[OneShot](OneShot())
    val sink: Federate[Outer] = federate[Outer](Outer(handler), maxwait = k.maxwait)
    link(src.out(_.out), sink.in(_.in))

  /** lib/Count.lf and DistributedCountPhysical.lf's Count: a timer at `offset`, then every `period`
    * (None: once).
    */
  final class Count(offset: Duration, period: Option[Duration], first: Int) extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(offset, period.getOrElse(Duration.Zero))
    val n = state(first)
    reaction(t).writes(n).effects(out) {
      out.set(n.get)
      n.update(_ + 1)
    }

  final class Print(stopOnReceive: Boolean) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val got: Output[Int]^ = output[Int]
    reaction(in).effects(got) {
      got.set(in.get)
      if stopOnReceive then requestStop()
    }

  // DistributedCountPhysical.lf: timer(200 ms, 1 s), timeout 1 s (here 20 ms; timeout 1 s).
  final class DistributedCountPhysical(c: Coordination) extends Federation(c):
    val c0: Federate[Count] = federate[Count](Count(20.ms, Some(1.sec), 0))
    val p: Federate[Print] = federate[Print](Print(stopOnReceive = false))
    linkPhysical(c0.out(_.out), p.in(_.in))

  // DistributedCountPhysicalAfterDelay.lf: one value at 200 ms, `~> after 400 ms`; the receiver
  // stops on receipt (here 20 ms and 40 ms).
  final class DistributedCountPhysicalAfterDelay(c: Coordination) extends Federation(c):
    val c0: Federate[Count] = federate[Count](Count(20.ms, None, 1))
    val p: Federate[Print] = federate[Print](Print(stopOnReceive = true))
    linkPhysical(c0.out(_.out), p.in(_.in), after = Some(40.ms))

  final class Ping(count: Int) extends Reactor:
    val receive: Input[Int]^ = input[Int]
    val send: Output[Int]^ = output[Int]
    val serve: LogicalAction[Unit]^ = logicalAction[Unit]()
    val left = state(count)
    reaction(startup, serve).writes(left).effects(send) {
      send.set(left.get)
      left.update(_ - 1)
    }
    reaction(receive).reads(left).effects(serve) {
      if left.get > 0 then serve.schedule(()) else requestStop()
    }

  final class Pong(expected: Int) extends Reactor:
    val receive: Input[Int]^ = input[Int]
    val send: Output[Int]^ = output[Int]
    val count: State.Of[Int, this.type]^ = state(0)
    val got: Output[Int]^ = output[Int]
    reaction(receive).writes(count).effects(send, got) {
      count.update(_ + 1)
      got.set(receive.get)
      send.set(receive.get)
      if count.get == expected then requestStop()
    }

  // PingPongDistributedPhysical.lf: count 10, both links `~>`.
  final class PingPongDistributedPhysical(c: Coordination) extends Federation(c):
    val ping: Federate[Ping] = federate[Ping](Ping(10))
    val pong: Federate[Pong] = federate[Pong](Pong(10))
    linkPhysical(ping.out(_.send), pong.in(_.receive))
    linkPhysical(pong.out(_.send), ping.in(_.receive))

  final class Clock(period: Duration) extends Reactor:
    val y: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, period)
    val count: State.Of[Int, this.type]^ = state(0)
    reaction(t).writes(count).effects(y) {
      count.update(_ + 1)
      y.set(count.get)
    }

  // DecentralizedP2PUnbalancedTimeoutPhysical.lf: a 10 us clock, timeout 1 ms, `~>`.
  final class DecentralizedP2PUnbalancedTimeoutPhysical(c: Coordination) extends Federation(c):
    val c0: Federate[Clock] = federate[Clock](Clock(10.us))
    val d: Federate[Print] = federate[Print](Print(stopOnReceive = false))
    linkPhysical(c0.out(_.y), d.in(_.in))

  // Keepalive (lfc `FedGenerator`): a federate with an empty queue waits for input. The source's
  // physical action fires from a thread 50 ms after the start; both federates are idle then (their
  // queues emptied after the startup tag). The 50 ms is no correctness margin: a federate that
  // starved ended within microseconds of its startup tag, so the value was lost and the scenario
  // failed; with keepalive it passes however late the thread runs.
  final class LateSource extends Reactor:
    val out: Output[Int]^ = output[Int]
    val a: PhysicalAction[Int]^ = physicalAction[Int]()
    physicalSource(a) { h =>
      Thread.sleep(50)
      h.schedule(7)
    }
    reaction(a).effects(out)(out.set(a.get))

  final class LateSender(c: Coordination) extends Federation(c):
    val src: Federate[LateSource] = federate[LateSource](LateSource())
    val sink: Federate[Print] = federate[Print](Print(stopOnReceive = true))
    link(src.out(_.out), sink.in(_.in))

  // DistributedLoopedPhysicalAction.lf: a logical link fed from a physical action; bursts of 10
  // values with a 550 ms break, timeout 1 s (here 55 ms, 100 ms).
  final class PhysicalLoopedSender(breakAfter: Int = 10, breakInterval: Duration = 55.ms)
      extends Reactor:
    val out: Output[Int]^ = output[Int]
    val act: PhysicalAction[Unit]^ = physicalAction[Unit]()
    val sent: State.Of[Int, this.type]^ = state(0)
    val log: Output[Int]^ = output[Int]
    reaction(startup, act).writes(sent).effects(act, out, log) {
      out.set(sent.get)
      log.set(sent.get)
      sent.update(_ + 1)
      if sent.get < breakAfter then act.schedule(())
      else
        sent.set(0)
        act.schedule((), breakInterval)
    }

  final class PhysicalLoopedReceiver(breakAfter: Int = 10) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val received: State.Of[Int, this.type]^ = state(0)
    val total: State.Of[Int, this.type]^ = state(0)
    val breaks: State.Of[Int, this.type]^ = state(0)
    val summary: Output[String]^ = output[String]
    val got: Output[Int]^ = output[Int]
    reaction(in).writes(received, total, breaks).effects(got) {
      got.set(in.get)
      total.update(_ + 1)
      if in.get != received.get then
        throw IllegalStateException(s"expected ${received.get}, got ${in.get}")
      received.update(_ + 1)
      if received.get == breakAfter then
        breaks.update(_ + 1)
        received.set(0)
    }
    reaction(t) {}
    reaction(shutdown).reads(total, breaks).effects(summary)(summary.set(s"${breaks.get} breaks ${total.get} messages"))

  final class DistributedLoopedPhysicalAction(c: Coordination) extends Federation(c):
    val sender: Federate[PhysicalLoopedSender] = federate[PhysicalLoopedSender](PhysicalLoopedSender())
    val receiver: Federate[PhysicalLoopedReceiver] = federate[PhysicalLoopedReceiver](PhysicalLoopedReceiver())
    link(sender.out(_.out), receiver.in(_.in))

  // DecentralizedLagging.lf: as DecentralizedMicrosteps, but Gather has maxwait 0, a 10 ns
  // logical action and absent_after forever on its inputs; timeout 40 ns.
  final class DecentralizedLagging(c: Coordination) extends Federation(c):
    val p0: Federate[Pi] = federate[Pi](Pi())
    val p1: Federate[Pi] = federate[Pi](Pi())
    val p2: Federate[Pi] = federate[Pi](Pi())
    val p3: Federate[Pi] = federate[Pi](Pi())
    val g: Federate[Gather] = federate[Gather](Gather(10.ns, None), maxwait = Some(Duration.Zero))
    link(p0.out(_.out), g.in(_.in0), absentAfter = Duration.Forever)
    link(p1.out(_.out), g.in(_.in1), absentAfter = Duration.Forever)
    link(p2.out(_.out), g.in(_.in2), absentAfter = Duration.Forever)
    link(p3.out(_.out), g.in(_.in3), absentAfter = Duration.Forever)
    link(g.out(_.next), p0.in(_.trigger))
    link(g.out(_.next), p1.in(_.trigger))
    link(g.out(_.next), p2.in(_.trigger))
    link(g.out(_.next), p3.in(_.trigger))

  final class DecentralizedLaggingTwin extends Reactor:
    val p0: Pi^ = child(Pi())
    val p1: Pi^ = child(Pi())
    val p2: Pi^ = child(Pi())
    val p3: Pi^ = child(Pi())
    val g: Gather^ = child(Gather(10.ns, None))
    connect(p0.out, g.in0)
    connect(p1.out, g.in1)
    connect(p2.out, g.in2)
    connect(p3.out, g.in3)
    connect(g.next, p0.trigger)
    connect(g.next, p1.trigger)
    connect(g.next, p2.trigger)
    connect(g.next, p3.trigger)

  // MultipleSTP.lf: one output linked to two inputs, each with `absent_after(20 ms)` and a tardy
  // handler; timeout 1 s (here 100 ms).
  final class Sensor extends Reactor:
    val y: Output[Int]^ = output[Int]
    reaction(startup).effects(y)(y.set(42))

  final class TwoInputPrint extends Reactor:
    val x: Input[Int]^ = input[Int]
    val z: Input[Int]^ = input[Int]
    val gotX: Output[Int]^ = output[Int]
    val gotZ: Output[Int]^ = output[Int]
    val late: Output[String]^ = output[String]
    reaction(x).effects(gotX, late)(gotX.set(x.get)).tardy(late.set("x"))
    reaction(z).effects(gotZ, late)(gotZ.set(z.get)).tardy(late.set("z"))

  final class MultipleSTP(c: Coordination) extends Federation(c):
    val s0: Federate[Sensor] = federate[Sensor](Sensor())
    val p: Federate[TwoInputPrint] = federate[TwoInputPrint](TwoInputPrint())
    link(s0.out(_.y), p.in(_.x), absentAfter = 20.ms)
    link(s0.out(_.y), p.in(_.z), absentAfter = 20.ms)

  // STPParameter.lf: Count (1 s period) into a receiver with STA 500 ms and a 1 s timer;
  // TestCount expects 1..6 by the 5 s timeout (here 10 ms, 50 ms, 50 ms).
  final class PrintTimer extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val got: Output[Int]^ = output[Int]
    reaction(t) {}
    reaction(in).effects(got)(got.set(in.get))

  final class STPParameter(c: Coordination) extends Federation(c):
    val c0: Federate[Count] = federate[Count](Count(Duration.Zero, Some(10.ms), 1))
    val p: Federate[PrintTimer] = federate[PrintTimer](PrintTimer(), maxwait = Some(50.ms))
    link(c0.out(_.out), p.in(_.in))

  // DecentralizedP2PSTPViolation.lf: `@maxwait(0)` Platform a <-> Delay d (sleeps 250 ms, maxwait
  // forever); every reply comes late to a and its tardy handler checks the sequence (upstream a
  // 500 ms period; here 100 ms and a 20 ms sleep, so a reply lands in its own period under load).
  final class Platform(period: Duration) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(period, period)
    val count: State.Of[Int, this.type]^ = state(0)
    val expected: State.Of[Int, this.type]^ = state(0)
    val got: Output[Int]^ = output[Int]
    val late: Output[String]^ = output[String]
    reaction(t).writes(count).effects(out) {
      out.set(count.get)
      count.update(_ + 1)
    }
    reaction(in)
      .effects(got, late)
      .writes(expected) {
        if in.get != expected.get then
          throw IllegalStateException(s"expected ${expected.get}, got ${in.get}")
        expected.update(_ + 1)
        got.set(in.get)
      }
      .tardy {
        if in.get != expected.get then
          throw IllegalStateException(s"expected ${expected.get}, got ${in.get}")
        expected.update(_ + 1)
        late.set(s"${in.get} intended ${intended(in)}")
      }

  final class Delay(nap: Duration) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(in)
      .effects(out)
      .withPhysicalTime {
        sleep(nap)
        out.set(in.get)
      }
      .tardy {
        sleep(nap)
        out.set(in.get)
      }

  final class DecentralizedP2PSTPViolation(c: Coordination) extends Federation(c):
    val a: Federate[Platform] = federate[Platform](Platform(100.ms), maxwait = Some(Duration.Zero))
    val d: Federate[Delay] = federate[Delay](Delay(20.ms))
    link(a.out(_.out), d.in(_.in))
    link(d.out(_.out), a.in(_.in))

  // StpViolation.lf: two federates, each a Wrapper around R, whose physical action fires from a
  // thread every 100 ms, 10 times; R's output goes to the other federate, whose Wrapper forwards
  // it into its R; timeout 2 s (here 10 ms and 1 s, see the scenario). Centralized.
  final class R extends Reactor:
    val out: Output[Int]^ = output[Int]
    val in: Input[Int]^ = input[Int]
    val a: PhysicalAction[Int]^ = physicalAction[Int]()
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val received: State.Of[Int, this.type]^ = state(0)
    val count: Output[Int]^ = output[Int]
    physicalSource(a) { h =>
      for i <- 0 until 10 do
        Thread.sleep(10)
        h.schedule(i)
    }
    reaction(a).effects(out)(out.set(a.get))
    reaction(t) {}
    reaction(in).writes(received)(received.update(_ + 1))
    reaction(shutdown).reads(received).effects(count)(count.set(received.get))

  final class Wrapper extends Reactor:
    val out: Output[Int]^ = output[Int]
    val in: Input[Int]^ = input[Int]
    val r: R^ = child(R())
    connect(r.out, out)
    reaction(in).effects(r.in)(r.in.set(0))

  final class StpViolation(c: Coordination) extends Federation(c):
    val r0: Federate[Wrapper] = federate[Wrapper](Wrapper())
    val r1: Federate[Wrapper] = federate[Wrapper](Wrapper())
    link(r0.out(_.out), r1.in(_.in))
    link(r1.out(_.out), r0.in(_.in))

  // StopAtShutdown.lf: both federates request stop in their shutdown reactions; the run still
  // ends at the timeout (2 s; here 20 ms, the timer at 10 ms).
  final class StopA extends Reactor:
    val in: Input[Int]^ = input[Int]
    val got: Output[Int]^ = output[Int]
    reaction(in).effects(got)(got.set(in.get))
    reaction(shutdown)(requestStop())

  final class StopB extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(10.ms)
    reaction(t).effects(out)(out.set(1))
    reaction(shutdown)(requestStop())

  final class StopAtShutdown(c: Coordination) extends Federation(c):
    val a: Federate[StopA] = federate[StopA](StopA())
    val b: Federate[StopB] = federate[StopB](StopB())
    link(b.out(_.out), a.in(_.in))

  final class StopAtShutdownTwin extends Reactor:
    val a: StopA^ = child(StopA())
    val b: StopB^ = child(StopB())
    connect(b.out, a.in)

  // PingPongDistributed.lf: PingPongDistributedPhysical with logical links.
  final class PingPongDistributed(c: Coordination) extends Federation(c):
    val ping: Federate[Ping] = federate[Ping](Ping(10))
    val pong: Federate[Pong] = federate[Pong](Pong(10))
    link(ping.out(_.send), pong.in(_.receive))
    link(pong.out(_.send), ping.in(_.receive))

  final class PingPongDistributedTwin extends Reactor:
    val ping: Ping^ = child(Ping(10))
    val pong: Pong^ = child(Pong(10))
    connect(ping.send, pong.receive)
    connect(pong.send, ping.receive)

  // DisconnectedInput.lf: a <-> b, but a has no reaction to its input; timeout 100 ms.
  final class DisA extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 25.ms)
    reaction(t).effects(out)(out.set(42))

  final class DisB extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val got: Output[Int]^ = output[Int]
    reaction(in).effects(out, got) {
      got.set(in.get)
      out.set(in.get)
    }

  final class DisconnectedInput(c: Coordination, k: FedPorts.Knobs) extends Federation(c):
    val a: Federate[DisA] = federate[DisA](DisA(), maxwait = k.maxwait)
    val b: Federate[DisB] = federate[DisB](DisB())
    link(a.out(_.out), b.in(_.in))
    link(b.out(_.out), a.in(_.in))

  final class DisconnectedInputTwin extends Reactor:
    val a: DisA^ = child(DisA())
    val b: DisB^ = child(DisB())
    connect(a.out, b.in)
    connect(b.out, a.in)

  // Federation × deadline priority (Engine `ready`, `headLevel`): in federate `r`, `b.r` (level 1,
  // deadline 100 s, reads the link) runs before the independent `a.r` (level 0, no deadline), as
  // LF DeadlineInherited.lf; it sees the shared counter at 0 only then. It must also wait for the
  // link, read at its level, before it runs: `got` is the sender's value at every tag.
  final class PrioSender extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 100.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    reaction(t).writes(n).effects(out) {
      n.update(_ + 1)
      out.set(n.get)
    }

  final class DeadlinePriorityFederation(c: Coordination) extends Federation(c):
    val s: Federate[PrioSender] = federate[PrioSender](PrioSender())
    val r: Federate[FedPortsShared.PrioReceiver] = federate[FedPortsShared.PrioReceiver](FedPortsShared.PrioReceiver())
    link(s.out(_.out), r.in(_.in))

  final class DeadlinePriorityFederationTwin extends Reactor:
    val s: PrioSender^ = child(PrioSender())
    val r: FedPortsShared.PrioReceiver^ = child(FedPortsShared.PrioReceiver())
    connect(s.out, r.in)

  // reactor-c `bounded_NET`: a physical action with min delay 30 ms. `toOutput`: its reaction
  // writes the federate's linked output; else only a local port (no path to an output).
  final class Sensed(toOutput: Boolean) extends Reactor:
    val out: Output[Int]^ = output[Int]
    val local: Output[Int]^ = output[Int]
    val a: PhysicalAction[Int]^ = physicalAction[Int](minDelay = 30.ms)
    if toOutput then reaction(a).effects(out)(out.set(a.get))
    else reaction(a).effects(local)(local.set(a.get))

  final class PhysicalNet(c: Coordination, toOutput: Boolean) extends Federation(c):
    val p: Federate[Sensed] = federate[Sensed](Sensed(toOutput))
    val s: Federate[FedPrograms.FedSink] = federate[FedPrograms.FedSink](FedPrograms.FedSink(10.ms))
    link(p.out(_.out), s.in(_.in))

  // Pull on demand: a physical action without min delay that is never scheduled; its reaction
  // writes the linked output, so the sender's horizon (NET) follows its clock.
  final class IdlePhysical extends Reactor:
    val out: Output[Int]^ = output[Int]
    val a: PhysicalAction[Int]^ = physicalAction[Int]()
    reaction(a).effects(out)(out.set(a.get))

  // A receiver that never waits on its link: no timer, only the input.
  final class Quiet extends Reactor:
    val in: Input[Int]^ = input[Int]
    val seen: Output[Int]^ = output[Int]
    reaction(in).effects(seen)(seen.set(in.get))

  // Ticks every 10 ms and waits on its link (maxwait forever); requests stop at its 100 ms tick.
  // The idle sender never ends on its own, so without a fresh horizon the receiver blocks for good:
  // the run ends only if every tick got its horizon, however loaded the machine is.
  final class StoppingSink extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val ticks: Output[Long]^ = output[Long]
    reaction(t).effects(ticks) {
      val ms = elapsed.toNanos / 1000000L
      ticks.set(ms)
      if ms >= 100 then requestStop()
    }
    reaction(in)(())

  final class IdlePhysicalTicking(c: Coordination) extends Federation(c):
    val p: Federate[IdlePhysical] = federate[IdlePhysical](IdlePhysical())
    val s: Federate[StoppingSink] = federate[StoppingSink](StoppingSink())
    link(p.out(_.out), s.in(_.in))

  final class IdlePhysicalQuiet(c: Coordination) extends Federation(c):
    val p: Federate[IdlePhysical] = federate[IdlePhysical](IdlePhysical())
    val s: Federate[Quiet] = federate[Quiet](Quiet())
    link(p.out(_.out), s.in(_.in))

  // A watchdog of 5 ms, restarted every 10 ms; its handler takes 8 ms; its expiry reaction writes
  // the linked output. While the handler runs, the federate's NET must not pass the expiry.
  final class SlowWatchdog extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val wd: Watchdog^ = watchdog(5.ms)(sleep(8.ms))
    reaction(t).effects(wd)(wd.start())
    reaction(wd).effects(out)(out.set(1))

  final class WatchdogNet(c: Coordination) extends Federation(c):
    val w: Federate[SlowWatchdog] = federate[SlowWatchdog](SlowWatchdog())
    val s: Federate[FedPrograms.FedSink] = federate[FedPrograms.FedSink](FedPrograms.FedSink(1.ms))
    link(w.out(_.out), s.in(_.in))

  final class Merge extends Reactor:
    val in1: Input[Int]^ = input[Int]
    val in2: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val got: Output[Int]^ = output[Int]
    reaction(in1).effects(out)(out.set(in1.get))
    reaction(in2).effects(got)(got.set(in2.get))

  final class SourcedLoop(c: Coordination) extends Federation(c):
    val src: Federate[FedPrograms.Source] = federate[FedPrograms.Source](FedPrograms.Source(10.ms, 6))
    val m: Federate[Merge] = federate[Merge](Merge())
    val d: Federate[FedPrograms.FedDoubler] = federate[FedPrograms.FedDoubler](FedPrograms.FedDoubler())
    link(src.out(_.out), m.in(_.in1))
    link(m.out(_.out), d.in(_.in))
    link(d.out(_.out), m.in(_.in2))
