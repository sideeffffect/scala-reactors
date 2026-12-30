package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

/** Kinds of [[Fault]], for the rules of a [[Strategy]]. */
// Companion: the enum cases live here.
@caps.assumeSafe
object FaultKind

@caps.assumeSafe
enum FaultKind:
  case Crashed, DeadlineMissed, WatchdogExpired, Tardy, TooManyRestarts, Escalated

/** A fault of a supervised reactor, delivered to its supervisor as a logical event. Plain data (no
  * `Throwable`, no physical times), so equal faults compare equal across runs and runtimes.
  * `reactor` is the fully qualified name of the reactor where the fault happened.
  */
// Companion: the enum cases live here.
@caps.assumeSafe
object Fault

@caps.assumeSafe
enum Fault:
  def reactor: String

  /** A reaction body, deadline handler or watchdog handler threw `error` (its `toString`). */
  case Crashed(reactor: String, reaction: String, error: String)

  /** A reaction declared with `deadlineFault` started too late; its body did not run. */
  case DeadlineMissed(reactor: String, reaction: String)

  /** A watchdog in the strategy's `watched` list expired. */
  case WatchdogExpired(reactor: String, watchdog: String)

  /** A message on a connection between enclaves arrived after its receiver had passed its tag
    * (possible only with `maxwait`); it was delivered at `actual` instead of `intended`. Tags are
    * relative to the start time.
    */
  case Tardy(reactor: String, port: String, intended: Tag, actual: Tag)

  /** A supervisor needed more than `restarts` restarts within `within` of logical time. It stopped
    * all its children and reports `last`, the fault it could not handle. `reactor` is the owner of
    * the supervisor.
    */
  case TooManyRestarts(
      reactor: String,
      supervisor: String,
      restarts: Int,
      within: Duration,
      last: Fault
  )

  /** A supervisor passed `fault` up (directive `Escalate`). `reactor` is the supervisor's owner. */
  case Escalated(reactor: String, supervisor: String, fault: Fault)

  def kind: FaultKind = this match
    case _: Crashed         => FaultKind.Crashed
    case _: DeadlineMissed  => FaultKind.DeadlineMissed
    case _: WatchdogExpired => FaultKind.WatchdogExpired
    case _: Tardy           => FaultKind.Tardy
    case _: TooManyRestarts => FaultKind.TooManyRestarts
    case _: Escalated       => FaultKind.Escalated

/** What a supervisor does with a fault of one of its children. */
// Companion: the enum cases live here.
@caps.assumeSafe
object Directive:
  /** `Switch` from capture-checked code: takes a tracked transition. */
  def switch(t: ModeTransition^): Directive = Switch(Untracked(t))

@caps.assumeSafe
enum Directive:
  /** Keep the child and its state; only the failed reaction's effects are lost. */
  case Resume

  /** Stop the affected children at the next microstep and start them again, with fresh state, at
    * `restartDelay` after the fault (one microstep if zero). Counts towards the restart intensity.
    */
  case Restart

  /** Stop the affected children at the next microstep. They never react again unless a restart of
    * an enclosing reactor starts them.
    */
  case Stop

  /** Pass the fault to the supervisor of the supervisor's owner, as [[Fault.Escalated]]. */
  case Escalate

  /** Fallback: the supervisor's owner takes the mode transition at the end of the fault's tag. */
  case Switch(transition: ModeTransition^{})

/** Which children a `Restart` or `Stop` affects (Erlang/OTP restart strategies). */
// Companion: the enum cases live here.
@caps.assumeSafe
object RestartScope

@caps.assumeSafe
enum RestartScope:
  /** Only the child that failed. */
  case OneForOne

  /** All children of the supervisor. */
  case OneForAll

  /** The child that failed and the children after it, in the supervisor's order. */
  case RestForOne

/** How a supervisor handles faults. `rules` choose a directive by fault kind; other faults get
  * `default`. Restart intensity as in Erlang/OTP, in logical time: a `Restart` that would make more
  * than `maxRestarts` restarts within `within` stops all children and escalates
  * [[Fault.TooManyRestarts]]. `watched` watchdogs report [[Fault.WatchdogExpired]] when they
  * expire.
  */
final case class Strategy(
    scope: RestartScope = RestartScope.OneForOne,
    default: Directive = Directive.Restart,
    rules: Vector[(FaultKind, Directive)] = Vector.empty,
    restartDelay: Duration = Duration.Zero,
    maxRestarts: Int = 1,
    within: Duration = Duration.nanos(5000000000L),
    watched: Vector[Watchdog^{}] = Vector.empty[Watchdog^{}]
):
  /** The directive for `f`. */
  def decide(f: Fault): Directive =
    rules.collectFirst { case (k, d) if k == f.kind => d }.getOrElse(default)

  /** Faults of kind `k` get directive `d`. */
  def on(k: FaultKind, d: Directive): Strategy =
    copy(rules = rules.filterNot(_._1 == k) :+ (k -> d))

  /** Faults without a rule get directive `d`. */
  def otherwise(d: Directive): Strategy = copy(default = d)

  /** A restart happens `d` after the fault; the children stay stopped until then. */
  def restartAfter(d: Duration): Strategy = copy(restartDelay = d)

  /** At most `n` restarts within `period` of logical time. */
  def intensity(n: Int, period: Duration): Strategy = copy(maxRestarts = n, within = period)

  /** Expiry of these watchdogs (in supervised children) is a [[Fault.WatchdogExpired]]. */
  def watching[C^](ws: (Watchdog^{C})*): Strategy =
    copy(watched = watched ++ ws.map(w => Untracked(w)))

@caps.assumeSafe
object Strategy:
  val oneForOne: Strategy = Strategy()
  val oneForAll: Strategy = Strategy(scope = RestartScope.OneForAll)
  val restForOne: Strategy = Strategy(scope = RestartScope.RestForOne)
