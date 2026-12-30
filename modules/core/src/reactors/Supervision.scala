package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import scala.reflect.ClassTag

/** Kinds of [[Fault]], for the rules of a [[Strategy]]. */
// Companion: the enum cases live here.
@caps.assumeSafe
object FaultKind

@caps.assumeSafe
enum FaultKind derives CanEqual:
  case Crashed, DeadlineMissed, WatchdogExpired, Tardy, TooManyRestarts, Escalated

/** An exception as plain data. `text` is its `toString`; `types` are its class name and the names
  * of its superclasses, nearest first, up to `java.lang.Throwable` (JVM binary names, as
  * `Class.getName`). It prints as `text`: `types` follow from the class name.
  */
@caps.assumeSafe
final case class Thrown(text: String, types: Vector[String]):
  /** True if the exception is a `className` or a subclass of it. */
  def is(className: String): Boolean = types.contains(className)
  override def toString: String = text

@caps.assumeSafe
object Thrown:
  /** The data of `e`. The kernel calls it where it catches the exception of a body. */
  def of(e: Throwable): Thrown =
    val chain = Iterator
      .iterate[Class[?]](e.getClass)(_.getSuperclass)
      .takeWhile(c => (c ne null) && (c ne classOf[Object]))
      .map(_.getName)
      .toVector
    Thrown(e.toString, chain)

/** A fault of a supervised reactor, delivered to its supervisor as a logical event. Plain data (no
  * `Throwable`, no physical times), so equal faults compare equal across runs and runtimes.
  * `reactor` is the fully qualified name of the reactor where the fault happened.
  */
// Companion: the enum cases live here.
@caps.assumeSafe
object Fault

@caps.assumeSafe
enum Fault derives CanEqual:
  def reactor: String

  /** A reaction body, deadline handler or watchdog handler threw `error`. */
  case Crashed(reactor: String, reaction: String, error: Thrown)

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
enum Directive derives CanEqual:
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
enum RestartScope derives CanEqual:
  /** Only the child that failed. */
  case OneForOne

  /** All children of the supervisor. */
  case OneForAll

  /** The child that failed and the children after it, in the supervisor's order. */
  case RestForOne

/** How a supervisor handles faults. `crashRules` choose a directive for a crash by the type of its
  * exception (class name, matching subclasses; see [[onCrash]]); `rules` choose a directive by
  * fault kind; other faults get `default`. Precedence: a crash rule, then the kind rule, then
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
    watched: Vector[Watchdog^{}] = Vector.empty[Watchdog^{}],
    crashRules: Vector[(String, Directive)] = Vector.empty
):
  /** The directive for `f`. For a crash, the rule of the nearest type of its exception (its class,
    * then its superclasses) wins, whatever the order of the rules.
    */
  def decide(f: Fault): Directive =
    val byType = f match
      case Fault.Crashed(_, _, e) =>
        e.types.iterator.flatMap(t => crashRules.find(_._1 == t).map(_._2)).nextOption()
      case _ => None
    byType
      .orElse(rules.collectFirst { case (k, d) if k == f.kind => d })
      .getOrElse(default)

  /** Crashes whose exception is an `X` or a subclass of it get directive `d`. A crash rule comes
    * before the rule of [[FaultKind.Crashed]]; of two crash rules, the one of the nearer type wins.
    */
  def onCrash[X <: Throwable](d: Directive)(using c: ClassTag[X]): Strategy =
    onCrashOf(c.runtimeClass.getName, d)

  /** [[onCrash]] by the JVM binary class name (`Class.getName`), for strategies built from data. */
  def onCrashOf(className: String, d: Directive): Strategy =
    copy(crashRules = crashRules.filterNot(_._1 == className) :+ (className -> d))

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
