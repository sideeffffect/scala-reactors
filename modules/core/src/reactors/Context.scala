package reactors

/** What a running imperative reaction can see and do. Valid only during the call. */
trait ReactionContext:
  def tag: Tag
  def startTime: Long

  /** Logical time since start. */
  def elapsed: Duration = Duration.nanos(tag.time - startTime)

  /** Physical time (ns since epoch) when the reaction started. */
  def physicalTime: Long

  /** LF `lf_time_physical()`: physical time (ns since epoch) now, inside the body. */
  def physicalNow(): Long

  /** LF `lf_sleep(d)`: the body takes `d` more physical time. */
  def sleep(d: Duration): Unit

  /** LF `lf_check_deadline(self, invoke)`: true if physical time is now past the tag plus the
    * deadline of this reaction; then, with `invokeHandler`, the deadline handler runs at once.
    */
  def checkDeadline(invokeHandler: Boolean): Boolean

  /** LF `lf_update_deadline(self, d)`: the deadline of this reaction is `d` from now on, also at
    * later tags. The inferred deadlines do not change.
    */
  def updateDeadline(d: Duration): Unit
  def read[T](p: Port[T]): Option[T]
  def write[T](p: Port[T], v: T): Unit
  def readAction[T](a: Action[T]): Option[T]
  def schedule[T](a: Action[T], v: T, extra: Duration): Unit
  def stateGet[T](s: State[T]): T
  def stateSet[T](s: State[T], v: T): Unit
  def timerPresent(t: Timer): Boolean
  def builtinPresent(b: Builtin): Boolean
  def setMode(m: Mode): Unit
  def requestStop(): Unit
  def physicalHandle[T](a: Action[T]): PhysicalHandle[T]
  def watchdogStart(w: Watchdog, extra: Duration): Unit
  def watchdogStop(w: Watchdog): Unit
  def watchdogPresent(w: Watchdog): Boolean

  /** LF `in->intended_tag`: the tag a message on `p` was sent for. It differs from [[tag]] only for
    * a tardy message. None if `p` is absent.
    */
  def intendedTag[T](p: Port[T]): Option[Tag] = read(p).map(_ => tag)

/** Read-only snapshot given to a pure reaction. */
trait View:
  def tag: Tag
  def elapsed: Duration
  def apply[T](p: Port[T]): Option[T]
  def apply[T](s: State[T]): T
  def apply[T](a: Action[T]): Option[T]
  def values[T](m: MultiPort[T]): Vector[Option[T]]
  def present(t: Timer): Boolean
  def present(b: Builtin): Boolean
  def present(w: Watchdog): Boolean

/** One effect of a pure reaction. */
enum Effect:
  case SetPort[T](port: Port[T], value: T)
  case Schedule[T](action: Action[T], value: T, extra: Duration)
  case SetState[T](state: State[T], value: T)
  case SetMode(mode: Mode)
  case RequestStop
  case WatchdogStart(watchdog: Watchdog, extra: Duration)
  case WatchdogStop(watchdog: Watchdog)

/** Effects of a pure reaction, applied in order. */
final case class Effects(items: Vector[Effect]):
  def ++(o: Effects): Effects = Effects(items ++ o.items)

object Effects:
  val none: Effects = Effects(Vector.empty)
  def setMode(m: Mode): Effects = Effects(Vector(Effect.SetMode(m)))
  val stop: Effects = Effects(Vector(Effect.RequestStop))
  def all(es: IterableOnce[Effects]): Effects = Effects(es.iterator.flatMap(_.items).toVector)

/** Thread-safe entry point for a physical action, for callbacks on foreign threads. */
trait PhysicalHandle[T]:

  /** Schedules at current physical time + min_delay + extra. Does not block. */
  def schedule(v: T, extra: Duration = Duration.Zero): Unit

// Helpers usable inside imperative reaction bodies.

def tag(using ctx: ReactionContext): Tag = ctx.tag
def elapsed(using ctx: ReactionContext): Duration = ctx.elapsed
def physicalTime(using ctx: ReactionContext): Long = ctx.physicalTime
def setMode(m: Mode)(using ctx: ReactionContext): Unit = ctx.setMode(m)
def requestStop()(using ctx: ReactionContext): Unit = ctx.requestStop()
def startTime(using ctx: ReactionContext): Long = ctx.startTime

/** LF `lf_time_physical()`. See [[ReactionContext.physicalNow]]. */
def physicalNow(using ctx: ReactionContext): Long = ctx.physicalNow()

/** LF `lf_sleep(d)`. See [[ReactionContext.sleep]]. */
def sleep(d: Duration)(using ctx: ReactionContext): Unit = ctx.sleep(d)

/** LF `lf_check_deadline(self, invoke)`. See [[ReactionContext.checkDeadline]]. */
def checkDeadline(invokeHandler: Boolean = true)(using ctx: ReactionContext): Boolean =
  ctx.checkDeadline(invokeHandler)

/** LF `lf_update_deadline(self, d)`. See [[ReactionContext.updateDeadline]]. */
def updateDeadline(d: Duration)(using ctx: ReactionContext): Unit = ctx.updateDeadline(d)

/** LF `in->intended_tag`, absolute. See [[ReactionContext.intendedTag]]. */
def intendedTag[T](p: Port[T])(using ctx: ReactionContext): Option[Tag] = ctx.intendedTag(p)

/** Current tag relative to the start time. */
def elapsedTag(using ctx: ReactionContext): Tag = ctx.tag.relativeTo(ctx.startTime)
