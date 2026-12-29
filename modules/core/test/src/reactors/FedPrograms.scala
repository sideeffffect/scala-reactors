package reactors

import Federation.link

/** Federation programs of the federation, transport and interplay features (and `crosscheck`). */
object FedPrograms:

  final class Source(period: Duration, upto: Int, stopAt: Int = 0) extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val t = Timer(Duration.Zero, period)
    val out = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out)) { (s, _) =>
        val n = s.n + 1
        (s.withN(n), Effects.when(n <= upto)(out := n) ++ Effects.when(n == stopAt)(Effects.stop))
      }
    )

  final class Relay extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in) * 10))
    )

  /** Records inputs in `seen`, tardy inputs (intended tag, relative ms) in `late`; ticks locally.
    */
  final class FedSink(tick: Duration) extends Stateless:
    val in = Input[Int]
    val local = Timer(Duration.Zero, tick)
    val seen = Output[Int]
    // The intended tag of a tardy message, relative to the start.
    val late = Output[Tag]
    val ticks = Output[Long]
    override def inputs = Vector(in)
    override def timers = Vector(local)
    override def outputs = Vector(seen, late, ticks)
    override def reactions = Vector(
      Reaction[S](on = Vector(local), effects = Vector(ticks)) { (s, v) =>
        (s, ticks := v.elapsed.toNanos / 1000000L)
      },
      Reaction[S](on = Vector(in), effects = Vector(seen, late))((s, v) => (s, seen := v.get(in)))
        .tardy((s, v) => (s, late := v.intendedTag(in).get.relativeTo(v.startTime)))
    )

  /** Source -> Relay -> Sink with `after` on the second link. */
  final class Pipeline(
      coord: Coordination,
      after: Option[Duration] = Some(5.ms),
      sinkMaxwait: Option[Duration] = None,
      stopAt: Int = 0,
      sinkAbsentAfter: Duration = Duration.Zero
  ) extends Federation(coord):
    val src = Federate(Source(10.ms, 6, stopAt))
    val relay = Federate(Relay())
    val sink = Federate(FedSink(10.ms), maxwait = sinkMaxwait)
    override def children = Vector(src, relay, sink)
    override def connections = Vector(
      link(src.out(_.out), relay.in(_.in)),
      link(relay.out(_.out), sink.in(_.in), after, absentAfter = sinkAbsentAfter)
    )

  final class PipelineTwin(after: Option[Duration] = Some(5.ms), stopAt: Int = 0) extends Stateless:
    val src = Child(Source(10.ms, 6, stopAt))
    val relay = Child(Relay())
    val sink = Child(FedSink(10.ms))
    override def children = Vector(src, relay, sink)
    override def connections =
      val last = relay(_.out) ~> sink(_.in)
      Vector(src(_.out) ~> relay(_.in), after.fold(last)(last.after))

  /** LF handbook `DecentralizedZeroDelayLoop`: request and response at the same tag. */
  final class CountPrint extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val t = Timer(Duration.Zero, 10.ms)
    val req = Output[Int]
    val resp = Input[Int]
    val got = Output[Int]
    val late = Output[Long]
    override def timers = Vector(t)
    override def inputs = Vector(resp)
    override def outputs = Vector(req, got, late)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(req))((s, _) =>
        (s.withN(s.n + 1), req := s.n + 1)
      ),
      Reaction[S](on = Vector(resp), effects = Vector(got, late))((s, v) => (s, got := v.get(resp)))
        .tardy { (s, v) =>
          (s, late := v.intendedTag(resp).get.relativeTo(v.startTime).time / 1000000L)
        }
    )

  final class FedDoubler extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in) * 2))
    )

  final class Loop(
      coord: Coordination,
      maxwait: Option[Duration] = None,
      absentAfter: Duration = Duration.Zero
  ) extends Federation(coord):
    val cp = Federate(CountPrint(), maxwait = maxwait)
    val d = Federate(FedDoubler())
    override def children = Vector(cp, d)
    override def connections = Vector(
      link(cp.out(_.req), d.in(_.in)),
      link(d.out(_.out), cp.in(_.resp), absentAfter = absentAfter)
    )

  final class LoopTwin extends Stateless:
    val cp = Child(CountPrint())
    val d = Child(FedDoubler())
    override def children = Vector(cp, d)
    override def connections = Vector(cp(_.req) ~> d(_.in), d(_.out) ~> cp(_.resp))

  /** Trace in a canonical order: by tag, then reaction name. */
  def norm(r: RunResult): Vector[TraceEntry] =
    r.trace.sortBy(e => (e.tag.time, e.tag.microstep, e.reaction))
