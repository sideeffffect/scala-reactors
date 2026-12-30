package reactors

import Federation.link

/** Federation programs of the federation, transport and interplay features (and `crosscheck`). Not
  * capture-checked: `Federate.out(_.port)` selectors do not type under capture checking
  * (`wiki/scala/capture-checking-compiler-issues.md`, S2-6). The reactors are in [[FedReactors]].
  */
object FedPrograms:
  export FedReactors.*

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

  /** Trace in a canonical order: by tag, then reaction name. */
  def norm(r: RunResult): Vector[TraceEntry] =
    r.trace.sortBy(e => (e.tag.time, e.tag.microstep, e.reaction))
