package reactors.features.steps

import reactors.*

/** Federations ported from the LF test suite (`test/C/src/federated`, the oracle). Each port has
  * the same reactors as the LF test, at the same tags; the LF checks become scenario steps.
  */
object FedPorts:

  /** The intended tag of `p`, relative to the start, as `10 ms microstep 0`. */
  private def intended[T](v: View, p: reactors.Port[T]): String =
    val t = v.intendedTag(p).get.relativeTo(v.startTime)
    s"${Duration.nanos(t.time).show} microstep ${t.microstep}"

  /** Knobs of a port: the `@maxwait` of its receiving federate (None: forever). */
  final case class Knobs(maxwait: Option[Duration] = None)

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

  /** A reaction that does nothing (LF `reaction(t) {= =}`). */
  private def idle[S](on: TriggerRef*): Reaction[S] =
    Reaction[S](on = on.toVector)((s, _) => (s, Effects.none))

  /** LF `state count: int`. */
  type CountShape[S] = Rec { val count: Int; def withCount(v: Int): S }

  // DistributedStop.lf, DistributedStopDecentralized.lf

  /** Sends 42 every microsecond and at microstep 1 (through `act`); requests stop at 1 us. */
  final class StopSender extends Stateless:
    val out = Output[Int]
    val t = Timer(Duration.Zero, 1.us)
    val act = LogicalAction[Unit]()
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def actions = Vector(act)
    override def reactions = Vector(
      Reaction[S](on = Vector(t, act), effects = Vector(out, act)) { (s, v) =>
        (
          s,
          (out := 42) ++ Effects.when(v.tag.microstep == 0)(act.scheduled(())) ++
            Effects.when(v.elapsed == 1.us)(Effects.stop)
        )
      }
    )

  /** Requests stop when it receives at 1 us. */
  final class StopReceiver extends Stateless:
    val in = Input[Int]
    val got = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got)) { (s, v) =>
        (s, (got := v.get(in)) ++ Effects.when(v.elapsed == 1.us)(Effects.stop))
      }
    )

  /** As [[StopSender]]; its reaction `send` takes 50 ms at one microstep of 1 us (the cost
    * [[slowSend]] gives it) before it sends; it requests stop at 1 us only when `stop`.
    */
  final class SlowStopSender(stop: Boolean) extends Stateless:
    val out = Output[Int]
    val t = Timer(Duration.Zero, 1.us)
    val act = LogicalAction[Unit]()
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def actions = Vector(act)
    override def reactions = Vector(
      Reaction[S](on = Vector(t, act), effects = Vector(out, act)) { (s, v) =>
        (
          s,
          (out := 42) ++ Effects.when(v.tag.microstep == 0)(act.scheduled(())) ++
            Effects.when(stop && v.elapsed == 1.us)(Effects.stop)
        )
      }.named("send")
    )

  /** `sender.send` of [[SlowStopSender]] takes 50 ms at (1 us, `slowAt`). */
  def slowSend(slowAt: Long): BodyTime =
    costOf(".sender.send", 50.ms, _ == Tag(1.us.toNanos, slowAt))

  final class GotReceiver extends Stateless:
    val in = Input[Int]
    val got = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) => (s, got := v.get(in)))
    )

  /** reactor-c waits 0 for unknown inputs at a stop tag from a stop request (microstep > 0): the
    * value sent 50 ms late at (1 us, 1) is lost there. A stop tag from the timeout keeps the wait.
    */
  final class SlowStop(c: Coordination, stop: Boolean) extends Federation(c):
    val sender = Federate(SlowStopSender(stop))
    val receiver = Federate(GotReceiver())
    override def children = Vector(sender, receiver)
    override def connections = Vector(Federation.link(sender.out(_.out), receiver.in(_.in)))

  final class SlowStopTwin(stop: Boolean) extends Stateless:
    val sender = Child(SlowStopSender(stop))
    val receiver = Child(GotReceiver())
    override def children = Vector(sender, receiver)
    override def connections = Vector(sender(_.out) ~> receiver(_.in))

  final class DistributedStop(c: Coordination) extends Federation(c):
    val sender = Federate(StopSender())
    val receiver = Federate(StopReceiver())
    override def children = Vector(sender, receiver)
    override def connections = Vector(Federation.link(sender.out(_.out), receiver.in(_.in)))

  final class DistributedStopTwin extends Stateless:
    val sender = Child(StopSender())
    val receiver = Child(StopReceiver())
    override def children = Vector(sender, receiver)
    override def connections = Vector(sender(_.out) ~> receiver(_.in))

  // DistributedStopZero.lf, DistributedStopZeroDecentralized.lf

  /** Sends 42 every microsecond; requests stop at (0, 0). */
  final class ZeroSender extends Stateless:
    val out = Output[Int]
    val t = Timer(Duration.Zero, 1.us)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out)) { (s, v) =>
        val first = v.tag.time == v.startTime && v.tag.microstep == 0
        (s, (out := 42) ++ Effects.when(first)(Effects.stop))
      }
    )

  /** Requests stop when it receives at (0, 0). */
  final class ZeroReceiver extends Stateless:
    val in = Input[Int]
    val got = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got)) { (s, v) =>
        val first = v.tag.time == v.startTime && v.tag.microstep == 0
        (s, (got := v.get(in)) ++ Effects.when(first)(Effects.stop))
      }
    )

  final class DistributedStopZero(c: Coordination) extends Federation(c):
    val sender = Federate(ZeroSender())
    val receiver = Federate(ZeroReceiver())
    override def children = Vector(sender, receiver)
    override def connections = Vector(Federation.link(sender.out(_.out), receiver.in(_.in)))

  final class DistributedStopZeroTwin extends Stateless:
    val sender = Child(ZeroSender())
    val receiver = Child(ZeroReceiver())
    override def children = Vector(sender, receiver)
    override def connections = Vector(sender(_.out) ~> receiver(_.in))

  // lib/LoopedActionSender.lf, DistributedLoopedAction.lf: 10 values in superdense time, then a
  // break (400 ms upstream, 40 ms here).

  final class LoopedSender(breakAfter: Int = 10, breakInterval: Duration = 40.ms) extends Reactor:
    type S <: Rec { val sent: Int; def withSent(v: Int): S }
    def initial: S = Rec.of[S](sent = 0)
    val out = Output[Int]
    val act = LogicalAction[Unit]()
    override def outputs = Vector(out)
    override def actions = Vector(act)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup, act), effects = Vector(act, out)) { (s, _) =>
        val sent = s.sent + 1
        if sent < breakAfter then (s.withSent(sent), (out := s.sent) ++ act.scheduled(()))
        else (s.withSent(0), (out := s.sent) ++ act.scheduled((), breakInterval))
      }
    )

  /** Records what it receives (`got`) and, in its tardy handler, the intended tag (`late`). */
  final class LoopedReceiver extends Stateless:
    val in = Input[Int]
    val t = Timer(Duration.Zero, 10.ms)
    val got = Output[Int]
    val late = Output[String]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(got, late)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got, late))((s, v) => (s, got := v.get(in)))
        .tardy((s, v) => (s, late := s"${v.get(in)} intended ${intended(v, in)}")),
      idle[S](t)
    )

  final class DistributedLoopedAction(c: Coordination, k: Knobs) extends Federation(c):
    val sender = Federate(LoopedSender())
    val receiver = Federate(LoopedReceiver(), maxwait = k.maxwait)
    override def children = Vector(sender, receiver)
    override def connections = Vector(Federation.link(sender.out(_.out), receiver.in(_.in)))

  final class DistributedLoopedActionTwin extends Stateless:
    val sender = Child(LoopedSender())
    val receiver = Child(LoopedReceiver())
    override def children = Vector(sender, receiver)
    override def connections = Vector(sender(_.out) ~> receiver(_.in))

  // DistributedLoopedActionDecentralized.lf: the outer reaction's tardy handler handles a tardy
  // message and forwards the value; the inner reaction runs its body, not its tardy handler.

  final class InnerReceiver extends Stateless:
    val in = Input[Int]
    val got = Output[Int]
    val late = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(got, late)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got, late))((s, v) => (s, got := v.get(in)))
        .tardy((s, v) => (s, late := s"${v.get(in)} passed down"))
    )

  final class StpReceiver extends Stateless:
    val in = Input[Int]
    val receiver = Child(InnerReceiver())
    val t = Timer(Duration.Zero, 10.ms)
    val late = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(late)
    override def timers = Vector(t)
    override def children = Vector(receiver)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(receiver(_.in), late))((s, v) =>
        (s, receiver(_.in) := v.get(in))
      ).tardy { (s, v) =>
        (s, (receiver(_.in) := v.get(in)) ++ (late := s"${v.get(in)} intended ${intended(v, in)}"))
      },
      idle[S](t)
    )

  final class DistributedLoopedActionDecentralized(c: Coordination, k: Knobs) extends Federation(c):
    val sender = Federate(LoopedSender())
    val stpReceiver = Federate(StpReceiver(), maxwait = k.maxwait)
    override def children = Vector(sender, stpReceiver)
    override def connections = Vector(Federation.link(sender.out(_.out), stpReceiver.in(_.in)))

  final class DistributedLoopedActionDecentralizedTwin extends Stateless:
    val sender = Child(LoopedSender())
    val stpReceiver = Child(StpReceiver())
    override def children = Vector(sender, stpReceiver)
    override def connections = Vector(sender(_.out) ~> stpReceiver(_.in))

  // DecentralizedMicrosteps.lf: a zero-delay cycle Gather -> 4 x Pi -> Gather that advances one
  // microstep per round; Gather requests stop after 5 rounds.

  final class Pi extends Stateless:
    val trigger = Input[Boolean]
    val out = Output[Int]
    override def inputs = Vector(trigger)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(trigger), effects = Vector(out))((s, _) => (s, out := 42))
        .tardy((_, v) => throw IllegalStateException(s"STP violation at Pi at ${v.tag}"))
    )

  /** `stopAfter`: requests stop after that many rounds (None: never). */
  final class Gather(minDelay: Duration = Duration.Zero, stopAfter: Option[Int] = Some(5))
      extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 0)
    val in0 = Input[Int]
    val in1 = Input[Int]
    val in2 = Input[Int]
    val in3 = Input[Int]
    val next = Output[Boolean]
    val a = LogicalAction[Unit](minDelay)
    val rounds = Output[Int]
    override def inputs = Vector(in0, in1, in2, in3)
    override def outputs = Vector(next, rounds)
    override def actions = Vector(a)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup, a), effects = Vector(next))((s, _) => (s, next := true)),
      Reaction[S](on = Vector(in0, in1, in2, in3), effects = Vector(a, rounds)) { (s, v) =>
        if !Vector(in0, in1, in2, in3).forall(v.present(_)) then
          throw IllegalStateException(s"missing input at ${v.tag}")
        val c = s.count + 1
        (
          s.withCount(c),
          (rounds := c) ++ Effects.when(stopAfter.exists(c >= _))(Effects.stop) ++
            a.scheduled(())
        )
      }.tardy((_, v) => throw IllegalStateException(s"STP violation at Gather at ${v.tag}"))
    )

  /** The four links of a [[Gather]] and the four back to its [[Pi]]s. */
  private def gatherLinks(
      ps: Vector[Federate[Pi]],
      g: Federate[Gather],
      in: Duration,
      back: Duration
  ): Vector[Connection] =
    val ins = Vector[Gather => Input[Int]](_.in0, _.in1, _.in2, _.in3)
    ps.zip(ins).map((p, i) => Federation.link(p.out(_.out), g.in(i), absentAfter = in)) ++
      ps.map(p => Federation.link(g.out(_.next), p.in(_.trigger), absentAfter = back))

  /** The connections of a [[Gather]] and its [[Pi]]s without federates. */
  private def gatherTwinConnections(
      ps: Vector[Child.One[Pi]],
      g: Child.One[Gather]
  ): Vector[Connection] =
    val ins = Vector[Gather => Input[Int]](_.in0, _.in1, _.in2, _.in3)
    ps.zip(ins).map((p, i) => p(_.out) ~> g(i)) ++ ps.map(p => g(_.next) ~> p(_.trigger))

  final class DecentralizedMicrosteps(c: Coordination, k: Knobs) extends Federation(c):
    val p0 = Federate(Pi())
    val p1 = Federate(Pi())
    val p2 = Federate(Pi())
    val p3 = Federate(Pi())
    val g = Federate(Gather(), maxwait = k.maxwait)
    override def children = Vector(p0, p1, p2, p3, g)
    override def connections = gatherLinks(Vector(p0, p1, p2, p3), g, 30.sec, 30.sec)

  final class DecentralizedMicrostepsTwin extends Stateless:
    val p0 = Child(Pi())
    val p1 = Child(Pi())
    val p2 = Child(Pi())
    val p3 = Child(Pi())
    val g = Child(Gather())
    override def children = Vector(p0, p1, p2, p3, g)
    override def connections = gatherTwinConnections(Vector(p0, p1, p2, p3), g)

  // A tardy message for (10 ms, 0) that arrives while the receiver is at (10 ms, 1): the tags
  // differ only in the microstep (reactor-c compares whole tags, `lf_tag_compare`).

  final class OneShot extends Stateless:
    val out = Output[Int]
    val t = Timer(10.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s, out := 7))
    )

  /** At 10 ms: three microsteps of 100 ms of work each (`work`, the cost [[busyWork]] gives it);
    * records tardy inputs.
    */
  final class BusySink extends Stateless:
    val in = Input[Int]
    val t = Timer(10.ms)
    val act = LogicalAction[Unit]()
    val got = Output[Int]
    val late = Output[String]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def actions = Vector(act)
    override def outputs = Vector(got, late)
    override def reactions = Vector(
      Reaction[S](on = Vector(t, act), effects = Vector(act)) { (s, v) =>
        (s, Effects.when(v.tag.microstep < 2)(act.scheduled(())))
      }.named("work"),
      Reaction[S](on = Vector(in), effects = Vector(got, late))((s, v) => (s, got := v.get(in)))
        .tardy((s, v) => (s, late := s"${v.get(in)} intended ${intended(v, in)}"))
    )

  /** `sink.work` of [[BusySink]] takes 100 ms. */
  val busyWork: BodyTime = costOf(".sink.work", 100.ms)

  final class BusyMicrosteps(c: Coordination, k: Knobs) extends Federation(c):
    val src = Federate(OneShot())
    val sink = Federate(BusySink(), maxwait = k.maxwait)
    override def children = Vector(src, sink)
    override def connections = Vector(Federation.link(src.out(_.out), sink.in(_.in)))

  // LoopDistributedCentralizedPrecedence.lf: a zero-delay cycle left <-> right; reaction(in) must
  // run before the second reaction(t) at every tag (period 1 s upstream, 10 ms here).

  final class Looper(incr: Int) extends Reactor:
    type S <: Rec {
      val count: Int; def withCount(v: Int): S; val received: Int; def withReceived(v: Int): S
    }
    def initial: S = Rec.of[S](count = 0, received = 0)
    val in = Input[Int]
    val out = Output[Int]
    val t = Timer(Duration.Zero, 10.ms)
    val seen = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out, seen)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) =>
        (s.withCount(s.count + incr), out := s.count)
      ),
      Reaction[S](on = Vector(in), effects = Vector(seen))((s, v) =>
        (s.withReceived(s.count), seen := v.get(in))
      ),
      Reaction[S](on = Vector(t)) { (s, _) =>
        if s.received != s.count then
          throw IllegalStateException("reaction(t) ran before reaction(in): precedence not kept")
        (s, Effects.none)
      }
    )

  final class LoopDistributedCentralizedPrecedence(c: Coordination) extends Federation(c):
    val left = Federate(Looper(1))
    val right = Federate(Looper(-1))
    override def children = Vector(left, right)
    override def connections = Vector(
      Federation.link(left.out(_.out), right.in(_.in)),
      Federation.link(right.out(_.out), left.in(_.in))
    )

  final class LoopDistributedCentralizedPrecedenceTwin extends Stateless:
    val left = Child(Looper(1))
    val right = Child(Looper(-1))
    override def children = Vector(left, right)
    override def connections = Vector(left(_.out) ~> right(_.in), right(_.out) ~> left(_.in))

  // Tardy handlers at two levels (reactor-c `_lf_worker_handle_STP_violation_for_reaction`,
  // `schedule_output_reactions`): a one-shot message for (10 ms, 0) that comes 50 ms late to a
  // federate with maxwait 0 is tardy there; the outer reaction forwards it to an inner reactor.

  /** Forwards its input to an inner [[InnerReceiver]]; with or without its own tardy handler. */
  final class Outer(handler: Boolean) extends Stateless:
    val in = Input[Int]
    val receiver = Child(InnerReceiver())
    val late = Output[String]
    // Brings the federate to (10 ms, 0) (upstream: "force advancement of logical time").
    val t = Timer(10.ms)
    override def inputs = Vector(in)
    override def outputs = Vector(late)
    override def timers = Vector(t)
    override def children = Vector(receiver)
    override def reactions =
      val r = Reaction[S](on = Vector(in), effects = Vector(receiver(_.in), late))((s, v) =>
        (s, receiver(_.in) := v.get(in))
      )
      val forward =
        if handler then
          r.tardy { (s, v) =>
            (
              s,
              (receiver(_.in) := v.get(in)) ++
                (late := s"${v.get(in)} intended ${intended(v, in)}")
            )
          }
        else r
      Vector(forward, idle[S](t))

  final class TwoLevelTardy(c: Coordination, k: Knobs, handler: Boolean) extends Federation(c):
    val src = Federate(OneShot())
    val sink = Federate(Outer(handler), maxwait = k.maxwait)
    override def children = Vector(src, sink)
    override def connections = Vector(Federation.link(src.out(_.out), sink.in(_.in)))

  // Physical links (LF `~>`).

  /** lib/Count.lf and DistributedCountPhysical.lf's Count: a timer at `offset`, then every `period`
    * (None: once).
    */
  final class Count(offset: Duration, period: Option[Duration], first: Int) extends Reactor:
    type S <: Rec { val n: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](n = first)
    val out = Output[Int]
    val t = Timer(offset, period.getOrElse(Duration.Zero))
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s.withN(s.n + 1), out := s.n))
    )

  final class Print(stopOnReceive: Boolean) extends Stateless:
    val in = Input[Int]
    val got = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) =>
        (s, (got := v.get(in)) ++ Effects.when(stopOnReceive)(Effects.stop))
      )
    )

  // DistributedCountPhysical.lf: timer(200 ms, 1 s), timeout 1 s (here 20 ms; timeout 1 s).
  final class DistributedCountPhysical(c: Coordination) extends Federation(c):
    val c0 = Federate(Count(20.ms, Some(1.sec), 0))
    val p = Federate(Print(stopOnReceive = false))
    override def children = Vector(c0, p)
    override def connections = Vector(Federation.linkPhysical(c0.out(_.out), p.in(_.in)))

  // DistributedCountPhysicalAfterDelay.lf: one value at 200 ms, `~> after 400 ms`; the receiver
  // stops on receipt (here 20 ms and 40 ms).
  final class DistributedCountPhysicalAfterDelay(c: Coordination) extends Federation(c):
    val c0 = Federate(Count(20.ms, None, 1))
    val p = Federate(Print(stopOnReceive = true))
    override def children = Vector(c0, p)
    override def connections =
      Vector(Federation.linkPhysical(c0.out(_.out), p.in(_.in), after = Some(40.ms)))

  final class Ping(count: Int) extends Reactor:
    type S <: Rec { val left: Int; def withLeft(v: Int): S }
    def initial: S = Rec.of[S](left = count)
    val receive = Input[Int]
    val send = Output[Int]
    val serve = LogicalAction[Unit]()
    override def inputs = Vector(receive)
    override def outputs = Vector(send)
    override def actions = Vector(serve)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup, serve), effects = Vector(send))((s, _) =>
        (s.withLeft(s.left - 1), send := s.left)
      ),
      Reaction[S](on = Vector(receive), effects = Vector(serve))((s, _) =>
        (s, if s.left > 0 then serve.scheduled(()) else Effects.stop)
      )
    )

  final class Pong(expected: Int) extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 0)
    val receive = Input[Int]
    val send = Output[Int]
    val got = Output[Int]
    override def inputs = Vector(receive)
    override def outputs = Vector(send, got)
    override def reactions = Vector(
      Reaction[S](on = Vector(receive), effects = Vector(send, got)) { (s, v) =>
        val c = s.count + 1
        val x = v.get(receive)
        (s.withCount(c), (got := x) ++ (send := x) ++ Effects.when(c == expected)(Effects.stop))
      }
    )

  // PingPongDistributedPhysical.lf: count 10, both links `~>`.
  final class PingPongDistributedPhysical(c: Coordination) extends Federation(c):
    val ping = Federate(Ping(10))
    val pong = Federate(Pong(10))
    override def children = Vector(ping, pong)
    override def connections = Vector(
      Federation.linkPhysical(ping.out(_.send), pong.in(_.receive)),
      Federation.linkPhysical(pong.out(_.send), ping.in(_.receive))
    )

  final class Clock(period: Duration) extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 0)
    val y = Output[Int]
    val t = Timer(Duration.Zero, period)
    override def outputs = Vector(y)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(y))((s, _) =>
        (s.withCount(s.count + 1), y := s.count + 1)
      )
    )

  // DecentralizedP2PUnbalancedTimeoutPhysical.lf: a 10 us clock, timeout 1 ms, `~>`.
  final class DecentralizedP2PUnbalancedTimeoutPhysical(c: Coordination) extends Federation(c):
    val c0 = Federate(Clock(10.us))
    val d = Federate(Print(stopOnReceive = false))
    override def children = Vector(c0, d)
    override def connections = Vector(Federation.linkPhysical(c0.out(_.y), d.in(_.in)))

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

  // Keepalive (lfc `FedGenerator`): a federate with an empty queue waits for input. The source's
  // physical action fires from a thread 50 ms after the start; both federates are idle then (their
  // queues emptied after the startup tag). The 50 ms is no correctness margin: a federate that
  // starved ended within microseconds of its startup tag, so the value was lost and the scenario
  // failed; with keepalive it passes however late the thread runs.
  final class LateSource extends Stateless:
    val out = Output[Int]
    val a = PhysicalAction[Int](source = Some(threadSource { h =>
      Thread.sleep(50)
      h.schedule(7)
    }))
    override def outputs = Vector(out)
    override def actions = Vector(a)
    override def reactions = Vector(
      Reaction[S](on = Vector(a), effects = Vector(out))((s, v) => (s, out := v.get(a)))
    )

  final class LateSender(c: Coordination) extends Federation(c):
    val src = Federate(LateSource())
    val sink = Federate(Print(stopOnReceive = true))
    override def children = Vector(src, sink)
    override def connections = Vector(Federation.link(src.out(_.out), sink.in(_.in)))

  // DistributedLoopedPhysicalAction.lf: a logical link fed from a physical action; bursts of 10
  // values with a 550 ms break, timeout 1 s (here 55 ms, 100 ms).
  final class PhysicalLoopedSender(breakAfter: Int = 10, breakInterval: Duration = 55.ms)
      extends Reactor:
    type S <: Rec { val sent: Int; def withSent(v: Int): S }
    def initial: S = Rec.of[S](sent = 0)
    val out = Output[Int]
    val act = PhysicalAction[Unit]()
    val log = Output[Int]
    override def outputs = Vector(out, log)
    override def actions = Vector(act)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup, act), effects = Vector(act, out, log)) { (s, _) =>
        val sent = s.sent + 1
        val sends = (out := s.sent) ++ (log := s.sent)
        if sent < breakAfter then (s.withSent(sent), sends ++ act.scheduled(()))
        else (s.withSent(0), sends ++ act.scheduled((), breakInterval))
      }
    )

  final class PhysicalLoopedReceiver(breakAfter: Int = 10) extends Reactor:
    type S <: Rec {
      val received: Int; def withReceived(v: Int): S; val total: Int; def withTotal(v: Int): S
      val breaks: Int; def withBreaks(v: Int): S
    }
    def initial: S = Rec.of[S](received = 0, total = 0, breaks = 0)
    val in = Input[Int]
    val t = Timer(Duration.Zero, 10.ms)
    val summary = Output[String]
    val got = Output[Int]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(summary, got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got)) { (s, v) =>
        val x = v.get(in)
        if x != s.received then throw IllegalStateException(s"expected ${s.received}, got $x")
        val received = s.received + 1
        val counted = s.withTotal(s.total + 1)
        val next =
          if received == breakAfter then counted.withBreaks(s.breaks + 1).withReceived(0)
          else counted.withReceived(received)
        (next, got := x)
      },
      idle[S](t),
      Reaction[S](on = Vector(shutdown), effects = Vector(summary))((s, _) =>
        (s, summary := s"${s.breaks} breaks ${s.total} messages")
      )
    )

  final class DistributedLoopedPhysicalAction(c: Coordination) extends Federation(c):
    val sender = Federate(PhysicalLoopedSender())
    val receiver = Federate(PhysicalLoopedReceiver())
    override def children = Vector(sender, receiver)
    override def connections = Vector(Federation.link(sender.out(_.out), receiver.in(_.in)))

  // DecentralizedLagging.lf: as DecentralizedMicrosteps, but Gather has maxwait 0, a 10 ns
  // logical action and absent_after forever on its inputs; timeout 40 ns.
  final class DecentralizedLagging(c: Coordination) extends Federation(c):
    val p0 = Federate(Pi())
    val p1 = Federate(Pi())
    val p2 = Federate(Pi())
    val p3 = Federate(Pi())
    val g = Federate(Gather(10.ns, None), maxwait = Some(Duration.Zero))
    override def children = Vector(p0, p1, p2, p3, g)
    override def connections =
      gatherLinks(Vector(p0, p1, p2, p3), g, Duration.Forever, Duration.Zero)

  final class DecentralizedLaggingTwin extends Stateless:
    val p0 = Child(Pi())
    val p1 = Child(Pi())
    val p2 = Child(Pi())
    val p3 = Child(Pi())
    val g = Child(Gather(10.ns, None))
    override def children = Vector(p0, p1, p2, p3, g)
    override def connections = gatherTwinConnections(Vector(p0, p1, p2, p3), g)

  // MultipleSTP.lf: one output linked to two inputs, each with `absent_after(20 ms)` and a tardy
  // handler; timeout 1 s (here 100 ms).
  final class Sensor extends Stateless:
    val y = Output[Int]
    override def outputs = Vector(y)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(y))((s, _) => (s, y := 42))
    )

  final class TwoInputPrint extends Stateless:
    val x = Input[Int]
    val z = Input[Int]
    val gotX = Output[Int]
    val gotZ = Output[Int]
    val late = Output[String]
    override def inputs = Vector(x, z)
    override def outputs = Vector(gotX, gotZ, late)
    override def reactions = Vector(
      Reaction[S](on = Vector(x), effects = Vector(gotX, late))((s, v) => (s, gotX := v.get(x)))
        .tardy((s, _) => (s, late := "x")),
      Reaction[S](on = Vector(z), effects = Vector(gotZ, late))((s, v) => (s, gotZ := v.get(z)))
        .tardy((s, _) => (s, late := "z"))
    )

  final class MultipleSTP(c: Coordination) extends Federation(c):
    val s0 = Federate(Sensor())
    val p = Federate(TwoInputPrint())
    override def children = Vector(s0, p)
    override def connections = Vector(
      Federation.link(s0.out(_.y), p.in(_.x), absentAfter = 20.ms),
      Federation.link(s0.out(_.y), p.in(_.z), absentAfter = 20.ms)
    )

  // STPParameter.lf: Count (1 s period) into a receiver with STA 500 ms and a 1 s timer;
  // TestCount expects 1..6 by the 5 s timeout (here 10 ms, 50 ms, 50 ms).
  final class PrintTimer extends Stateless:
    val in = Input[Int]
    val t = Timer(Duration.Zero, 10.ms)
    val got = Output[Int]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(got)
    override def reactions = Vector(
      idle[S](t),
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) => (s, got := v.get(in)))
    )

  final class STPParameter(c: Coordination) extends Federation(c):
    val c0 = Federate(Count(Duration.Zero, Some(10.ms), 1))
    val p = Federate(PrintTimer(), maxwait = Some(50.ms))
    override def children = Vector(c0, p)
    override def connections = Vector(Federation.link(c0.out(_.out), p.in(_.in)))

  // DecentralizedP2PSTPViolation.lf: `@maxwait(0)` Platform a <-> Delay d (sleeps 250 ms, maxwait
  // forever); every reply comes late to a and its tardy handler checks the sequence (upstream a
  // 500 ms period; here 100 ms and a 20 ms sleep, so a reply lands in its own period under load).
  final class Platform(period: Duration) extends Reactor:
    type S <: Rec {
      val count: Int; def withCount(v: Int): S; val expected: Int; def withExpected(v: Int): S
    }
    def initial: S = Rec.of[S](count = 0, expected = 0)
    val in = Input[Int]
    val out = Output[Int]
    val t = Timer(period, period)
    val got = Output[Int]
    val late = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(out, got, late)
    override def timers = Vector(t)
    private def check(s: S, x: Int): S =
      if x != s.expected then throw IllegalStateException(s"expected ${s.expected}, got $x")
      s.withExpected(s.expected + 1)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) =>
        (s.withCount(s.count + 1), out := s.count)
      ),
      Reaction[S](on = Vector(in), effects = Vector(got, late))((s, v) =>
        (check(s, v.get(in)), got := v.get(in))
      ).tardy((s, v) => (check(s, v.get(in)), late := s"${v.get(in)} intended ${intended(v, in)}"))
    )

  /** Forwards its input; `forward` (body and tardy handler) takes the time [[delayCost]] gives it.
    */
  final class Delay extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in)))
        .tardy((s, v) => (s, out := v.get(in)))
        .named("forward")
    )

  /** `d.forward` of [[Delay]] takes 20 ms. */
  val delayCost: BodyTime = costOf(".d.forward", 20.ms)

  final class DecentralizedP2PSTPViolation(c: Coordination) extends Federation(c):
    val a = Federate(Platform(100.ms), maxwait = Some(Duration.Zero))
    val d = Federate(Delay())
    override def children = Vector(a, d)
    override def connections = Vector(
      Federation.link(a.out(_.out), d.in(_.in)),
      Federation.link(d.out(_.out), a.in(_.in))
    )

  // StpViolation.lf: two federates, each a Wrapper around R, whose physical action fires from a
  // thread every 100 ms, 10 times; R's output goes to the other federate, whose Wrapper forwards
  // it into its R; timeout 2 s (here 10 ms and 1 s, see the scenario). Centralized.
  final class R extends Reactor:
    type S <: Rec { val received: Int; def withReceived(v: Int): S }
    def initial: S = Rec.of[S](received = 0)
    val out = Output[Int]
    val in = Input[Int]
    val a = PhysicalAction[Int](source = Some(threadSource { h =>
      for i <- 0 until 10 do
        Thread.sleep(10)
        h.schedule(i)
    }))
    val t = Timer(Duration.Zero, 10.ms)
    val count = Output[Int]
    override def outputs = Vector(out, count)
    override def inputs = Vector(in)
    override def actions = Vector(a)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(a), effects = Vector(out))((s, v) => (s, out := v.get(a))),
      idle[S](t),
      Reaction[S](on = Vector(in))((s, _) => (s.withReceived(s.received + 1), Effects.none)),
      Reaction[S](on = Vector(shutdown), effects = Vector(count))((s, _) =>
        (s, count := s.received)
      )
    )

  final class Wrapper extends Stateless:
    val out = Output[Int]
    val in = Input[Int]
    val r = Child(R())
    override def outputs = Vector(out)
    override def inputs = Vector(in)
    override def children = Vector(r)
    override def connections = Vector(r(_.out) ~> out)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(r(_.in)))((s, _) => (s, r(_.in) := 0))
    )

  final class StpViolation(c: Coordination) extends Federation(c):
    val r0 = Federate(Wrapper())
    val r1 = Federate(Wrapper())
    override def children = Vector(r0, r1)
    override def connections = Vector(
      Federation.link(r0.out(_.out), r1.in(_.in)),
      Federation.link(r1.out(_.out), r0.in(_.in))
    )

  // StopAtShutdown.lf: both federates request stop in their shutdown reactions; the run still
  // ends at the timeout (2 s; here 20 ms, the timer at 10 ms).
  final class StopA extends Stateless:
    val in = Input[Int]
    val got = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) => (s, got := v.get(in))),
      Reaction[S](on = Vector(shutdown))((s, _) => (s, Effects.stop))
    )

  final class StopB extends Stateless:
    val out = Output[Int]
    val t = Timer(10.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s, out := 1)),
      Reaction[S](on = Vector(shutdown))((s, _) => (s, Effects.stop))
    )

  final class StopAtShutdown(c: Coordination) extends Federation(c):
    val a = Federate(StopA())
    val b = Federate(StopB())
    override def children = Vector(a, b)
    override def connections = Vector(Federation.link(b.out(_.out), a.in(_.in)))

  final class StopAtShutdownTwin extends Stateless:
    val a = Child(StopA())
    val b = Child(StopB())
    override def children = Vector(a, b)
    override def connections = Vector(b(_.out) ~> a(_.in))

  // PingPongDistributed.lf: PingPongDistributedPhysical with logical links.
  final class PingPongDistributed(c: Coordination) extends Federation(c):
    val ping = Federate(Ping(10))
    val pong = Federate(Pong(10))
    override def children = Vector(ping, pong)
    override def connections = Vector(
      Federation.link(ping.out(_.send), pong.in(_.receive)),
      Federation.link(pong.out(_.send), ping.in(_.receive))
    )

  final class PingPongDistributedTwin extends Stateless:
    val ping = Child(Ping(10))
    val pong = Child(Pong(10))
    override def children = Vector(ping, pong)
    override def connections =
      Vector(ping(_.send) ~> pong(_.receive), pong(_.send) ~> ping(_.receive))

  // DisconnectedInput.lf: a <-> b, but a has no reaction to its input; timeout 100 ms.
  final class DisA extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    val t = Timer(Duration.Zero, 25.ms)
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s, out := 42))
    )

  final class DisB extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    val got = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out, got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(out, got))((s, v) =>
        (s, (got := v.get(in)) ++ (out := v.get(in)))
      )
    )

  final class DisconnectedInput(c: Coordination, k: Knobs) extends Federation(c):
    val a = Federate(DisA(), maxwait = k.maxwait)
    val b = Federate(DisB())
    override def children = Vector(a, b)
    override def connections = Vector(
      Federation.link(a.out(_.out), b.in(_.in)),
      Federation.link(b.out(_.out), a.in(_.in))
    )

  final class DisconnectedInputTwin extends Stateless:
    val a = Child(DisA())
    val b = Child(DisB())
    override def children = Vector(a, b)
    override def connections = Vector(a(_.out) ~> b(_.in), b(_.out) ~> a(_.in))

  // Federation × deadline priority (Engine `ready`, `headLevel`): in federate `r`, `b.r` (level 1,
  // deadline 100 s, reads the link) runs before the independent `a.r` (level 0, no deadline), as
  // LF DeadlineInherited.lf; it sees the shared counter at 0 only then. It must also wait for the
  // link, read at its level, before it runs: `got` is the sender's value at every tag.
  final class PrioSender extends Reactor:
    type S <: Rec { val n: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](n = 0)
    val out = Output[Int]
    val t = Timer(Duration.Zero, 100.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) =>
        (s.withN(s.n + 1), out := s.n + 1)
      )
    )

  /** `b.r` (deadline 100 sec, level 1) and the independent `a.r` (no deadline, level 0) react to
    * the same timer; the trace shows that `b.r` runs first (bodies are pure: no shared counter).
    */
  final class PrioReceiver extends Stateless:
    val in = Input[Int]
    final class NoDeadline extends Stateless:
      val t = Timer(Duration.Zero, 100.ms)
      override def timers = Vector(t)
      override def reactions = Vector(
        Reaction[S](on = Vector(t))((s, _) => (s, Effects.none)).named("r")
      )
    final class WithDeadline extends Stateless:
      val in = Input[Int]
      val t = Timer(Duration.Zero, 100.ms)
      val got = Output[Int]
      override def inputs = Vector(in)
      override def timers = Vector(t)
      override def outputs = Vector(got)
      override def reactions = Vector(
        idle[S](t),
        Reaction[S](on = Vector(t, in), effects = Vector(got))((s, v) => (s, got := v.get(in)))
          .named("r")
          .deadline(100.sec)((s, _) => (s, Effects.none))
      )
    val a = Child(NoDeadline())
    val b = Child(WithDeadline())
    override def inputs = Vector(in)
    override def children = Vector(a, b)
    override def connections = Vector(in ~> b(_.in))

  final class DeadlinePriorityFederation(c: Coordination) extends Federation(c):
    val s = Federate(PrioSender())
    val r = Federate(PrioReceiver())
    override def children = Vector(s, r)
    override def connections = Vector(Federation.link(s.out(_.out), r.in(_.in)))

  final class DeadlinePriorityFederationTwin extends Stateless:
    val s = Child(PrioSender())
    val r = Child(PrioReceiver())
    override def children = Vector(s, r)
    override def connections = Vector(s(_.out) ~> r(_.in))

  // For the RTI fed by hand: src -> m, and m <-> d without delays (a zero-delay cycle with an
  // upstream outside it).

  // reactor-c `bounded_NET`: a physical action with min delay 30 ms. `toOutput`: its reaction
  // writes the federate's linked output; else only a local port (no path to an output).
  final class Sensed(toOutput: Boolean) extends Stateless:
    val out = Output[Int]
    val local = Output[Int]
    val a = PhysicalAction[Int](minDelay = 30.ms)
    override def outputs = Vector(out, local)
    override def actions = Vector(a)
    override def reactions =
      val port = if toOutput then out else local
      Vector(Reaction[S](on = Vector(a), effects = Vector(port))((s, v) => (s, port := v.get(a))))

  final class PhysicalNet(c: Coordination, toOutput: Boolean) extends Federation(c):
    val p = Federate(Sensed(toOutput))
    val s = Federate(FedPrograms.FedSink(10.ms))
    override def children = Vector(p, s)
    override def connections = Vector(Federation.link(p.out(_.out), s.in(_.in)))

  // Pull on demand: a physical action without min delay that is never scheduled; its reaction
  // writes the linked output, so the sender's horizon (NET) follows its clock.
  final class IdlePhysical extends Stateless:
    val out = Output[Int]
    val a = PhysicalAction[Int]()
    override def outputs = Vector(out)
    override def actions = Vector(a)
    override def reactions = Vector(
      Reaction[S](on = Vector(a), effects = Vector(out))((s, v) => (s, out := v.get(a)))
    )

  // A receiver that never waits on its link: no timer, only the input.
  final class Quiet extends Stateless:
    val in = Input[Int]
    val seen = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(seen))((s, v) => (s, seen := v.get(in)))
    )

  // Ticks every 10 ms and waits on its link (maxwait forever); requests stop at its 100 ms tick.
  // The idle sender never ends on its own, so without a fresh horizon the receiver blocks for good:
  // the run ends only if every tick got its horizon, however loaded the machine is.
  final class StoppingSink extends Stateless:
    val in = Input[Int]
    val t = Timer(Duration.Zero, 10.ms)
    val ticks = Output[Long]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(ticks)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(ticks)) { (s, v) =>
        val ms = v.elapsed.toNanos / 1000000L
        (s, (ticks := ms) ++ Effects.when(ms >= 100)(Effects.stop))
      },
      idle[S](in)
    )

  final class IdlePhysicalTicking(c: Coordination) extends Federation(c):
    val p = Federate(IdlePhysical())
    val s = Federate(StoppingSink())
    override def children = Vector(p, s)
    override def connections = Vector(Federation.link(p.out(_.out), s.in(_.in)))

  final class IdlePhysicalQuiet(c: Coordination) extends Federation(c):
    val p = Federate(IdlePhysical())
    val s = Federate(Quiet())
    override def children = Vector(p, s)
    override def connections = Vector(Federation.link(p.out(_.out), s.in(_.in)))

  // A watchdog of 5 ms, restarted every 10 ms; its handler takes 8 ms (the cost `slowHandler`
  // gives it); its expiry reaction writes the linked output.
  // While the handler runs, the federate's NET must not pass the expiry.
  final class SlowWatchdog extends Stateless:
    val out = Output[Int]
    val t = Timer(Duration.Zero, 10.ms)
    val wd = Watchdog(5.ms).onExpiry[Rec]((s, _) => (s, Effects.none))
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def watchdogs = Vector(wd)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(wd))((s, _) => (s, wd.started())),
      Reaction[S](on = Vector(wd), effects = Vector(out))((s, _) => (s, out := 1))
    )

  /** The handler of `w.wd` of [[SlowWatchdog]] takes 8 ms. */
  val slowHandler: BodyTime = costOf(".w.wd", 8.ms)

  final class WatchdogNet(c: Coordination) extends Federation(c):
    val w = Federate(SlowWatchdog())
    val s = Federate(FedPrograms.FedSink(1.ms))
    override def children = Vector(w, s)
    override def connections = Vector(Federation.link(w.out(_.out), s.in(_.in)))

  final class Merge extends Stateless:
    val in1 = Input[Int]
    val in2 = Input[Int]
    val out = Output[Int]
    val got = Output[Int]
    override def inputs = Vector(in1, in2)
    override def outputs = Vector(out, got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in1), effects = Vector(out))((s, v) => (s, out := v.get(in1))),
      Reaction[S](on = Vector(in2), effects = Vector(got))((s, v) => (s, got := v.get(in2)))
    )

  final class SourcedLoop(c: Coordination) extends Federation(c):
    val src = Federate(FedPrograms.Source(10.ms, 6))
    val m = Federate(Merge())
    val d = Federate(FedPrograms.FedDoubler())
    override def children = Vector(src, m, d)
    override def connections = Vector(
      Federation.link(src.out(_.out), m.in(_.in1)),
      Federation.link(m.out(_.out), d.in(_.in)),
      Federation.link(d.out(_.out), m.in(_.in2))
    )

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
