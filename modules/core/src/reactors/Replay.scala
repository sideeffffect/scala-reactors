package reactors

/** Re-execution of reactions (feature 034). The engine runs a body into a buffer and commits the
  * buffer later, so a body can run again on the same snapshot (the port and action values of the
  * tag, the state before the commit, the same [[Rng]] seed) without side effects. Today
  * [[RunConfig.verifyDeterminism]] uses it to check that pure reactions are deterministic. Rollback
  * and speculative execution can use the same two parts: [[replayable]] (which reactions may run
  * again) and [[Outcome]] (what one run did, comparable and committable later).
  */
@caps.assumeSafe
object Replay:

  /** What one run of a body did, by element name. `after`: count of side effects outside the tag
    * (physical schedules, real-time watchdogs; `Engine.After`), compared by count only.
    */
  final case class Outcome(
      writes: Vector[(String, Any)],
      schedules: Vector[(String, Any, Duration)],
      states: Vector[(String, Any)],
      mode: Option[String],
      stop: Boolean,
      watchdogs: Vector[(String, Option[Duration])],
      after: Int
  )

  /** True if `r` may run again: it is pure (no [[Io]], no physical time) and not a mutation (a
    * mutation creates new reactor objects in each run). `ownBody`: the body that runs is the
    * reaction's own, not a deadline or tardy handler (physical time chose it).
    */
  def replayable(r: Reaction, ownBody: Boolean): Boolean =
    r.isPure && !r.isMutation && ownBody

  /** None if both runs did the same; else the first difference. */
  def diff(a: Outcome, b: Outcome): Option[String] =
    def part(what: String, x: Any, y: Any): Option[String] =
      Option.unless(x.equals(y))(s"$what: first $x, then $y")
    part("writes", a.writes, b.writes)
      .orElse(part("schedules", a.schedules, b.schedules))
      .orElse(part("state", a.states, b.states))
      .orElse(part("mode", a.mode, b.mode))
      .orElse(part("stop", a.stop, b.stop))
      .orElse(part("watchdogs", a.watchdogs, b.watchdogs))
      .orElse(part("outside effects", a.after, b.after))
