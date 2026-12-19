package reactors.cap

import language.experimental.captureChecking

import reactors.{Duration, FaultKind, RestartScope}

/** What a supervisor does with a fault (see [[reactors.Directive]]). */
type Directive = reactors.Directive

/** The directives; [[Switch]] takes a transition of the capability DSL (`Down.reset`). */
@caps.assumeSafe
object Directive:
  val Resume: Directive = reactors.Directive.Resume
  val Restart: Directive = reactors.Directive.Restart
  val Stop: Directive = reactors.Directive.Stop
  val Escalate: Directive = reactors.Directive.Escalate

  /** Switch the supervisor's reactor to a mode (LF `reset(M)` / `history(M)`). */
  def Switch(t: Transition^): Directive = reactors.Directive.Switch(t.core)

/** A supervision strategy (see [[reactors.Strategy]]). */
type Strategy = reactors.Strategy

/** [[reactors.Strategy]] with watchdogs of the capability DSL. */
@caps.assumeSafe
object Strategy:
  def apply(
      scope: RestartScope = RestartScope.OneForOne,
      default: Directive = reactors.Directive.Restart,
      rules: Vector[(FaultKind, Directive)] = Vector.empty,
      restartDelay: Duration = Duration.Zero,
      maxRestarts: Int = 1,
      within: Duration = Duration.nanos(5000000000L),
      watched: Vector[Watchdog] = Vector.empty
  ): Strategy =
    reactors.Strategy(scope, default, rules, restartDelay, maxRestarts, within, watched.asInstanceOf[Vector[Watchdog^{}]].map(_.core))
