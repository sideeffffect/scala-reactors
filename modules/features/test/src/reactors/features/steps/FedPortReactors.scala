package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors of the federations ported from the LF test suite (`FedPorts`) (capture-checked, safe mode). */
object FedPortReactors:

  /** The intended tag of `p`, relative to the start, as `10 ms microstep 0`. */
  def intended[T](v: View, p: reactors.Port[T]): String =
    val t = v.intendedTag(p).get.relativeTo(v.startTime)
    s"${Duration.nanos(t.time).show} microstep ${t.microstep}"

  /** Knobs of a port: the `@maxwait` of its receiving federate (None: forever). */
  final case class Knobs(maxwait: Option[Duration] = None)

  /** The four links of a [[Gather]] and the four back to its [[Pi]]s. */
  private def gatherLinks[X^ <: {caps.any.only[caps.SharedCapability]}](
      ps: Vector[Federate[Pi]^{X}],
      g: Federate[Gather],
      in: Duration,
      back: Duration
  ): Vector[Connection] =
    val gr = g.reactor
    val ins = Vector(g.port(gr.in0), g.port(gr.in1), g.port(gr.in2), g.port(gr.in3))
    ps.zip(ins).map((p, i) => Federation.link(p.port(p.reactor.out), i, absentAfter = in)) ++
      ps.map(p => Federation.link(g.port(gr.next), p.port(p.reactor.trigger), absentAfter = back))

  /** The connections of a [[Gather]] and its [[Pi]]s without federates. */
  private def gatherTwinConnections[X^ <: {caps.any.only[caps.SharedCapability]}](
      ps: Vector[Child.One[Pi]^{X}],
      g: Child.One[Gather]
  ): Vector[Connection] =
    val ins = Vector[PortSet[Int]^{g}](g.reactor.in0, g.reactor.in1, g.reactor.in2, g.reactor.in3)
    ps.zipWithIndex.map((p, i) => p.reactor.out ~> ins(i)) ++ ps.map(p => g.reactor.next ~> p.reactor.trigger)


  /** A reaction that does nothing (LF `reaction(t) {= =}`). */
  private def idle[S](t: TriggerRef^): Reaction[S] =
    Reaction[S].on(t)((s, _) => (s, Effects.none))

  /** LF `state count: int`. */
  type CountShape[S] = Rec { val count: Int; def withCount(v: Int): S }

  /** Sends 42 every microsecond and at microstep 1 (through `act`); requests stop at 1 us. */
  final class StopSender extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 1.us)
    val act: Action[Unit] = LogicalAction[Unit]()
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def actions = Vector(act)
    override def reactions = Vector(
      Reaction[S].on(t, act).effects(out, act) { (s, v) =>
        (
          s,
          (out := 42) ++ Effects.when(v.tag.microstep == 0)(act.scheduled(())) ++
            Effects.when(v.elapsed == 1.us)(Effects.stop)
        )
      }
    )

  /** Requests stop when it receives at 1 us. */
  final class StopReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got) { (s, v) =>
        (s, (got := v.get(in)) ++ Effects.when(v.elapsed == 1.us)(Effects.stop))
      }
    )

  /** As [[StopSender]]; its reaction `send` takes 50 ms at one microstep of 1 us (the cost
    * [[slowSend]] gives it) before it sends; it requests stop at 1 us only when `stop`.
    */
  final class SlowStopSender(stop: Boolean) extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 1.us)
    val act: Action[Unit] = LogicalAction[Unit]()
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def actions = Vector(act)
    override def reactions = Vector(
      Reaction[S].on(t, act).effects(out, act) { (s, v) =>
        (
          s,
          (out := 42) ++ Effects.when(v.tag.microstep == 0)(act.scheduled(())) ++
            Effects.when(stop && v.elapsed == 1.us)(Effects.stop)
        )
      }.named("send")
    )

  final class GotReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) => (s, got := v.get(in)))
    )

  /** reactor-c waits 0 for unknown inputs at a stop tag from a stop request (microstep > 0): the
    * value sent 50 ms late at (1 us, 1) is lost there. A stop tag from the timeout keeps the wait.
    */
  final class SlowStop(c: Coordination, stop: Boolean) extends Federation(c):
    val senderR: SlowStopSender = SlowStopSender(stop)
    val sender: Federate[SlowStopSender] = Federate(senderR)
    val receiverR: GotReceiver = GotReceiver()
    val receiver: Federate[GotReceiver] = Federate(receiverR)
    override def children = Vector(sender, receiver)
    override def connections = Vector(Federation.link(sender.port(senderR.out), receiver.port(receiverR.in)))

  final class SlowStopTwin(stop: Boolean) extends Stateless:
    val senderR: SlowStopSender = SlowStopSender(stop)
    val sender: Child.One[SlowStopSender] = Child(senderR)
    val receiverR: GotReceiver = GotReceiver()
    val receiver: Child.One[GotReceiver] = Child(receiverR)
    override def children = Vector(sender, receiver)
    override def connections = Vector(senderR.out ~> receiverR.in)

  final class DistributedStop(c: Coordination) extends Federation(c):
    val senderR: StopSender = StopSender()
    val sender: Federate[StopSender] = Federate(senderR)
    val receiverR: StopReceiver = StopReceiver()
    val receiver: Federate[StopReceiver] = Federate(receiverR)
    override def children = Vector(sender, receiver)
    override def connections = Vector(Federation.link(sender.port(senderR.out), receiver.port(receiverR.in)))

  final class DistributedStopTwin extends Stateless:
    val senderR: StopSender = StopSender()
    val sender: Child.One[StopSender] = Child(senderR)
    val receiverR: StopReceiver = StopReceiver()
    val receiver: Child.One[StopReceiver] = Child(receiverR)
    override def children = Vector(sender, receiver)
    override def connections = Vector(senderR.out ~> receiverR.in)

  /** Sends 42 every microsecond; requests stop at (0, 0). */
  final class ZeroSender extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 1.us)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out) { (s, v) =>
        val first = v.tag.time == v.startTime && v.tag.microstep == 0
        (s, (out := 42) ++ Effects.when(first)(Effects.stop))
      }
    )

  /** Requests stop when it receives at (0, 0). */
  final class ZeroReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got) { (s, v) =>
        val first = v.tag.time == v.startTime && v.tag.microstep == 0
        (s, (got := v.get(in)) ++ Effects.when(first)(Effects.stop))
      }
    )

  final class DistributedStopZero(c: Coordination) extends Federation(c):
    val senderR: ZeroSender = ZeroSender()
    val sender: Federate[ZeroSender] = Federate(senderR)
    val receiverR: ZeroReceiver = ZeroReceiver()
    val receiver: Federate[ZeroReceiver] = Federate(receiverR)
    override def children = Vector(sender, receiver)
    override def connections = Vector(Federation.link(sender.port(senderR.out), receiver.port(receiverR.in)))

  final class DistributedStopZeroTwin extends Stateless:
    val senderR: ZeroSender = ZeroSender()
    val sender: Child.One[ZeroSender] = Child(senderR)
    val receiverR: ZeroReceiver = ZeroReceiver()
    val receiver: Child.One[ZeroReceiver] = Child(receiverR)
    override def children = Vector(sender, receiver)
    override def connections = Vector(senderR.out ~> receiverR.in)

  final class LoopedSender(breakAfter: Int = 10, breakInterval: Duration = 40.ms) extends Reactor:
    type S <: Rec { val sent: Int; def withSent(v: Int): S }
    def initial: S = Rec.of[S](sent = 0)
    val out: Output[Int] = Output[Int]
    val act: Action[Unit] = LogicalAction[Unit]()
    override def outputs = Vector(out)
    override def actions = Vector(act)
    override def reactions = Vector(
      Reaction[S].on(startup, act).effects(act, out) { (s, _) =>
        val sent = s.sent + 1
        if sent < breakAfter then (s.withSent(sent), (out := s.sent) ++ act.scheduled(()))
        else (s.withSent(0), (out := s.sent) ++ act.scheduled((), breakInterval))
      }
    )

  /** Records what it receives (`got`) and, in its tardy handler, the intended tag (`late`). */
  final class LoopedReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val got: Output[Int] = Output[Int]
    val late: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(got, late)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got, late).tardy((s, v) => (s, late := s"${v.get(in)} intended ${intended(v, in)}"))((s, v) => (s, got := v.get(in))),
      idle[S](t)
    )

  final class DistributedLoopedAction(c: Coordination, k: Knobs) extends Federation(c):
    val senderR: LoopedSender = LoopedSender()
    val sender: Federate[LoopedSender] = Federate(senderR)
    val receiverR: LoopedReceiver = LoopedReceiver()
    val receiver: Federate[LoopedReceiver] = Federate(receiverR, maxwait = k.maxwait)
    override def children = Vector(sender, receiver)
    override def connections = Vector(Federation.link(sender.port(senderR.out), receiver.port(receiverR.in)))

  final class DistributedLoopedActionTwin extends Stateless:
    val senderR: LoopedSender = LoopedSender()
    val sender: Child.One[LoopedSender] = Child(senderR)
    val receiverR: LoopedReceiver = LoopedReceiver()
    val receiver: Child.One[LoopedReceiver] = Child(receiverR)
    override def children = Vector(sender, receiver)
    override def connections = Vector(senderR.out ~> receiverR.in)

  final class InnerReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    val late: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(got, late)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got, late).tardy((s, v) => (s, late := s"${v.get(in)} passed down"))((s, v) => (s, got := v.get(in)))
    )

  final class StpReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    val receiverR: InnerReceiver = InnerReceiver()
    val receiver: Child.One[InnerReceiver] = Child(receiverR)
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val late: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(late)
    override def timers = Vector(t)
    override def children = Vector(receiver)
    override def reactions = Vector(
      Reaction[S].on(in).effects(receiverR.in, late).tardy({ (s, v) =>
        (s, (receiverR.in := v.get(in)) ++ (late := s"${v.get(in)} intended ${intended(v, in)}"))
      })((s, v) =>
        (s, receiverR.in := v.get(in))
      ),
      idle[S](t)
    )

  final class DistributedLoopedActionDecentralized(c: Coordination, k: Knobs) extends Federation(c):
    val senderR: LoopedSender = LoopedSender()
    val sender: Federate[LoopedSender] = Federate(senderR)
    val stpReceiverR: StpReceiver = StpReceiver()
    val stpReceiver: Federate[StpReceiver] = Federate(stpReceiverR, maxwait = k.maxwait)
    override def children = Vector(sender, stpReceiver)
    override def connections = Vector(Federation.link(sender.port(senderR.out), stpReceiver.port(stpReceiverR.in)))

  final class DistributedLoopedActionDecentralizedTwin extends Stateless:
    val senderR: LoopedSender = LoopedSender()
    val sender: Child.One[LoopedSender] = Child(senderR)
    val stpReceiverR: StpReceiver = StpReceiver()
    val stpReceiver: Child.One[StpReceiver] = Child(stpReceiverR)
    override def children = Vector(sender, stpReceiver)
    override def connections = Vector(senderR.out ~> stpReceiverR.in)

  final class Pi extends Stateless:
    val trigger: Input[Boolean] = Input[Boolean]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(trigger)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(trigger).effects(out).tardy((_, v) => throw IllegalStateException(s"STP violation at Pi at ${v.tag}"))((s, _) => (s, out := 42))
    )

  /** `stopAfter`: requests stop after that many rounds (None: never). */
  final class Gather(minDelay: Duration = Duration.Zero, stopAfter: Option[Int] = Some(5))
      extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 0)
    val in0: Input[Int] = Input[Int]
    val in1: Input[Int] = Input[Int]
    val in2: Input[Int] = Input[Int]
    val in3: Input[Int] = Input[Int]
    val next: Output[Boolean] = Output[Boolean]
    val a: Action[Unit] = LogicalAction[Unit](minDelay)
    val rounds: Output[Int] = Output[Int]
    override def inputs = Vector(in0, in1, in2, in3)
    override def outputs = Vector(next, rounds)
    override def actions = Vector(a)
    override def reactions = Vector(
      Reaction[S].on(startup, a).effects(next)((s, _) => (s, next := true)),
      Reaction[S].on(in0, in1, in2, in3).effects(a, rounds).tardy((_, v) => throw IllegalStateException(s"STP violation at Gather at ${v.tag}")) { (s, v) =>
        if !Vector(in0, in1, in2, in3).forall(v.present(_)) then
          throw IllegalStateException(s"missing input at ${v.tag}")
        val c = s.count + 1
        (
          s.withCount(c),
          (rounds := c) ++ Effects.when(stopAfter.exists(c >= _))(Effects.stop) ++
            a.scheduled(())
        )
      }
    )

  final class DecentralizedMicrosteps(c: Coordination, k: Knobs) extends Federation(c):
    val p0: Federate[Pi] = Federate(Pi())
    val p1: Federate[Pi] = Federate(Pi())
    val p2: Federate[Pi] = Federate(Pi())
    val p3: Federate[Pi] = Federate(Pi())
    val g: Federate[Gather] = Federate(Gather(), maxwait = k.maxwait)
    override def children = Vector(p0, p1, p2, p3, g)
    override def connections = gatherLinks(Vector(p0, p1, p2, p3), g, 30.sec, 30.sec)

  final class DecentralizedMicrostepsTwin extends Stateless:
    val p0: Child.One[Pi] = Child(Pi())
    val p1: Child.One[Pi] = Child(Pi())
    val p2: Child.One[Pi] = Child(Pi())
    val p3: Child.One[Pi] = Child(Pi())
    val g: Child.One[Gather] = Child(Gather())
    override def children = Vector(p0, p1, p2, p3, g)
    override def connections = gatherTwinConnections(Vector(p0, p1, p2, p3), g)

  final class OneShot extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(10.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s, out := 7))
    )

  /** At 10 ms: three microsteps of 100 ms of work each (`work`, the cost [[busyWork]] gives it);
    * records tardy inputs.
    */
  final class BusySink extends Stateless:
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer(10.ms)
    val act: Action[Unit] = LogicalAction[Unit]()
    val got: Output[Int] = Output[Int]
    val late: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def actions = Vector(act)
    override def outputs = Vector(got, late)
    override def reactions = Vector(
      Reaction[S].on(t, act).effects(act) { (s, v) =>
        (s, Effects.when(v.tag.microstep < 2)(act.scheduled(())))
      }.named("work"),
      Reaction[S].on(in).effects(got, late).tardy((s, v) => (s, late := s"${v.get(in)} intended ${intended(v, in)}"))((s, v) => (s, got := v.get(in)))
    )

  final class BusyMicrosteps(c: Coordination, k: Knobs) extends Federation(c):
    val srcR: OneShot = OneShot()
    val src: Federate[OneShot] = Federate(srcR)
    val sinkR: BusySink = BusySink()
    val sink: Federate[BusySink] = Federate(sinkR, maxwait = k.maxwait)
    override def children = Vector(src, sink)
    override def connections = Vector(Federation.link(src.port(srcR.out), sink.port(sinkR.in)))

  final class Looper(incr: Int) extends Reactor:
    type S <: Rec {
      val count: Int; def withCount(v: Int): S; val received: Int; def withReceived(v: Int): S
    }
    def initial: S = Rec.of[S](count = 0, received = 0)
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val seen: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out, seen)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) =>
        (s.withCount(s.count + incr), out := s.count)
      ),
      Reaction[S].on(in).effects(seen)((s, v) =>
        (s.withReceived(s.count), seen := v.get(in))
      ),
      Reaction[S].on(t) { (s, _) =>
        if s.received != s.count then
          throw IllegalStateException("reaction(t) ran before reaction(in): precedence not kept")
        (s, Effects.none)
      }
    )

  final class LoopDistributedCentralizedPrecedence(c: Coordination) extends Federation(c):
    val leftR: Looper = Looper(1)
    val left: Federate[Looper] = Federate(leftR)
    val rightR: Looper = Looper(-1)
    val right: Federate[Looper] = Federate(rightR)
    override def children = Vector(left, right)
    override def connections = Vector(
      Federation.link(left.port(leftR.out), right.port(rightR.in)),
      Federation.link(right.port(rightR.out), left.port(leftR.in))
    )

  final class LoopDistributedCentralizedPrecedenceTwin extends Stateless:
    val leftR: Looper = Looper(1)
    val left: Child.One[Looper] = Child(leftR)
    val rightR: Looper = Looper(-1)
    val right: Child.One[Looper] = Child(rightR)
    override def children = Vector(left, right)
    override def connections = Vector(leftR.out ~> rightR.in, rightR.out ~> leftR.in)

  /** Forwards its input to an inner [[InnerReceiver]]; with or without its own tardy handler. */
  final class Outer(handler: Boolean) extends Stateless:
    val in: Input[Int] = Input[Int]
    val receiverR: InnerReceiver = InnerReceiver()
    val receiver: Child.One[InnerReceiver] = Child(receiverR)
    val late: Output[String] = Output[String]
    // Brings the federate to (10 ms, 0) (upstream: "force advancement of logical time").
    val t: Timer = Timer(10.ms)
    override def inputs = Vector(in)
    override def outputs = Vector(late)
    override def timers = Vector(t)
    override def children = Vector(receiver)
    override def reactions =
      val r = Reaction[S].on(in).effects(receiverR.in, late)
      val forward =
        if handler then
          r.tardy { (s, v) =>
            (
              s,
              (receiverR.in := v.get(in)) ++
                (late := s"${v.get(in)} intended ${intended(v, in)}")
            )
          }((s, v) => (s, receiverR.in := v.get(in)))
        else r((s, v) => (s, receiverR.in := v.get(in)))
      Vector(forward, idle[S](t))

  final class TwoLevelTardy(c: Coordination, k: Knobs, handler: Boolean) extends Federation(c):
    val srcR: OneShot = OneShot()
    val src: Federate[OneShot] = Federate(srcR)
    val sinkR: Outer = Outer(handler)
    val sink: Federate[Outer] = Federate(sinkR, maxwait = k.maxwait)
    override def children = Vector(src, sink)
    override def connections = Vector(Federation.link(src.port(srcR.out), sink.port(sinkR.in)))

  /** lib/Count.lf and DistributedCountPhysical.lf's Count: a timer at `offset`, then every `period`
    * (None: once).
    */
  final class Count(offset: Duration, period: Option[Duration], first: Int) extends Reactor:
    type S <: Rec { val n: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](n = first)
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(offset, period.getOrElse(Duration.Zero))
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s.withN(s.n + 1), out := s.n))
    )

  final class Print(stopOnReceive: Boolean) extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) =>
        (s, (got := v.get(in)) ++ Effects.when(stopOnReceive)(Effects.stop))
      )
    )

  // DistributedCountPhysical.lf: timer(200 ms, 1 s), timeout 1 s (here 20 ms; timeout 1 s).
  final class DistributedCountPhysical(c: Coordination) extends Federation(c):
    val c0R: Count = Count(20.ms, Some(1.sec), 0)
    val c0: Federate[Count] = Federate(c0R)
    val pR: Print = Print(stopOnReceive = false)
    val p: Federate[Print] = Federate(pR)
    override def children = Vector(c0, p)
    override def connections = Vector(Federation.linkPhysical(c0.port(c0R.out), p.port(pR.in)))

  // DistributedCountPhysicalAfterDelay.lf: one value at 200 ms, `~> after 400 ms`; the receiver
  // stops on receipt (here 20 ms and 40 ms).
  final class DistributedCountPhysicalAfterDelay(c: Coordination) extends Federation(c):
    val c0R: Count = Count(20.ms, None, 1)
    val c0: Federate[Count] = Federate(c0R)
    val pR: Print = Print(stopOnReceive = true)
    val p: Federate[Print] = Federate(pR)
    override def children = Vector(c0, p)
    override def connections =
      Vector(Federation.linkPhysical(c0.port(c0R.out), p.port(pR.in), after = Some(40.ms)))

  final class Ping(count: Int) extends Reactor:
    type S <: Rec { val left: Int; def withLeft(v: Int): S }
    def initial: S = Rec.of[S](left = count)
    val receive: Input[Int] = Input[Int]
    val send: Output[Int] = Output[Int]
    val serve: Action[Unit] = LogicalAction[Unit]()
    override def inputs = Vector(receive)
    override def outputs = Vector(send)
    override def actions = Vector(serve)
    override def reactions = Vector(
      Reaction[S].on(startup, serve).effects(send)((s, _) =>
        (s.withLeft(s.left - 1), send := s.left)
      ),
      Reaction[S].on(receive).effects(serve)((s, _) =>
        (s, if s.left > 0 then serve.scheduled(()) else Effects.stop)
      )
    )

  final class Pong(expected: Int) extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 0)
    val receive: Input[Int] = Input[Int]
    val send: Output[Int] = Output[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(receive)
    override def outputs = Vector(send, got)
    override def reactions = Vector(
      Reaction[S].on(receive).effects(send, got) { (s, v) =>
        val c = s.count + 1
        val x = v.get(receive)
        (s.withCount(c), (got := x) ++ (send := x) ++ Effects.when(c == expected)(Effects.stop))
      }
    )

  // PingPongDistributedPhysical.lf: count 10, both links `~>`.
  final class PingPongDistributedPhysical(c: Coordination) extends Federation(c):
    val pingR: Ping = Ping(10)
    val ping: Federate[Ping] = Federate(pingR)
    val pongR: Pong = Pong(10)
    val pong: Federate[Pong] = Federate(pongR)
    override def children = Vector(ping, pong)
    override def connections = Vector(
      Federation.linkPhysical(ping.port(pingR.send), pong.port(pongR.receive)),
      Federation.linkPhysical(pong.port(pongR.send), ping.port(pingR.receive))
    )

  final class Clock(period: Duration) extends Reactor:
    type S <: CountShape[S]
    def initial: S = Rec.of[S](count = 0)
    val y: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, period)
    override def outputs = Vector(y)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(y)((s, _) =>
        (s.withCount(s.count + 1), y := s.count + 1)
      )
    )

  // DecentralizedP2PUnbalancedTimeoutPhysical.lf: a 10 us clock, timeout 1 ms, `~>`.
  final class DecentralizedP2PUnbalancedTimeoutPhysical(c: Coordination) extends Federation(c):
    val c0R: Clock = Clock(10.us)
    val c0: Federate[Clock] = Federate(c0R)
    val dR: Print = Print(stopOnReceive = false)
    val d: Federate[Print] = Federate(dR)
    override def children = Vector(c0, d)
    override def connections = Vector(Federation.linkPhysical(c0.port(c0R.y), d.port(dR.in)))

  // Keepalive (lfc `FedGenerator`): a federate with an empty queue waits for input. The source's
  // physical action fires from a thread 50 ms after the start; both federates are idle then (their
  // queues emptied after the startup tag). The 50 ms is no correctness margin: a federate that
  // starved ended within microseconds of its startup tag, so the value was lost and the scenario
  // failed; with keepalive it passes however late the thread runs.
  final class LateSource(feed: Source[Int]) extends Stateless:
    val out: Output[Int] = Output[Int]
    val a: Action[Int] = PhysicalAction[Int](source = Some(feed))
    override def outputs = Vector(out)
    override def actions = Vector(a)
    override def reactions = Vector(
      Reaction[S].on(a).effects(out)((s, v) => (s, out := v.get(a)))
    )

  /** `feed`: [[FedPorts.lateFeed]]. */
  final class LateSender(c: Coordination, feed: Source[Int]) extends Federation(c):
    val srcR: LateSource = LateSource(feed)
    val src: Federate[LateSource] = Federate(srcR)
    val sinkR: Print = Print(stopOnReceive = true)
    val sink: Federate[Print] = Federate(sinkR)
    override def children = Vector(src, sink)
    override def connections = Vector(Federation.link(src.port(srcR.out), sink.port(sinkR.in)))

  // DistributedLoopedPhysicalAction.lf: a logical link fed from a physical action; bursts of 10
  // values with a 550 ms break, timeout 1 s (here 55 ms, 100 ms).
  final class PhysicalLoopedSender(breakAfter: Int = 10, breakInterval: Duration = 55.ms)
      extends Reactor:
    type S <: Rec { val sent: Int; def withSent(v: Int): S }
    def initial: S = Rec.of[S](sent = 0)
    val out: Output[Int] = Output[Int]
    val act: Action[Unit] = PhysicalAction[Unit]()
    val log: Output[Int] = Output[Int]
    override def outputs = Vector(out, log)
    override def actions = Vector(act)
    override def reactions = Vector(
      Reaction[S].on(startup, act).effects(act, out, log) { (s, _) =>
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
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val summary: Output[String] = Output[String]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(summary, got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got) { (s, v) =>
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
      Reaction[S].on(shutdown).effects(summary)((s, _) =>
        (s, summary := s"${s.breaks} breaks ${s.total} messages")
      )
    )

  final class DistributedLoopedPhysicalAction(c: Coordination) extends Federation(c):
    val senderR: PhysicalLoopedSender = PhysicalLoopedSender()
    val sender: Federate[PhysicalLoopedSender] = Federate(senderR)
    val receiverR: PhysicalLoopedReceiver = PhysicalLoopedReceiver()
    val receiver: Federate[PhysicalLoopedReceiver] = Federate(receiverR)
    override def children = Vector(sender, receiver)
    override def connections = Vector(Federation.link(sender.port(senderR.out), receiver.port(receiverR.in)))

  // DecentralizedLagging.lf: as DecentralizedMicrosteps, but Gather has maxwait 0, a 10 ns
  // logical action and absent_after forever on its inputs; timeout 40 ns.
  final class DecentralizedLagging(c: Coordination) extends Federation(c):
    val p0: Federate[Pi] = Federate(Pi())
    val p1: Federate[Pi] = Federate(Pi())
    val p2: Federate[Pi] = Federate(Pi())
    val p3: Federate[Pi] = Federate(Pi())
    val g: Federate[Gather] = Federate(Gather(10.ns, None), maxwait = Some(Duration.Zero))
    override def children = Vector(p0, p1, p2, p3, g)
    override def connections =
      gatherLinks(Vector(p0, p1, p2, p3), g, Duration.Forever, Duration.Zero)

  final class DecentralizedLaggingTwin extends Stateless:
    val p0: Child.One[Pi] = Child(Pi())
    val p1: Child.One[Pi] = Child(Pi())
    val p2: Child.One[Pi] = Child(Pi())
    val p3: Child.One[Pi] = Child(Pi())
    val g: Child.One[Gather] = Child(Gather(10.ns, None))
    override def children = Vector(p0, p1, p2, p3, g)
    override def connections = gatherTwinConnections(Vector(p0, p1, p2, p3), g)

  // MultipleSTP.lf: one output linked to two inputs, each with `absent_after(20 ms)` and a tardy
  // handler; timeout 1 s (here 100 ms).
  final class Sensor extends Stateless:
    val y: Output[Int] = Output[Int]
    override def outputs = Vector(y)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(y)((s, _) => (s, y := 42))
    )

  final class TwoInputPrint extends Stateless:
    val x: Input[Int] = Input[Int]
    val z: Input[Int] = Input[Int]
    val gotX: Output[Int] = Output[Int]
    val gotZ: Output[Int] = Output[Int]
    val late: Output[String] = Output[String]
    override def inputs = Vector(x, z)
    override def outputs = Vector(gotX, gotZ, late)
    override def reactions = Vector(
      Reaction[S].on(x).effects(gotX, late).tardy((s, _) => (s, late := "x"))((s, v) => (s, gotX := v.get(x))),
      Reaction[S].on(z).effects(gotZ, late).tardy((s, _) => (s, late := "z"))((s, v) => (s, gotZ := v.get(z)))
    )

  final class MultipleSTP(c: Coordination) extends Federation(c):
    val s0R: Sensor = Sensor()
    val s0: Federate[Sensor] = Federate(s0R)
    val pR: TwoInputPrint = TwoInputPrint()
    val p: Federate[TwoInputPrint] = Federate(pR)
    override def children = Vector(s0, p)
    override def connections = Vector(
      Federation.link(s0.port(s0R.y), p.port(pR.x), absentAfter = 20.ms),
      Federation.link(s0.port(s0R.y), p.port(pR.z), absentAfter = 20.ms)
    )

  // STPParameter.lf: Count (1 s period) into a receiver with STA 500 ms and a 1 s timer;
  // TestCount expects 1..6 by the 5 s timeout (here 10 ms, 50 ms, 50 ms).
  final class PrintTimer extends Stateless:
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(got)
    override def reactions = Vector(
      idle[S](t),
      Reaction[S].on(in).effects(got)((s, v) => (s, got := v.get(in)))
    )

  final class STPParameter(c: Coordination) extends Federation(c):
    val c0R: Count = Count(Duration.Zero, Some(10.ms), 1)
    val c0: Federate[Count] = Federate(c0R)
    val pR: PrintTimer = PrintTimer()
    val p: Federate[PrintTimer] = Federate(pR, maxwait = Some(50.ms))
    override def children = Vector(c0, p)
    override def connections = Vector(Federation.link(c0.port(c0R.out), p.port(pR.in)))

  // DecentralizedP2PSTPViolation.lf: `@maxwait(0)` Platform a <-> Delay d (sleeps 250 ms, maxwait
  // forever); every reply comes late to a and its tardy handler checks the sequence (upstream a
  // 500 ms period; here 100 ms and a 20 ms sleep, so a reply lands in its own period under load).
  final class Platform(period: Duration) extends Reactor:
    type S <: Platform.Shape[S]
    def initial: S = Rec.of[S](count = 0, expected = 0)
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(period, period)
    val got: Output[Int] = Output[Int]
    val late: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(out, got, late)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s.withCount(s.count + 1), out := s.count)),
      Reaction[S]
        .on(in)
        .effects(got, late)
        .tardy((s, v) =>
          (Platform.check(s, v.get(in)), late := s"${v.get(in)} intended ${intended(v, in)}")
        )((s, v) => (Platform.check(s, v.get(in)), got := v.get(in)))
    )

  object Platform:
    type Shape[S] = Rec {
      val count: Int; def withCount(v: Int): S; val expected: Int; def withExpected(v: Int): S
    }

    def check[S <: Shape[S]](s: S, x: Int): S =
      if x != s.expected then throw IllegalStateException(s"expected ${s.expected}, got $x")
      s.withExpected(s.expected + 1)

  /** Forwards its input; `forward` (body and tardy handler) takes the time [[delayCost]] gives it.
    */
  final class Delay extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out).tardy((s, v) => (s, out := v.get(in)))((s, v) => (s, out := v.get(in)))
        .named("forward")
    )

  final class DecentralizedP2PSTPViolation(c: Coordination) extends Federation(c):
    val aR: Platform = Platform(100.ms)
    val a: Federate[Platform] = Federate(aR, maxwait = Some(Duration.Zero))
    val dR: Delay = Delay()
    val d: Federate[Delay] = Federate(dR)
    override def children = Vector(a, d)
    override def connections = Vector(
      Federation.link(a.port(aR.out), d.port(dR.in)),
      Federation.link(d.port(dR.out), a.port(aR.in))
    )

  // StpViolation.lf: two federates, each a Wrapper around R, whose physical action fires from a
  // thread every 100 ms, 10 times; R's output goes to the other federate, whose Wrapper forwards
  // it into its R; timeout 2 s (here 10 ms and 1 s, see the scenario). Centralized.
  final class R(feed: Source[Int]) extends Reactor:
    type S <: Rec { val received: Int; def withReceived(v: Int): S }
    def initial: S = Rec.of[S](received = 0)
    val out: Output[Int] = Output[Int]
    val in: Input[Int] = Input[Int]
    val a: Action[Int] = PhysicalAction[Int](source = Some(feed))
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val count: Output[Int] = Output[Int]
    override def outputs = Vector(out, count)
    override def inputs = Vector(in)
    override def actions = Vector(a)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(a).effects(out)((s, v) => (s, out := v.get(a))),
      idle[S](t),
      Reaction[S].on(in)((s, _) => (s.withReceived(s.received + 1), Effects.none)),
      Reaction[S].on(shutdown).effects(count)((s, _) =>
        (s, count := s.received)
      )
    )

  final class Wrapper(feed: Source[Int]) extends Stateless:
    val out: Output[Int] = Output[Int]
    val in: Input[Int] = Input[Int]
    val rR: R = R(feed)
    val r: Child.One[R] = Child(rR)
    override def outputs = Vector(out)
    override def inputs = Vector(in)
    override def children = Vector(r)
    override def connections = Vector(rR.out ~> out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(rR.in)((s, _) => (s, rR.in := 0))
    )

  /** `feed`: [[FedPorts.tenFeed]]. */
  final class StpViolation(c: Coordination, feed: Source[Int]) extends Federation(c):
    val r0R: Wrapper = Wrapper(feed)
    val r0: Federate[Wrapper] = Federate(r0R)
    val r1R: Wrapper = Wrapper(feed)
    val r1: Federate[Wrapper] = Federate(r1R)
    override def children = Vector(r0, r1)
    override def connections = Vector(
      Federation.link(r0.port(r0R.out), r1.port(r1R.in)),
      Federation.link(r1.port(r1R.out), r0.port(r0R.in))
    )

  // StopAtShutdown.lf: both federates request stop in their shutdown reactions; the run still
  // ends at the timeout (2 s; here 20 ms, the timer at 10 ms).
  final class StopA extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) => (s, got := v.get(in))),
      Reaction[S].on(shutdown)((s, _) => (s, Effects.stop))
    )

  final class StopB extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(10.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s, out := 1)),
      Reaction[S].on(shutdown)((s, _) => (s, Effects.stop))
    )

  final class StopAtShutdown(c: Coordination) extends Federation(c):
    val aR: StopA = StopA()
    val a: Federate[StopA] = Federate(aR)
    val bR: StopB = StopB()
    val b: Federate[StopB] = Federate(bR)
    override def children = Vector(a, b)
    override def connections = Vector(Federation.link(b.port(bR.out), a.port(aR.in)))

  final class StopAtShutdownTwin extends Stateless:
    val aR: StopA = StopA()
    val a: Child.One[StopA] = Child(aR)
    val bR: StopB = StopB()
    val b: Child.One[StopB] = Child(bR)
    override def children = Vector(a, b)
    override def connections = Vector(bR.out ~> aR.in)

  // PingPongDistributed.lf: PingPongDistributedPhysical with logical links.
  final class PingPongDistributed(c: Coordination) extends Federation(c):
    val pingR: Ping = Ping(10)
    val ping: Federate[Ping] = Federate(pingR)
    val pongR: Pong = Pong(10)
    val pong: Federate[Pong] = Federate(pongR)
    override def children = Vector(ping, pong)
    override def connections = Vector(
      Federation.link(ping.port(pingR.send), pong.port(pongR.receive)),
      Federation.link(pong.port(pongR.send), ping.port(pingR.receive))
    )

  final class PingPongDistributedTwin extends Stateless:
    val pingR: Ping = Ping(10)
    val ping: Child.One[Ping] = Child(pingR)
    val pongR: Pong = Pong(10)
    val pong: Child.One[Pong] = Child(pongR)
    override def children = Vector(ping, pong)
    override def connections =
      Vector(pingR.send ~> pongR.receive, pongR.send ~> pingR.receive)

  // DisconnectedInput.lf: a <-> b, but a has no reaction to its input; timeout 100 ms.
  final class DisA extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 25.ms)
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s, out := 42))
    )

  final class DisB extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out, got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out, got)((s, v) =>
        (s, (got := v.get(in)) ++ (out := v.get(in)))
      )
    )

  final class DisconnectedInput(c: Coordination, k: Knobs) extends Federation(c):
    val aR: DisA = DisA()
    val a: Federate[DisA] = Federate(aR, maxwait = k.maxwait)
    val bR: DisB = DisB()
    val b: Federate[DisB] = Federate(bR)
    override def children = Vector(a, b)
    override def connections = Vector(
      Federation.link(a.port(aR.out), b.port(bR.in)),
      Federation.link(b.port(bR.out), a.port(aR.in))
    )

  final class DisconnectedInputTwin extends Stateless:
    val aR: DisA = DisA()
    val a: Child.One[DisA] = Child(aR)
    val bR: DisB = DisB()
    val b: Child.One[DisB] = Child(bR)
    override def children = Vector(a, b)
    override def connections = Vector(aR.out ~> bR.in, bR.out ~> aR.in)

  // Federation × deadline priority (Engine `ready`, `headLevel`): in federate `r`, `b.r` (level 1,
  // deadline 100 s, reads the link) runs before the independent `a.r` (level 0, no deadline), as
  // LF DeadlineInherited.lf; it sees the shared counter at 0 only then. It must also wait for the
  // link, read at its level, before it runs: `got` is the sender's value at every tag.
  final class PrioSender extends Reactor:
    type S <: Rec { val n: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](n = 0)
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 100.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) =>
        (s.withN(s.n + 1), out := s.n + 1)
      )
    )

  /** `b.r` (deadline 100 sec, level 1) and the independent `a.r` (no deadline, level 0) react to
    * the same timer; the trace shows that `b.r` runs first (bodies are pure: no shared counter).
    */
  final class PrioReceiver extends Stateless:
    val in: Input[Int] = Input[Int]
    final class NoDeadline extends Stateless:
      val t: Timer = Timer(Duration.Zero, 100.ms)
      override def timers = Vector(t)
      override def reactions = Vector(
        Reaction[S].on(t)((s, _) => (s, Effects.none)).named("r")
      )
    final class WithDeadline extends Stateless:
      val in: Input[Int] = Input[Int]
      val t: Timer = Timer(Duration.Zero, 100.ms)
      val got: Output[Int] = Output[Int]
      override def inputs = Vector(in)
      override def timers = Vector(t)
      override def outputs = Vector(got)
      override def reactions = Vector(
        idle[S](t),
        Reaction[S]
          .on(t, in)
          .effects(got)
          .named("r")
          .deadline(100.sec)((s, _) => (s, Effects.none))((s, v) => (s, got := v.get(in)))
      )
    val aR: NoDeadline = NoDeadline()
    val a: Child.One[NoDeadline] = Child(aR)
    val bR: WithDeadline = WithDeadline()
    val b: Child.One[WithDeadline] = Child(bR)
    override def inputs = Vector(in)
    override def children = Vector(a, b)
    override def connections = Vector(in ~> bR.in)

  final class DeadlinePriorityFederation(c: Coordination) extends Federation(c):
    val sR: PrioSender = PrioSender()
    val s: Federate[PrioSender] = Federate(sR)
    val rR: PrioReceiver = PrioReceiver()
    val r: Federate[PrioReceiver] = Federate(rR)
    override def children = Vector(s, r)
    override def connections = Vector(Federation.link(s.port(sR.out), r.port(rR.in)))

  final class DeadlinePriorityFederationTwin extends Stateless:
    val sR: PrioSender = PrioSender()
    val s: Child.One[PrioSender] = Child(sR)
    val rR: PrioReceiver = PrioReceiver()
    val r: Child.One[PrioReceiver] = Child(rR)
    override def children = Vector(s, r)
    override def connections = Vector(sR.out ~> rR.in)

  // reactor-c `bounded_NET`: a physical action with min delay 30 ms. `toOutput`: its reaction
  // writes the federate's linked output; else only a local port (no path to an output).
  final class Sensed(toOutput: Boolean) extends Stateless:
    val out: Output[Int] = Output[Int]
    val local: Output[Int] = Output[Int]
    val a: Action[Int] = PhysicalAction[Int](minDelay = 30.ms)
    override def outputs = Vector(out, local)
    override def actions = Vector(a)
    override def reactions =
      val port = if toOutput then out else local
      Vector(Reaction[S].on(a).effects(port)((s, v) => (s, port := v.get(a))))

  final class PhysicalNet(c: Coordination, toOutput: Boolean) extends Federation(c):
    val pR: Sensed = Sensed(toOutput)
    val p: Federate[Sensed] = Federate(pR)
    val sR: FedReactors.FedSink = FedReactors.FedSink(10.ms)
    val s: Federate[FedReactors.FedSink] = Federate(sR)
    override def children = Vector(p, s)
    override def connections = Vector(Federation.link(p.port(pR.out), s.port(sR.in)))

  // Pull on demand: a physical action without min delay that is never scheduled; its reaction
  // writes the linked output, so the sender's horizon (NET) follows its clock.
  final class IdlePhysical extends Stateless:
    val out: Output[Int] = Output[Int]
    val a: Action[Int] = PhysicalAction[Int]()
    override def outputs = Vector(out)
    override def actions = Vector(a)
    override def reactions = Vector(
      Reaction[S].on(a).effects(out)((s, v) => (s, out := v.get(a)))
    )

  // A receiver that never waits on its link: no timer, only the input.
  final class Quiet extends Stateless:
    val in: Input[Int] = Input[Int]
    val seen: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S].on(in).effects(seen)((s, v) => (s, seen := v.get(in)))
    )

  // Ticks every 10 ms and waits on its link (maxwait forever); requests stop at its 100 ms tick.
  // The idle sender never ends on its own, so without a fresh horizon the receiver blocks for good:
  // the run ends only if every tick got its horizon, however loaded the machine is.
  final class StoppingSink extends Stateless:
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val ticks: Output[Long] = Output[Long]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(ticks)
    override def reactions = Vector(
      Reaction[S].on(t).effects(ticks) { (s, v) =>
        val ms = v.elapsed.toNanos / 1000000L
        (s, (ticks := ms) ++ Effects.when(ms >= 100)(Effects.stop))
      },
      idle[S](in)
    )

  final class IdlePhysicalTicking(c: Coordination) extends Federation(c):
    val pR: IdlePhysical = IdlePhysical()
    val p: Federate[IdlePhysical] = Federate(pR)
    val sR: StoppingSink = StoppingSink()
    val s: Federate[StoppingSink] = Federate(sR)
    override def children = Vector(p, s)
    override def connections = Vector(Federation.link(p.port(pR.out), s.port(sR.in)))

  final class IdlePhysicalQuiet(c: Coordination) extends Federation(c):
    val pR: IdlePhysical = IdlePhysical()
    val p: Federate[IdlePhysical] = Federate(pR)
    val sR: Quiet = Quiet()
    val s: Federate[Quiet] = Federate(sR)
    override def children = Vector(p, s)
    override def connections = Vector(Federation.link(p.port(pR.out), s.port(sR.in)))

  // A watchdog of 5 ms, restarted every 10 ms; its handler takes 8 ms (the cost `slowHandler`
  // gives it); its expiry reaction writes the linked output.
  // While the handler runs, the federate's NET must not pass the expiry.
  final class SlowWatchdog extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val wd: Watchdog = Watchdog(5.ms).handler[Rec]((s, _) => (s, Effects.none))
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def watchdogs = Vector(wd)
    override def reactions = Vector(
      Reaction[S].on(t).effects(wd)((s, _) => (s, wd.started())),
      Reaction[S].on(wd).effects(out)((s, _) => (s, out := 1))
    )

  final class WatchdogNet(c: Coordination) extends Federation(c):
    val wR: SlowWatchdog = SlowWatchdog()
    val w: Federate[SlowWatchdog] = Federate(wR)
    val sR: FedReactors.FedSink = FedReactors.FedSink(1.ms)
    val s: Federate[FedReactors.FedSink] = Federate(sR)
    override def children = Vector(w, s)
    override def connections = Vector(Federation.link(w.port(wR.out), s.port(sR.in)))

  final class Merge extends Stateless:
    val in1: Input[Int] = Input[Int]
    val in2: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in1, in2)
    override def outputs = Vector(out, got)
    override def reactions = Vector(
      Reaction[S].on(in1).effects(out)((s, v) => (s, out := v.get(in1))),
      Reaction[S].on(in2).effects(got)((s, v) => (s, got := v.get(in2)))
    )

  final class SourcedLoop(c: Coordination) extends Federation(c):
    val srcR: FedReactors.Source = FedReactors.Source(10.ms, 6)
    val src: Federate[FedReactors.Source] = Federate(srcR)
    val mR: Merge = Merge()
    val m: Federate[Merge] = Federate(mR)
    val dR: FedReactors.FedDoubler = FedReactors.FedDoubler()
    val d: Federate[FedReactors.FedDoubler] = Federate(dR)
    override def children = Vector(src, m, d)
    override def connections = Vector(
      Federation.link(src.port(srcR.out), m.port(mR.in1)),
      Federation.link(m.port(mR.out), d.port(dR.in)),
      Federation.link(d.port(dR.out), m.port(mR.in2))
    )
