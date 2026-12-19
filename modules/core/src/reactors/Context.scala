package reactors

import language.experimental.captureChecking

/** What a reaction body can do. `E` is the set of effects the reaction declares: writing a port,
  * scheduling an action, starting a watchdog or switching a mode needs `Ctx[e.type]` for that
  * element `e` (see [[Port.set]]). Contravariant, so `Ctx[a.type | b.type]` permits both and
  * `Ctx[Nothing]` (any context) permits reads. A capability: it cannot outlive the reaction
  * (capture checking), and a copy kept anyway fails at run time.
  */
@caps.assumeSafe
trait Ctx[-E] extends caps.SharedCapability:
  def tag: Tag
  def startTime: Long

  /** Logical time since start. */
  def elapsed: Duration = Duration.nanos(tag.time - startTime)

  private[reactors] def rc: ReactionContext

/** The context of a body that may read the physical clock but has no deadline: a watchdog handler
  * (physical time triggers it anyway). It has no `checkDeadline` or `updateDeadline`, and the
  * handler's effects are actions only (`Reactor.watchdog`), so a port write, a mode switch or a
  * watchdog start does not compile in a handler.
  */
@caps.assumeSafe
trait ClockCtx[-E] extends Ctx[E]:

  /** Physical time (ns since epoch) when the reaction started. */
  def physicalTime: Long

  /** LF `lf_time_physical()`: physical time (ns since epoch) now, inside the body. */
  def physicalNow(): Long

  /** LF `lf_sleep(d)`: the body takes `d` more physical time. */
  def sleep(d: Duration): Unit

/** The context of a body that may read physical time: a reaction declared with `withPhysicalTime`
  * (or `physicalReaction`), and deadline and tardy handlers (physical time triggers them anyway).
  */
@caps.assumeSafe
trait PhysicalCtx[-E] extends ClockCtx[E]:

  /** LF `lf_check_deadline(self, invoke)`: true if physical time is now past the tag plus the
    * deadline of this reaction; then, with `invokeHandler`, the deadline handler runs at once.
    */
  def checkDeadline(invokeHandler: Boolean): Boolean

  /** LF `lf_update_deadline(self, d)`: the deadline of this reaction is `d` from now on, also at
    * later tags. The inferred deadlines do not change.
    */
  def updateDeadline(d: Duration): Unit

/** The context of a mutation body: a [[Ctx]] that may also change the structure of the program
  * ([[Mutation.create]], [[Mutation.connect]], ...). The changes take effect after the level of the
  * mutation, in call order.
  */
@caps.assumeSafe
trait MutCtx[-E] extends Ctx[E]

/** The engine side of a context: untyped access to everything. The typed DSL ([[Ctx]]) forwards to
  * it; the engine still checks declarations at run time for code that calls it directly.
  */
@caps.assumeSafe
trait ReactionContext extends PhysicalCtx[Any]:
  private[reactors] final def rc: ReactionContext = this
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

  /** Records a structural change of a mutation. */
  def change(c: Change): Unit

  /** The random numbers of this reaction run (`uses[Rng]`, feature 034). */
  def random: SplitMix = throw ReactorError("random numbers are not available in this context")

  /** Where external I/O goes (`uses[Io]`, feature 034). */
  def io: IoDriver = throw ReactorError("I/O is not available in this context")

  /** LF `in->intended_tag`: the tag a message on `p` was sent for. It differs from [[tag]] only for
    * a tardy message. None if `p` is absent.
    */
  def intendedTag[T](p: Port[T]): Option[Tag] = read(p).map(_ => tag)

/** Read-only snapshot given to a pure reaction. */
@caps.assumeSafe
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
@caps.assumeSafe
enum Effect:
  case SetPort[T](port: Port[T], value: T)
  case Schedule[T](action: Action[T], value: T, extra: Duration)
  case SetState[T](state: State[T], value: T)
  case SetMode(mode: Mode)
  case RequestStop
  case WatchdogStart(watchdog: Watchdog, extra: Duration)
  case WatchdogStop(watchdog: Watchdog)

/** Effects of a pure reaction, applied in order. `K` is the set of elements they need declared as
  * effects (covariant: `a := 1 ++ b := 2` needs `a` and `b`).
  */
@caps.assumeSafe
final case class Effects[+K](items: Vector[Effect]):
  def ++[K2](o: Effects[K2]): Effects[K | K2] = Effects(items ++ o.items)

