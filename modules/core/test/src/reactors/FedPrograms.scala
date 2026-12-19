package reactors

import language.experimental.captureChecking

import reactors.cap.*

/** Federation programs of the federation, transport and interplay features (and `crosscheck`). */
object FedPrograms:

  final class Source(period: Duration, upto: Int, stopAt: Int = 0) extends Reactor:
    val t: Timer^ = timer(Duration.Zero, period)
    val n: State.Of[Int, this.type]^ = state(0)
    val out: Output[Int]^ = output[Int]
    reaction(t).effects(out).writes(n) {
      n.update(_ + 1)
      if n.get <= upto then out.set(n.get)
      if n.get == stopAt then requestStop()
    }

  final class Relay extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(in).effects(out)(out.set(in.get * 10))

  /** Records inputs in `seen`, tardy inputs (intended tag, relative ms) in `late`; ticks locally.
    */
  final class FedSink(tick: Duration) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val local: Timer^ = timer(Duration.Zero, tick)
    val seen: Output[Int]^ = output[Int]
    // The intended tag of a tardy message, relative to the start.
    val late: Output[Tag]^ = output[Tag]
    val ticks: Output[Long]^ = output[Long]
    reaction(local).effects(ticks)(ticks.set(elapsed.toNanos / 1000000L))
    reaction(in)
      .effects(seen, late)(seen.set(in.get))
      .tardy(late.set(intendedTag(in).get.relativeTo(startTime)))

  /** Source -> Relay -> Sink with `after` on the second link. */
  final class Pipeline(
      coord: Coordination,
      after: Option[Duration] = Some(5.ms),
      sinkMaxwait: Option[Duration] = None,
      stopAt: Int = 0,
      sinkAbsentAfter: Duration = Duration.Zero
  ) extends Federation(coord):
    val src: Federate[Source] = federate[Source](Source(10.ms, 6, stopAt))
    val relay: Federate[Relay] = federate[Relay](Relay())
    val sink: Federate[FedSink] = federate[FedSink](FedSink(10.ms), maxwait = sinkMaxwait)
    link(src.out(_.out), relay.in(_.in))
    link(relay.out(_.out), sink.in(_.in), after, absentAfter = sinkAbsentAfter)

  final class PipelineTwin(after: Option[Duration] = Some(5.ms), stopAt: Int = 0) extends Reactor:
    val src: Source^ = child(Source(10.ms, 6, stopAt))
    val relay: Relay^ = child(Relay())
    val sink: FedSink^ = child(FedSink(10.ms))
    connect(src.out, relay.in)
    after match
      case Some(d) => connect(relay.out, sink.in, d)
      case None    => connect(relay.out, sink.in)

  /** LF handbook `DecentralizedZeroDelayLoop`: request and response at the same tag. */
  final class CountPrint extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    val req: Output[Int]^ = output[Int]
    val resp: Input[Int]^ = input[Int]
    val got: Output[Int]^ = output[Int]
    val late: Output[Long]^ = output[Long]
    reaction(t).effects(req).writes(n) {
      n.update(_ + 1)
      req.set(n.get)
    }
    reaction(resp)
      .effects(got, late)(got.set(resp.get))
      .tardy(late.set(intendedTag(resp).get.relativeTo(startTime).time / 1000000L))

  final class FedDoubler extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(in).effects(out)(out.set(in.get * 2))

  final class Loop(
      coord: Coordination,
      maxwait: Option[Duration] = None,
      absentAfter: Duration = Duration.Zero
  ) extends Federation(coord):
    val cp: Federate[CountPrint] = federate[CountPrint](CountPrint(), maxwait = maxwait)
    val d: Federate[FedDoubler] = federate[FedDoubler](FedDoubler())
    link(cp.out(_.req), d.in(_.in))
    link(d.out(_.out), cp.in(_.resp), absentAfter = absentAfter)

  final class LoopTwin extends Reactor:
    val cp: CountPrint^ = child(CountPrint())
    val d: FedDoubler^ = child(FedDoubler())
    connect(cp.req, d.in)
    connect(d.out, cp.resp)

  /** Trace in a canonical order: by tag, then reaction name. */
  def norm(r: RunResult): Vector[TraceEntry] =
    r.trace.sortBy(e => (e.tag.time, e.tag.microstep, e.reaction))
