package reactors.safe

import language.experimental.captureChecking

import reactors.{Duration, ReactionContext, Tag}

/** What a running safe reaction can do: the logical time. A capability: it cannot leave the
  * reaction (capture checking), and a copy kept anyway fails at run time.
  */
@caps.assumeSafe
sealed class Ctx private[safe] (private[safe] val rc: ReactionContext)
    extends caps.SharedCapability:
  def tag: Tag = rc.tag

  /** Logical time since start. */
  def elapsed: Duration = rc.elapsed

/** The context of a reaction triggered by a physical action: it can also read physical time. */
@caps.assumeSafe
final class PhysicalCtx private[safe] (rc: ReactionContext) extends Ctx(rc):

  /** Physical time (ns since epoch) when the reaction started. */
  def physicalTime: Long = rc.physicalTime

  /** Physical time (ns since epoch) now. */
  def physicalNow(): Long = rc.physicalNow()

/** Permission to use effect `e`, given (as a context parameter) only to the reactions that
  * declare `e`; `E` is the singleton type of `e`. A capability: it cannot leave the reaction.
  */
@caps.assumeSafe
final class Handle[+E <: Effect] private[safe] (private[safe] val rc: ReactionContext)
    extends caps.SharedCapability

@caps.assumeSafe
object Handle:
  private[safe] def apply[E <: Effect](rc: ReactionContext): Handle[E]^ = new Handle[E](rc)

/** Can trigger a reaction. */
@caps.assumeSafe
sealed trait Trigger:
  private[safe] def triggerRef: reactors.TriggerRef

/** Can be read by a reaction that does not trigger on it (`uses`). */
@caps.assumeSafe
sealed trait Source:
  private[safe] def sourceRef: reactors.SourceRef

/** Can be an effect of a reaction; the reaction gets a [[Handle]] of it. */
@caps.assumeSafe
sealed trait Effect:
  private[safe] def effectRef: reactors.EffectRef

/** A port of a safe reactor. */
@caps.assumeSafe
sealed abstract class Port[T] private[safe] (val core: reactors.Port[T])
    extends Trigger
    with Source
    with Effect:
  private[safe] def triggerRef = core
  private[safe] def sourceRef = core
  private[safe] def effectRef = core
  def name: String = core.name

  /** Value at the current tag, if present. */
  def getOption(using c: Ctx): Option[T] = c.rc.read(core)

  /** Value at the current tag. Fails if absent. */
  def get(using c: Ctx): T = core.get(using c.rc)
  def isPresent(using c: Ctx): Boolean = c.rc.read(core).isDefined

  /** Makes the port present with value `v` at the current tag. Only in a reaction that declares
    * this port as an effect.
    */
  def set(v: T)(using h: Handle[this.type]^): Unit = h.rc.write(core, v)
  override def toString: String = core.toString

@caps.assumeSafe
final class Input[T] private[safe] (core: reactors.Input[T]) extends Port[T](core)

@caps.assumeSafe
final class Output[T] private[safe] (core: reactors.Output[T]) extends Port[T](core)

@caps.assumeSafe
final class Timer private[safe] (val core: reactors.Timer) extends Trigger:
  private[safe] def triggerRef = core
  def isPresent(using c: Ctx): Boolean = c.rc.timerPresent(core)
  override def toString: String = core.toString

/** `startup` or `shutdown` of a safe reactor. */
@caps.assumeSafe
final class Builtin private[safe] (val core: reactors.Builtin) extends Trigger:
  private[safe] def triggerRef = core
  def isPresent(using c: Ctx): Boolean = c.rc.builtinPresent(core)
  override def toString: String = core.toString

/** A logical or physical action. */
@caps.assumeSafe
sealed abstract class Action[T] private[safe] (val core: reactors.Action[T])
    extends Trigger
    with Effect:
  private[safe] def triggerRef = core
  private[safe] def effectRef = core
  def getOption(using c: Ctx): Option[T] = c.rc.readAction(core)
  def get(using c: Ctx): T = core.get(using c.rc)
  def isPresent(using c: Ctx): Boolean = c.rc.readAction(core).isDefined

  /** Schedules the action at `min_delay + extra` after the current tag. Only in a reaction that
    * declares this action as an effect.
    */
  def schedule(v: T, extra: Duration = Duration.Zero)(using h: Handle[this.type]^): Unit =
    h.rc.schedule(core, v, extra)
  override def toString: String = core.toString

@caps.assumeSafe
final class LogicalAction[T] private[safe] (core: reactors.Action[T]) extends Action[T](core)