@caps.assumeSafe
object Effects:
  val none: Effects[Nothing] = Effects(Vector.empty)
  def setMode(m: Mode): Effects[m.reset.type & m.history.type] = Effects(Vector(Effect.SetMode(m)))
  val stop: Effects[Nothing] = Effects(Vector(Effect.RequestStop))
  def all[K](es: IterableOnce[Effects[K]]): Effects[K] = Effects(
    es.iterator.flatMap(_.items).toVector
  )

/** Thread-safe entry point for a physical action, for callbacks on foreign threads. */
@caps.assumeSafe
trait PhysicalHandle[T]:

  /** Schedules at current physical time + min_delay + extra. Does not block. */
  def schedule(v: T, extra: Duration = Duration.Zero): Unit

  /** The program's start time (ns since the epoch), LF `lf_time_start()`, which reactor-c lets any
    * thread call: a source thread times its events from it.
    */
  def startTime: Long

/** The context a body gets: it forwards to `c` (and `v`) only until [[close]], which the engine
  * calls when the body returns. A context kept after its reaction fails with a [[ReactorError]]
  * instead of writing into a finished reaction.
  */
private[reactors] final class LiveContext(c: ReactionContext, v: Option[View])
    extends ReactionContext
    with MutCtx[Any]
    with View:
  @volatile private var open = true
  def close(): Unit = open = false
  private def ctx: ReactionContext =
    if !open then throw ReactorError("reaction context used after its reaction")
    c
  private def view: View =
    ctx
    v.getOrElse(throw ReactorError("this context has no view"))

  def tag: Tag = ctx.tag
  def startTime: Long = ctx.startTime
  override def elapsed: Duration = ctx.elapsed
  def physicalTime: Long = ctx.physicalTime
  def physicalNow(): Long = ctx.physicalNow()
  def sleep(d: Duration): Unit = ctx.sleep(d)
  def checkDeadline(invokeHandler: Boolean): Boolean = ctx.checkDeadline(invokeHandler)
  def updateDeadline(d: Duration): Unit = ctx.updateDeadline(d)
  def read[T](p: Port[T]): Option[T] = ctx.read(p)
  def write[T](p: Port[T], v: T): Unit = ctx.write(p, v)
  def readAction[T](a: Action[T]): Option[T] = ctx.readAction(a)
  def schedule[T](a: Action[T], v: T, extra: Duration): Unit = ctx.schedule(a, v, extra)
  def stateGet[T](s: State[T]): T = ctx.stateGet(s)
  def stateSet[T](s: State[T], v: T): Unit = ctx.stateSet(s, v)
  def timerPresent(t: Timer): Boolean = ctx.timerPresent(t)
  def builtinPresent(b: Builtin): Boolean = ctx.builtinPresent(b)
  def setMode(m: Mode): Unit = ctx.setMode(m)
  def requestStop(): Unit = ctx.requestStop()
  def physicalHandle[T](a: Action[T]): PhysicalHandle[T] = ctx.physicalHandle(a)
  def watchdogStart(w: Watchdog, extra: Duration): Unit = ctx.watchdogStart(w, extra)
  def watchdogStop(w: Watchdog): Unit = ctx.watchdogStop(w)
  def watchdogPresent(w: Watchdog): Boolean = ctx.watchdogPresent(w)
  def change(c: Change): Unit = ctx.change(c)
  override def random: SplitMix = ctx.random
  override def io: IoDriver = ctx.io
  override def intendedTag[T](p: Port[T]): Option[Tag] = ctx.intendedTag(p)

  def apply[T](p: Port[T]): Option[T] = view(p)
  def apply[T](s: State[T]): T = view(s)
  def apply[T](a: Action[T]): Option[T] = view(a)
  def values[T](m: MultiPort[T]): Vector[Option[T]] = view.values(m)
  def present(t: Timer): Boolean = view.present(t)
  def present(b: Builtin): Boolean = view.present(b)
  def present(w: Watchdog): Boolean = view.present(w)

private[reactors] object LiveContext:

  /** Runs `f` with a context that closes when `f` returns. */
  def using[A](c: ReactionContext, v: Option[View])(f: LiveContext => A): A =
    val live = LiveContext(c, v)
    try f(live)
    finally live.close()

// Companions, so that safe code may use the cases and the synthetic `apply`.
@caps.assumeSafe
object Effect
