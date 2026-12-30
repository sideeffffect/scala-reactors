package reactors

import language.experimental.captureChecking
import language.experimental.safe

/** Reactors of [[FedPrograms]] (capture-checked, safe mode). */
object FedReactors:

  final class Source(period: Duration, upto: Int, stopAt: Int = 0) extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val t: Timer = Timer(Duration.Zero, period)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out) { (s, _) =>
        val n = s.n + 1
        (s.withN(n), Effects.when(n <= upto)(out := n) ++ Effects.when(n == stopAt)(Effects.stop))
      }
    )

  final class Relay extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in) * 10))
    )

  /** Records inputs in `seen`, tardy inputs (intended tag, relative ms) in `late`; ticks locally.
    */
  final class FedSink(tick: Duration) extends Stateless:
    val in: Input[Int] = Input[Int]
    val local: Timer = Timer(Duration.Zero, tick)
    val seen: Output[Int] = Output[Int]
    // The intended tag of a tardy message, relative to the start.
    val late: Output[Tag] = Output[Tag]
    val ticks: Output[Long] = Output[Long]
    override def inputs = Vector(in)
    override def timers = Vector(local)
    override def outputs = Vector(seen, late, ticks)
    override def reactions = Vector(
      Reaction[S].on(local).effects(ticks) { (s, v) =>
        (s, ticks := v.elapsed.toNanos / 1000000L)
      },
      Reaction[S]
        .on(in)
        .effects(seen, late)
        .tardy((s, v) => (s, late := v.intendedTag(in).get.relativeTo(v.startTime)))((s, v) =>
          (s, seen := v.get(in))
        )
    )

  final class PipelineTwin(after: Option[Duration] = Some(5.ms), stopAt: Int = 0) extends Stateless:
    val source: Source = Source(10.ms, 6, stopAt)
    val relayR: Relay = Relay()
    val sinkR: FedSink = FedSink(10.ms)
    val src: Child.One[Source] = Child.named("src", source)
    val relay: Child.One[Relay] = Child.named("relay", relayR)
    val sink: Child.One[FedSink] = Child.named("sink", sinkR)
    override def children = Vector(src, relay, sink)
    override def connections =
      val last = relayR.out ~> sinkR.in
      Vector(source.out ~> relayR.in, after.fold(last)(last.after))

  /** LF handbook `DecentralizedZeroDelayLoop`: request and response at the same tag. */
  final class CountPrint extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val req: Output[Int] = Output[Int]
    val resp: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    val late: Output[Long] = Output[Long]
    override def timers = Vector(t)
    override def inputs = Vector(resp)
    override def outputs = Vector(req, got, late)
    override def reactions = Vector(
      Reaction[S].on(t).effects(req)((s, _) => (s.withN(s.n + 1), req := s.n + 1)),
      Reaction[S]
        .on(resp)
        .effects(got, late)
        .tardy { (s, v) =>
          (s, late := v.intendedTag(resp).get.relativeTo(v.startTime).time / 1000000L)
        }((s, v) => (s, got := v.get(resp)))
    )

  final class FedDoubler extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in) * 2))
    )

  final class LoopTwin extends Stateless:
    val countPrint: CountPrint = CountPrint()
    val doubler: FedDoubler = FedDoubler()
    val cp: Child.One[CountPrint] = Child.named("cp", countPrint)
    val d: Child.One[FedDoubler] = Child.named("d", doubler)
    override def children = Vector(cp, d)
    override def connections =
      Vector(countPrint.req ~> doubler.in, doubler.out ~> countPrint.resp)

  /** Source -> Relay -> Sink with `after` on the second link. */
  final class Pipeline(
      coord: Coordination,
      after: Option[Duration] = Some(5.ms),
      sinkMaxwait: Option[Duration] = None,
      stopAt: Int = 0,
      sinkAbsentAfter: Duration = Duration.Zero
  ) extends Federation(coord):
    val source: Source = Source(10.ms, 6, stopAt)
    val relayR: Relay = Relay()
    val sinkR: FedSink = FedSink(10.ms)
    val src: Federate[Source] = Federate(source)
    val relay: Federate[Relay] = Federate(relayR)
    val sink: Federate[FedSink] = Federate(sinkR, maxwait = sinkMaxwait)
    override def children = Vector(src, relay, sink)
    override def connections = Vector(
      Federation.link(src.port(source.out), relay.port(relayR.in)),
      Federation.link(
        relay.port(relayR.out),
        sink.port(sinkR.in),
        after,
        absentAfter = sinkAbsentAfter
      )
    )

  final class Loop(
      coord: Coordination,
      maxwait: Option[Duration] = None,
      absentAfter: Duration = Duration.Zero
  ) extends Federation(coord):
    val cpR: CountPrint = CountPrint()
    val dR: FedDoubler = FedDoubler()
    val cp: Federate[CountPrint] = Federate(cpR, maxwait = maxwait)
    val d: Federate[FedDoubler] = Federate(dR)
    override def children = Vector(cp, d)
    override def connections = Vector(
      Federation.link(cp.port(cpR.req), d.port(dR.in)),
      Federation.link(d.port(dR.out), cp.port(cpR.resp), absentAfter = absentAfter)
    )