/** A physical action. Code outside the program schedules it through `core` (see
  * [[reactors.Action.handle]]); only reactions it triggers see physical time.
  */
@caps.assumeSafe
final class PhysicalAction[T] private[safe] (core: reactors.Action[T]) extends Action[T](core)

/** State of a safe reactor: the only mutable state it has. */
@caps.assumeSafe
final class State[T] private[safe] (val core: reactors.State[T]):
  def get(using c: Ctx): T = c.rc.stateGet(core)
  def apply()(using c: Ctx): T = c.rc.stateGet(core)
  def set(v: T)(using c: Ctx): Unit = c.rc.stateSet(core, v)
  def update(f: T => T)(using c: Ctx): Unit = c.rc.stateSet(core, f(c.rc.stateGet(core)))
  override def toString: String = core.toString

/** A mode transition, as an effect: [[Mode.reset]] or [[Mode.history]]. */
@caps.assumeSafe
final class ModeTransition private[safe] (val mode: Mode, history: Boolean) extends Effect:
  private[safe] def effectRef = if history then mode.core.history else mode.core.reset

  /** Takes this transition at the end of the tag. Only in a reaction that declares it. */
  def switch()(using h: Handle[this.type]^): Unit = h.rc.setMode(mode.core)

/** A mode of a safe reactor. */
@caps.assumeSafe
final class Mode private[safe] (val core: reactors.Mode):

  /** Reset transition to this mode (LF `reset(M)`). */
  val reset: ModeTransition = ModeTransition(this, history = false)

  /** History transition to this mode (LF `history(M)`). */
  val history: ModeTransition = ModeTransition(this, history = true)
  override def toString: String = core.toString

/** A reaction of a safe reactor. */
@caps.assumeSafe
final class Reaction private[safe] (val core: reactors.Reaction, physical: Boolean):

  /** LF `deadline(d) {= handler =}`: the handler runs instead of the body when it is late. */
  inline def deadline(d: Duration)(handler: Ctx ?=> Unit): Reaction =
    withDeadline(d, handler, Determinism.inspect[Ctx ?=> Unit](handler))

  private[safe] def withDeadline(d: Duration, handler: Ctx ?=> Unit, code: String): Reaction =
    val run: ReactionContext => Unit = rc =>
      val c = if physical then PhysicalCtx(rc) else Ctx(rc)
      handler(using c)
    val _ = core.setDeadline(reactors.Deadline(d, Some(reactors.Body.Imperative(run, code))))
    this

private[safe] object Bodies:

  /** A core body that gives `body` a fresh context of type `C`. */
  def imperative[K <: Clock](physical: Boolean, body: CtxOf[K]^ ?=> Unit, code: String): reactors.Body =
    reactors.Body.Imperative(
      rc =>
        val c = if physical then PhysicalCtx(rc) else Ctx(rc)
        body(using c.asInstanceOf[CtxOf[K]]),
      code
    )

/** Which clocks a reaction body may read: logical time only, or also physical time. */
sealed trait Clock
final abstract class LogicalClock extends Clock
final abstract class PhysicalClock extends Clock

/** The context type of a body for clock `K`. */
type CtxOf[K <: Clock] = K match
  case PhysicalClock => PhysicalCtx
  case LogicalClock  => Ctx

/** Time for safe code: the core `Duration` and its operations, through an `@assumeSafe` object
  * (safe code cannot refer to the core ones). `import reactors.safe.time.*`.
  */
@caps.assumeSafe
object time:
  type Duration = reactors.Duration
  val Zero: Duration = reactors.Duration.Zero

  extension (n: Long)
    def ns: Duration = reactors.ns(n)
    def us: Duration = reactors.us(n)
    def ms: Duration = reactors.ms(n)
    def sec: Duration = reactors.sec(n)
    def minutes: Duration = reactors.minutes(n)

  extension (n: Int)
    def ns: Duration = reactors.ns(n.toLong)
    def us: Duration = reactors.us(n.toLong)
    def ms: Duration = reactors.ms(n.toLong)
    def sec: Duration = reactors.sec(n.toLong)
    def minutes: Duration = reactors.minutes(n.toLong)

  extension (d: Duration)
    def toNanos: Long = reactors.Duration.toNanos(d)
    def +(o: Duration): Duration = reactors.Duration.+(d)(o)
    def -(o: Duration): Duration = reactors.Duration.-(d)(o)
    def <(o: Duration): Boolean = reactors.Duration.<(d)(o)
    def <=(o: Duration): Boolean = reactors.Duration.<=(d)(o)
    def isZero: Boolean = reactors.Duration.isZero(d)
