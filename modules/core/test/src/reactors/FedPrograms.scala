package reactors

/** Federation programs of the federation, transport and interplay features (and `crosscheck`). */
object FedPrograms:

  final class Source(period: Duration, upto: Int, stopAt: Int = 0) extends Reactor:
    val t = timer(Duration.Zero, period)
    val n = state(0)
    val out = output[Int]
    reaction(t).effects(out) {
      n.update(_ + 1)
      if n.get <= upto then out.set(n.get)
      if n.get == stopAt then requestStop()
    }

  final class Relay extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(in).effects(out)(out.set(in.get * 10))

  /** Records inputs in `seen`, tardy inputs (intended tag, relative ms) in `late`; ticks locally.
    */
  final class FedSink(tick: Duration) extends Reactor:
    val in = input[Int]
    val local = timer(Duration.Zero, tick)
    val seen = output[Int]
    val late = output[Long]
    val ticks = output[Long]
    reaction(local).effects(ticks)(ticks.set(elapsed.toNanos / 1000000L))
    reaction(in)
      .effects(seen, late)(seen.set(in.get))
      .tardy(late.set(intendedTag(in).get.relativeTo(startTime).time / 1000000L))

  /** Source -> Relay -> Sink with `after` on the second link. */
  final class Pipeline(
      coord: Coordination,
      after: Option[Duration] = Some(5.ms),
      sinkMaxwait: Option[Duration] = None,
      stopAt: Int = 0
  ) extends Federation(coord):
    val src = federate(Source(10.ms, 6, stopAt))
    val relay = federate(Relay())
    val sink = federate(FedSink(10.ms), maxwait = sinkMaxwait)
    link(src.out(_.out), relay.in(_.in))
    link(relay.out(_.out), sink.in(_.in), after)

  final class PipelineTwin(after: Option[Duration] = Some(5.ms), stopAt: Int = 0) extends Reactor:
    val src = child(Source(10.ms, 6, stopAt))
    val relay = child(Relay())
    val sink = child(FedSink(10.ms))
    connect(src.out, relay.in)
    after match
      case Some(d) => connect(relay.out, sink.in, d)
      case None    => connect(relay.out, sink.in)

  /** LF handbook `DecentralizedZeroDelayLoop`: request and response at the same tag. */
  final class CountPrint extends Reactor:
    val t = timer(Duration.Zero, 10.ms)
    val n = state(0)
    val req = output[Int]
    val resp = input[Int]
    val got = output[Int]
    val late = output[Long]
    reaction(t).effects(req) {
      n.update(_ + 1)
      req.set(n.get)
    }
    reaction(resp)
      .effects(got, late)(got.set(resp.get))
      .tardy(late.set(intendedTag(resp).get.relativeTo(startTime).time / 1000000L))

  final class FedDoubler extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(in).effects(out)(out.set(in.get * 2))

  final class Loop(
      coord: Coordination,
      maxwait: Option[Duration] = None,
      absentAfter: Duration = Duration.Zero
  ) extends Federation(coord):
    val cp = federate(CountPrint(), maxwait = maxwait)
    val d = federate(FedDoubler())
    link(cp.out(_.req), d.in(_.in))
    link(d.out(_.out), cp.in(_.resp), absentAfter = absentAfter)

  final class LoopTwin extends Reactor:
    val cp = child(CountPrint())
    val d = child(FedDoubler())
    connect(cp.req, d.in)
    connect(d.out, cp.resp)

  /** Real-time stop consensus against the twin. Centralized: the same final tag and trace.
    * Decentralized (LF, reactor-c): the stop tag is the largest tag a federate had reached when the
    * query came, so it may be later than the twin's; all federates end at one tag, and the trace up
    * to the twin's final tag is the twin's.
    */
  def assertStoppedLikeTwin(c: Coordination, f: Vector[RunResult], t: RunResult): Unit =
    val tags = f.map(_.finalTag).distinct
    val all = Engine.merge(f.map(_.startTime).min, f)
    if c == Coordination.Centralized then
      munit.Assertions.assertEquals(tags, Vector(t.finalTag))
      munit.Assertions.assertEquals(norm(all), norm(t))
    else
      munit.Assertions.assertEquals(tags.size, 1, tags.toString)
      munit.Assertions.assert(Ordering[Tag].gteq(tags.head, t.finalTag), s"$tags < ${t.finalTag}")
      val upTo = norm(all).filter(e => Ordering[Tag].lteq(e.tag, t.finalTag))
      munit.Assertions.assertEquals(upTo, norm(t))

  /** Trace in a canonical order: by tag, then reaction name. */
  def norm(r: RunResult): Vector[TraceEntry] =
    r.trace.sortBy(e => (e.tag.time, e.tag.microstep, e.reaction))
