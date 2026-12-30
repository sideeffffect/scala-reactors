package reactors

/** Federation programs of the federation, transport and interplay features (and `crosscheck`). The
  * reactors and federations are in [[FedReactors]].
  */
object FedPrograms:
  export FedReactors.*

  /** Trace in a canonical order: by tag, then reaction name. */
  def norm(r: RunResult): Vector[TraceEntry] =
    r.trace.sortBy(e => (e.tag.time, e.tag.microstep, e.reaction))
