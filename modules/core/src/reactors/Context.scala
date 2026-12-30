package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

/** Read-only snapshot given to a reaction body (and a watchdog handler) at one tag. Reads are
  * checked against the reaction's declaration: a port that it neither triggers on, uses nor writes
  * fails.
  *
  * A capability: it reads the live state of the scheduler, so it is valid only while the body runs.
  * The type of a body gives it no way out: a body that stores the view (or a closure over it) in the
  * state, or sends it through a port, does not compile. A `LazyList` can hide it (scala/scala3#27947):
  * a read after the body then fails the run.
  */
trait View extends caps.ExclusiveCapability:
  /** Current tag (absolute). */
  def tag: Tag

  /** Start time of the run (ns since the epoch). */
  def startTime: Long

  /** Logical time since start. */
  def elapsed: Duration = Duration.nanos(tag.time - startTime)

  /** Current tag relative to the start time. */
  def elapsedTag: Tag = tag.relativeTo(startTime)

  /** Physical time (ns since epoch) when the reaction started. */
  def physicalTime: Long

  /** LF `lf_time_physical()`: physical time now. With [[BodyTime.Virtual]]: the start of the body
    * plus its virtual cost.
    */
  def physicalNow: Long

  /** LF `lf_check_deadline(self, false)`: true if physical time is now past the tag plus the
    * deadline of this reaction. To run the handler at once (LF `invoke = true`), call it from the
    * body.
    */
  def deadlineMissed: Boolean

  // Reads take elements as capabilities: the body that reads one captures it.

  /** Value of a port at the current tag, if present. */
  def apply[T](p: Port[T]^): Option[T]

  /** Value of a port at the current tag. Fails if absent. */
  def get[T](p: Port[T]^): T =
    apply(p).getOrElse(throw ReactorError(s"port $p is absent at $elapsedTag"))

  /** Value of a triggering action at the current tag, if present. */
  def apply[T](a: Action[T]^): Option[T]

  /** Value of a triggering action. Fails if absent. */
  def get[T](a: Action[T]^): T =
    apply(a).getOrElse(throw ReactorError(s"action $a is absent at $elapsedTag"))

  /** Values of all channels of a multiport. */
  def values[T](m: MultiPort[T]^): Vector[Option[T]] = m.channels.map(c => apply(c))

  /** Indices of the present channels of a multiport. */
  def presentChannels[T](m: MultiPort[T]^): Vector[Int] =
    m.channels.indices.filter(i => apply(m.channels(i)).isDefined).toVector

  def present(p: Port[?]^): Boolean = apply(p).isDefined
  def present(m: MultiPort[?]^): Boolean = m.channels.exists(c => apply(c).isDefined)
  def present(a: Action[?]^): Boolean = apply(a).isDefined
  def present(t: Timer^): Boolean
  def present(b: Builtin^): Boolean
  def present(w: Watchdog^): Boolean

  /** LF `in->intended_tag`: the tag a message on `p` was sent for. It differs from [[tag]] only for
    * a tardy message. None if `p` is absent.
    */
  def intendedTag[T](p: Port[T]^): Option[Tag]

/** One effect of a reaction body. It names its element (a pure view): build effects with the
  * element's methods (`p := v`, `a.scheduled(v)`, ...), which type them by the element.
  */
// Companion: the enum cases live here.
@caps.assumeSafe
object Effect

@caps.assumeSafe
enum Effect:
  case SetPort[T](port: Port[T]^{}, value: T)
  case Schedule[T](action: Action[T]^{}, value: T, extra: Duration)
  case SetMode(transition: ModeTransition^{})
  case RequestStop
  case WatchdogStart(watchdog: Watchdog^{}, extra: Duration)
  case WatchdogStop(watchdog: Watchdog^{})

  /** LF `lf_update_deadline(self, d)`: the deadline of this reaction is `d` from the next run on,
    * also at later tags. Inferred deadlines do not change.
    */
  case UpdateDeadline(delay: Duration)

/** Effects of a reaction body, applied in order. The capture set of an `Effects` value names the
  * elements it acts on (`(out := 1) ++ a.scheduled(2)`: `Effects^{out, a}`); a typed body must
  * return effects on its declared effects only. The constructor and `items` are private to
  * `reactors`: with them a body could rebuild the value without its capture set.
  */
final case class Effects private[reactors] (private[reactors] val items: Vector[Effect]):
  def ++(o: Effects^): Effects^{this, o} = Effects(items ++ o.items)

@caps.assumeSafe
object Effects:
  val none: Effects = Effects(Vector.empty)

  /** A mode transition (declare `t` among the reaction's effects). */
  def mode(t: ModeTransition^): Effects^{t} = Effects(Vector(Effect.SetMode(Untracked(t))))

  /** Requests a stop at the next microstep (fast mode with enclaves: after the stop lookahead). */
  val stop: Effects = Effects(Vector(Effect.RequestStop))

  /** See [[Effect.UpdateDeadline]]. */
  def updateDeadline(d: Duration): Effects = Effects(Vector(Effect.UpdateDeadline(d)))

  /** All of `es`, in order. `C`: the union of their capture sets. */
  def all[C^](es: IterableOnce[Effects^{C}]): Effects^{C} =
    Effects(es.iterator.flatMap(_.items).toVector)

  /** `es` only if `cond`. */
  def when[C^](cond: Boolean)(es: => Effects^{C}): Effects^{C} = if cond then es else none

/** Thread-safe entry point for a physical action, for callbacks on foreign threads. */
trait PhysicalHandle[T]:

  /** Schedules at current physical time + min_delay + extra. Does not block. */
  def schedule(v: T, extra: Duration = Duration.Zero): Unit

  /** Start time of the run (ns since the epoch), known when the source starts: a source may time
    * its events from it (LF `lf_time_start()`).
    */
  def startTime: Long

/** Where the events of a physical action come from, as data. The engine calls `start` with a handle
  * for the action when its reactor starts (at the start of the run, or at its creation by a
  * mutation); `start` returns the function that stops the source, which the engine calls at the end
  * of the run or when the reactor is deleted. The source owns its threads.
  */
final case class Source[T](start: PhysicalHandle[T] -> (() -> Unit))

@caps.assumeSafe
object Source:
  /** A callback source: `Source.callback(emit => { register(emit); () => unregister() })`. */
  def callback[T](start: PhysicalHandle[T] -> (() -> Unit)): Source[T] = Source(start)
