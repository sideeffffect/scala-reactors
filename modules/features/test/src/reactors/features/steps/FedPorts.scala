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

  /** As [[StopSender]], but at 1 us, microstep `slowAt`, it sleeps 50 ms before it sends; it
    * requests stop at 1 us only when `stop`.
    */
  final class SlowStopSender(slowAt: Long, stop: Boolean) extends Reactor:
    val out = output[Int]
    val t = timer(Duration.Zero, 1.us)
    val act = logicalAction[Unit]()
    reaction(t, act).effects(out, act) {
      if elapsed == 1.us && tag.microstep == slowAt then sleep(50.ms)
      out.set(42)
      if tag.microstep == 0 then act.schedule(())
      if stop && elapsed == 1.us then requestStop()
    }

  final class GotReceiver extends Reactor:
    val in = input[Int]
    val got = output[Int]
    reaction(in).effects(got)(got.set(in.get))

  /** reactor-c waits 0 for unknown inputs at a stop tag from a stop request (microstep > 0): the
    * value sent 50 ms late at (1 us, 1) is lost there. A stop tag from the timeout keeps the wait.
    */
  final class SlowStop(c: Coordination, slowAt: Long, stop: Boolean) extends Federation(c):
    val sender = federate(SlowStopSender(slowAt, stop))
    val receiver = federate(GotReceiver())
    link(sender.out(_.out), receiver.in(_.in))

  final class SlowStopTwin(slowAt: Long, stop: Boolean) extends Reactor:
    val sender = child(SlowStopSender(slowAt, stop))
    val receiver = child(GotReceiver())
    connect(sender.out, receiver.in)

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
    reaction(trigger)
      .effects(out)(out.set(42))
      .tardy(throw IllegalStateException(s"STP violation at Pi at $tag"))

  /** `stopAfter`: requests stop after that many rounds (None: never). */
  final class Gather(minDelay: Duration = Duration.Zero, stopAfter: Option[Int] = Some(5))
      extends Reactor:
    val in0 = input[Int]
    val in1 = input[Int]
    val in2 = input[Int]
    val in3 = input[Int]
    val next = output[Boolean]
    val a = logicalAction[Unit](minDelay)
    val count = state(0)
    val rounds = output[Int]
    reaction(startup, a).effects(next)(next.set(true))
    reaction(in0, in1, in2, in3)
      .effects(a, rounds) {
        if !(in0.isPresent && in1.isPresent && in2.isPresent && in3.isPresent) then
          throw IllegalStateException(s"missing input at $tag")
        count.update(_ + 1)
        rounds.set(count.get)
        if stopAfter.exists(count.get >= _) then requestStop()
        a.schedule(())
      }
      .tardy(throw IllegalStateException(s"STP violation at Gather at $tag"))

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

  // Tardy handlers at two levels (reactor-c `_lf_worker_handle_STP_violation_for_reaction`,
  // `schedule_output_reactions`): a one-shot message for (10 ms, 0) that comes 50 ms late to a
  // federate with maxwait 0 is tardy there; the outer reaction forwards it to an inner reactor.

  /** Forwards its input to an inner [[InnerReceiver]]; with or without its own tardy handler. */
  final class Outer(handler: Boolean) extends Reactor:
    val in = input[Int]
    val receiver = child(InnerReceiver())
    val late = output[String]
    private val r = reaction(in).effects(receiver.in, late)(receiver.in.set(in.get))
    if handler then
      r.tardy {
        receiver.in.set(in.get)
        late.set(s"${in.get} intended ${intended(in)}")
      }
    // Brings the federate to (10 ms, 0) (upstream: "force advancement of logical time").
    val t = timer(10.ms)
    reaction(t) {}

  final class TwoLevelTardy(c: Coordination, k: Knobs, handler: Boolean) extends Federation(c):
    val src = federate(OneShot())
    val sink = federate(Outer(handler), maxwait = k.maxwait)
    link(src.out(_.out), sink.in(_.in))

  // Physical links (LF `~>`).

  /** lib/Count.lf and DistributedCountPhysical.lf's Count: a timer at `offset`, then every `period`
    * (None: once).
    */
  final class Count(offset: Duration, period: Option[Duration], first: Int) extends Reactor:
    val out = output[Int]
    val t = timer(offset, period.getOrElse(Duration.Zero))
    val n = state(first)
    reaction(t).effects(out) {
      out.set(n.get)
      n.update(_ + 1)
    }

  final class Print(stopOnReceive: Boolean) extends Reactor:
    val in = input[Int]
    val got = output[Int]
    reaction(in).effects(got) {
      got.set(in.get)
      if stopOnReceive then requestStop()
    }

  // DistributedCountPhysical.lf: timer(200 ms, 1 s), timeout 1 s (here 20 ms; timeout 1 s).
  final class DistributedCountPhysical(c: Coordination) extends Federation(c):
    val c0 = federate(Count(20.ms, Some(1.sec), 0))
    val p = federate(Print(stopOnReceive = false))
    linkPhysical(c0.out(_.out), p.in(_.in))

  // DistributedCountPhysicalAfterDelay.lf: one value at 200 ms, `~> after 400 ms`; the receiver
  // stops on receipt (here 20 ms and 40 ms).
  final class DistributedCountPhysicalAfterDelay(c: Coordination) extends Federation(c):
    val c0 = federate(Count(20.ms, None, 1))
    val p = federate(Print(stopOnReceive = true))
    linkPhysical(c0.out(_.out), p.in(_.in), after = Some(40.ms))

  final class Ping(count: Int) extends Reactor:
    val receive = input[Int]
    val send = output[Int]
    val serve = logicalAction[Unit]()
    val left = state(count)
    reaction(startup, serve).effects(send) {
      send.set(left.get)
      left.update(_ - 1)
    }
    reaction(receive).effects(serve) {
      if left.get > 0 then serve.schedule(()) else requestStop()
    }

  final class Pong(expected: Int) extends Reactor:
    val receive = input[Int]
    val send = output[Int]
    val count = state(0)
    val got = output[Int]
    reaction(receive).effects(send, got) {
      count.update(_ + 1)
      got.set(receive.get)
      send.set(receive.get)
      if count.get == expected then requestStop()
    }

  // PingPongDistributedPhysical.lf: count 10, both links `~>`.
  final class PingPongDistributedPhysical(c: Coordination) extends Federation(c):
    val ping = federate(Ping(10))
    val pong = federate(Pong(10))
    linkPhysical(ping.out(_.send), pong.in(_.receive))
    linkPhysical(pong.out(_.send), ping.in(_.receive))

  final class Clock(period: Duration) extends Reactor:
    val y = output[Int]
    val t = timer(Duration.Zero, period)
    val count = state(0)
    reaction(t).effects(y) {
      count.update(_ + 1)
      y.set(count.get)
    }

  // DecentralizedP2PUnbalancedTimeoutPhysical.lf: a 10 us clock, timeout 1 ms, `~>`.
  final class DecentralizedP2PUnbalancedTimeoutPhysical(c: Coordination) extends Federation(c):
    val c0 = federate(Clock(10.us))
    val d = federate(Print(stopOnReceive = false))
    linkPhysical(c0.out(_.y), d.in(_.in))

  // Keepalive (lfc `FedGenerator`): a federate with an empty queue waits for input. The source's
  // physical action fires from a thread 50 ms after the start; both federates are idle then (their
  // queues emptied after the startup tag). The 50 ms is no correctness margin: a federate that
  // starved ended within microseconds of its startup tag, so the value was lost and the scenario
  // failed; with keepalive it passes however late the thread runs.
  final class LateSource extends Reactor:
    val out = output[Int]
    val a = physicalAction[Int]()
    reaction(startup) {
      val h = a.handle
      val th = Thread { () =>
        Thread.sleep(50)
        h.schedule(7)
      }
      th.setDaemon(true)
      th.start()
    }
    reaction(a).effects(out)(out.set(a.get))

  final class LateSender(c: Coordination) extends Federation(c):
    val src = federate(LateSource())
    val sink = federate(Print(stopOnReceive = true))
    link(src.out(_.out), sink.in(_.in))

  // DistributedLoopedPhysicalAction.lf: a logical link fed from a physical action; bursts of 10
  // values with a 550 ms break, timeout 1 s (here 55 ms, 100 ms).
  final class PhysicalLoopedSender(breakAfter: Int = 10, breakInterval: Duration = 55.ms)
      extends Reactor:
    val out = output[Int]
    val act = physicalAction[Unit]()
    val sent = state(0)
    val log = output[Int]
    reaction(startup, act).effects(act, out, log) {
      out.set(sent.get)
      log.set(sent.get)
      sent.update(_ + 1)
      if sent.get < breakAfter then act.schedule(())
      else
        sent.set(0)
        act.schedule((), breakInterval)
    }

  final class PhysicalLoopedReceiver(breakAfter: Int = 10) extends Reactor:
    val in = input[Int]
    val t = timer(Duration.Zero, 10.ms)
    val received = state(0)
    val total = state(0)
    val breaks = state(0)
    val summary = output[String]
    val got = output[Int]
    reaction(in).effects(got) {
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
    reaction(shutdown).effects(summary)(summary.set(s"${breaks.get} breaks ${total.get} messages"))

  final class DistributedLoopedPhysicalAction(c: Coordination) extends Federation(c):
    val sender = federate(PhysicalLoopedSender())
    val receiver = federate(PhysicalLoopedReceiver())
    link(sender.out(_.out), receiver.in(_.in))

  // DecentralizedLagging.lf: as DecentralizedMicrosteps, but Gather has maxwait 0, a 10 ns
  // logical action and absent_after forever on its inputs; timeout 40 ns.
  final class DecentralizedLagging(c: Coordination) extends Federation(c):
    val p0 = federate(Pi())
    val p1 = federate(Pi())
    val p2 = federate(Pi())
    val p3 = federate(Pi())
    val g = federate(Gather(10.ns, None), maxwait = Some(Duration.Zero))
    link(p0.out(_.out), g.in(_.in0), absentAfter = Duration.Forever)
    link(p1.out(_.out), g.in(_.in1), absentAfter = Duration.Forever)
    link(p2.out(_.out), g.in(_.in2), absentAfter = Duration.Forever)
    link(p3.out(_.out), g.in(_.in3), absentAfter = Duration.Forever)
    Vector(p0, p1, p2, p3).foreach(p => link(g.out(_.next), p.in(_.trigger)))

  final class DecentralizedLaggingTwin extends Reactor:
    val p0 = child(Pi())
    val p1 = child(Pi())
    val p2 = child(Pi())
    val p3 = child(Pi())
    val g = child(Gather(10.ns, None))
    connect(p0.out, g.in0)
    connect(p1.out, g.in1)
    connect(p2.out, g.in2)
    connect(p3.out, g.in3)
    Vector(p0, p1, p2, p3).foreach(p => connect(g.next, p.trigger))

  // MultipleSTP.lf: one output linked to two inputs, each with `absent_after(20 ms)` and a tardy
  // handler; timeout 1 s (here 100 ms).
  final class Sensor extends Reactor:
    val y = output[Int]
    reaction(startup).effects(y)(y.set(42))

  final class TwoInputPrint extends Reactor:
    val x = input[Int]
    val z = input[Int]
    val gotX = output[Int]
    val gotZ = output[Int]
    val late = output[String]
    reaction(x).effects(gotX, late)(gotX.set(x.get)).tardy(late.set("x"))
    reaction(z).effects(gotZ, late)(gotZ.set(z.get)).tardy(late.set("z"))

  final class MultipleSTP(c: Coordination) extends Federation(c):
    val s0 = federate(Sensor())
    val p = federate(TwoInputPrint())
    link(s0.out(_.y), p.in(_.x), absentAfter = 20.ms)
    link(s0.out(_.y), p.in(_.z), absentAfter = 20.ms)

  // STPParameter.lf: Count (1 s period) into a receiver with STA 500 ms and a 1 s timer;
  // TestCount expects 1..6 by the 5 s timeout (here 10 ms, 50 ms, 50 ms).
  final class PrintTimer extends Reactor:
    val in = input[Int]
    val t = timer(Duration.Zero, 10.ms)
    val got = output[Int]
    reaction(t) {}
    reaction(in).effects(got)(got.set(in.get))

  final class STPParameter(c: Coordination) extends Federation(c):
    val c0 = federate(Count(Duration.Zero, Some(10.ms), 1))
    val p = federate(PrintTimer(), maxwait = Some(50.ms))
    link(c0.out(_.out), p.in(_.in))

  // DecentralizedP2PSTPViolation.lf: `@maxwait(0)` Platform a <-> Delay d (sleeps 250 ms, maxwait
  // forever); every reply comes late to a and its tardy handler checks the sequence (upstream a
  // 500 ms period; here 100 ms and a 20 ms sleep, so a reply lands in its own period under load).
  final class Platform(period: Duration) extends Reactor:
    val in = input[Int]
    val out = output[Int]
    val t = timer(period, period)
    val count = state(0)
    val expected = state(0)
    val got = output[Int]
    val late = output[String]
    reaction(t).effects(out) {
      out.set(count.get)
      count.update(_ + 1)
    }
    private def check(v: Int)(using ReactionContext): Unit =
      if v != expected.get then throw IllegalStateException(s"expected ${expected.get}, got $v")
      expected.update(_ + 1)
    reaction(in)
      .effects(got, late) {
        check(in.get)
        got.set(in.get)
      }
      .tardy {
        check(in.get)
        late.set(s"${in.get} intended ${intended(in)}")
      }

  final class Delay(sleep: Duration) extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(in)
      .effects(out) {
        Thread.sleep(sleep.toNanos / 1000000L)
        out.set(in.get)
      }
      .tardy {
        Thread.sleep(sleep.toNanos / 1000000L)
        out.set(in.get)
      }

  final class DecentralizedP2PSTPViolation(c: Coordination) extends Federation(c):
    val a = federate(Platform(100.ms), maxwait = Some(Duration.Zero))
    val d = federate(Delay(20.ms))
    link(a.out(_.out), d.in(_.in))
    link(d.out(_.out), a.in(_.in))

  // StpViolation.lf: two federates, each a Wrapper around R, whose physical action fires from a
  // thread every 100 ms, 10 times; R's output goes to the other federate, whose Wrapper forwards
  // it into its R; timeout 2 s (here 10 ms and 1 s, see the scenario). Centralized.
  final class R extends Reactor:
    val out = output[Int]
    val in = input[Int]
    val a = physicalAction[Int]()
    val t = timer(Duration.Zero, 10.ms)
    val received = state(0)
    val count = output[Int]
    reaction(startup) {
      val h = a.handle
      val th = Thread(() =>
        for i <- 0 until 10 do
          Thread.sleep(10)
          h.schedule(i)
      )
      th.setDaemon(true)
      th.start()
    }
    reaction(a).effects(out)(out.set(a.get))
    reaction(t) {}
    reaction(in)(received.update(_ + 1))
    reaction(shutdown).effects(count)(count.set(received.get))

  final class Wrapper extends Reactor:
    val out = output[Int]
    val in = input[Int]
    val r = child(R())
    connect(r.out, out)
    reaction(in).effects(r.in)(r.in.set(0))

  final class StpViolation(c: Coordination) extends Federation(c):
    val r0 = federate(Wrapper())
    val r1 = federate(Wrapper())
    link(r0.out(_.out), r1.in(_.in))
    link(r1.out(_.out), r0.in(_.in))

  // StopAtShutdown.lf: both federates request stop in their shutdown reactions; the run still
  // ends at the timeout (2 s; here 20 ms, the timer at 10 ms).
  final class StopA extends Reactor:
    val in = input[Int]
    val got = output[Int]
    reaction(in).effects(got)(got.set(in.get))
    reaction(shutdown)(requestStop())

  final class StopB extends Reactor:
    val out = output[Int]
    val t = timer(10.ms)
    reaction(t).effects(out)(out.set(1))
    reaction(shutdown)(requestStop())

  final class StopAtShutdown(c: Coordination) extends Federation(c):
    val a = federate(StopA())
    val b = federate(StopB())
    link(b.out(_.out), a.in(_.in))

  final class StopAtShutdownTwin extends Reactor:
    val a = child(StopA())
    val b = child(StopB())
    connect(b.out, a.in)

  // PingPongDistributed.lf: PingPongDistributedPhysical with logical links.
  final class PingPongDistributed(c: Coordination) extends Federation(c):
    val ping = federate(Ping(10))
    val pong = federate(Pong(10))
    link(ping.out(_.send), pong.in(_.receive))
    link(pong.out(_.send), ping.in(_.receive))

  final class PingPongDistributedTwin extends Reactor:
    val ping = child(Ping(10))
    val pong = child(Pong(10))
    connect(ping.send, pong.receive)
    connect(pong.send, ping.receive)

  // DisconnectedInput.lf: a <-> b, but a has no reaction to its input; timeout 100 ms.
  final class DisA extends Reactor:
    val in = input[Int]
    val out = output[Int]
    val t = timer(Duration.Zero, 25.ms)
    reaction(t).effects(out)(out.set(42))

  final class DisB extends Reactor:
    val in = input[Int]
    val out = output[Int]
    val got = output[Int]
    reaction(in).effects(out, got) {
      got.set(in.get)
      out.set(in.get)
    }

  final class DisconnectedInput(c: Coordination, k: Knobs) extends Federation(c):
    val a = federate(DisA(), maxwait = k.maxwait)
    val b = federate(DisB())
    link(a.out(_.out), b.in(_.in))
    link(b.out(_.out), a.in(_.in))

  final class DisconnectedInputTwin extends Reactor:
    val a = child(DisA())
    val b = child(DisB())
    connect(a.out, b.in)
    connect(b.out, a.in)

  // Federation × deadline priority (Engine `ready`, `headLevel`): in federate `r`, `b.r` (level 1,
  // deadline 100 s, reads the link) runs before the independent `a.r` (level 0, no deadline), as
  // LF DeadlineInherited.lf; it sees the shared counter at 0 only then. It must also wait for the
  // link, read at its level, before it runs: `got` is the sender's value at every tag.
  final class PrioSender extends Reactor:
    val out = output[Int]
    val t = timer(Duration.Zero, 100.ms)
    val n = state(0)
    reaction(t).effects(out) {
      n.update(_ + 1)
      out.set(n.get)
    }

  final class PrioReceiver extends Reactor:
    val in = input[Int]
    private var shared = 0
    final class NoDeadline extends Reactor:
      val t = timer(Duration.Zero, 100.ms)
      reaction(t)(shared += 1)
    final class WithDeadline extends Reactor:
      val in = input[Int]
      val t = timer(Duration.Zero, 100.ms)
      val seen = output[Int]
      val got = output[Int]
      reaction(t)(())
      reaction(t, in)
        .effects(seen, got) {
          seen.set(shared)
          shared -= 1
          got.set(in.get)
        }
        .deadline(100.sec)(())
    val a = child(NoDeadline())
    val b = child(WithDeadline())
    connect(in, b.in)

  final class DeadlinePriorityFederation(c: Coordination) extends Federation(c):
    val s = federate(PrioSender())
    val r = federate(PrioReceiver())
    link(s.out(_.out), r.in(_.in))

  final class DeadlinePriorityFederationTwin extends Reactor:
    val s = child(PrioSender())
    val r = child(PrioReceiver())
    connect(s.out, r.in)

  // For the RTI fed by hand: src -> m, and m <-> d without delays (a zero-delay cycle with an
  // upstream outside it).

  // reactor-c `bounded_NET`: a physical action with min delay 30 ms. `toOutput`: its reaction
  // writes the federate's linked output; else only a local port (no path to an output).
  final class Sensed(toOutput: Boolean) extends Reactor:
    val out = output[Int]
    val local = output[Int]
    val a = physicalAction[Int](minDelay = 30.ms)
    if toOutput then reaction(a).effects(out)(out.set(a.get))
    else reaction(a).effects(local)(local.set(a.get))

  final class PhysicalNet(c: Coordination, toOutput: Boolean) extends Federation(c):
    val p = federate(Sensed(toOutput))
    val s = federate(FedPrograms.FedSink(10.ms))
    link(p.out(_.out), s.in(_.in))

  // Pull on demand: a physical action without min delay that is never scheduled; its reaction
  // writes the linked output, so the sender's horizon (NET) follows its clock.
  final class IdlePhysical extends Reactor:
    val out = output[Int]
    val a = physicalAction[Int]()
    reaction(a).effects(out)(out.set(a.get))

  // A receiver that never waits on its link: no timer, only the input.
  final class Quiet extends Reactor:
    val in = input[Int]
    val seen = output[Int]
    reaction(in).effects(seen)(seen.set(in.get))

  // Ticks every 10 ms and waits on its link (maxwait forever); requests stop at its 100 ms tick.
  // The idle sender never ends on its own, so without a fresh horizon the receiver blocks for good:
  // the run ends only if every tick got its horizon, however loaded the machine is.
  final class StoppingSink extends Reactor:
    val in = input[Int]
    val t = timer(Duration.Zero, 10.ms)
    val ticks = output[Long]
    reaction(t).effects(ticks) {
      val ms = elapsed.toNanos / 1000000L
      ticks.set(ms)
      if ms >= 100 then requestStop()
    }
    reaction(in)(())

  final class IdlePhysicalTicking(c: Coordination) extends Federation(c):
    val p = federate(IdlePhysical())
    val s = federate(StoppingSink())
    link(p.out(_.out), s.in(_.in))

  final class IdlePhysicalQuiet(c: Coordination) extends Federation(c):
    val p = federate(IdlePhysical())
    val s = federate(Quiet())
    link(p.out(_.out), s.in(_.in))

  // A watchdog of 5 ms, restarted every 10 ms; its handler takes 8 ms; its expiry reaction writes
  // the linked output. While the handler runs, the federate's NET must not pass the expiry.
  final class SlowWatchdog extends Reactor:
    val out = output[Int]
    val t = timer(Duration.Zero, 10.ms)
    val wd = watchdog(5.ms)(Thread.sleep(8))
    reaction(t).effects(wd)(wd.start())
    reaction(wd).effects(out)(out.set(1))

  final class WatchdogNet(c: Coordination) extends Federation(c):
    val w = federate(SlowWatchdog())
    val s = federate(FedPrograms.FedSink(1.ms))
    link(w.out(_.out), s.in(_.in))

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
