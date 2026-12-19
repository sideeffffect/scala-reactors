package reactors.cap

import language.experimental.captureChecking
import language.experimental.separationChecking

import caps.unsafe.unsafeAssumePure

import reactors.{Copy, Duration, PhysicalHandle, Tag}

// Elements are capabilities (`caps.Mutable`), fresh per reactor: reading is a normal method and
// needs the read-only capability (`e.rd`); writing is an `update` method and needs the full one.
// A body may use only what its builder declares (see `ReactionBuilder`).

/** A declared element of a reactor. */
@caps.assumeSafe
sealed trait Element extends caps.Mutable

/** An element that can trigger a reaction. */
@caps.assumeSafe
sealed trait Trigger extends Element:
  private[cap] def triggerRef: reactors.TriggerRef

/** A port a reaction can read without being triggered by it (LF source). */
@caps.assumeSafe
sealed trait Source extends Trigger:
  private[cap] def sourceRef: reactors.SourceRef

/** An element a reaction can write (LF effect). */
@caps.assumeSafe
sealed trait Effect extends Element:
  private[cap] def effectRef: reactors.EffectRef

/** A port: an input or output of a reactor. In the reactor that writes it (its owner for an
  * output, the parent for a child's input) it is an effect. Messages are read-only: [[get]] gives
  * the value as a pure type, [[take]] a copy the reader may change, [[give]] sends a mutable value
  * without a copy and consumes it.
  */
@caps.assumeSafe
sealed abstract class Port[T] private[cap] (private[cap] val core: reactors.Port[T])
    extends Source,
      Effect:
  private[cap] def triggerRef: reactors.TriggerRef = core
  private[cap] def sourceRef: reactors.SourceRef = core
  private[cap] def effectRef: reactors.EffectRef = core
  def name: String = core.fqn

  def isPresent(using c: Ctx): Boolean = c.rc.read(core).isDefined
  def getOption(using c: Ctx): Option[T] = c.rc.read(core)
  def get(using c: Ctx): T = c.rc.read(core).getOrElse(absent(s"port $name"))

  /** A fresh copy of the value that the reader may change (LF `mutable input`). */
  def take(using c: Ctx, cp: Copy[? <: T]): T^ = cp.asInstanceOf[Copy[T]].copy(get)

  /** LF `in->intended_tag`: the tag a message was sent for (differs for a tardy message). */
  def intendedTag(using c: Ctx): Option[Tag] = c.rc.intendedTag(core)

  /** Makes the port present with value `v` at the current tag. */
  update def set(v: T)(using c: Ctx): Unit = c.rc.write(core, v)

  /** Sends a mutable value without a copy. `consume`: the caller cannot use `v` afterwards. */
  update def give(consume v: T^)(using c: Ctx): Unit = c.rc.write(core, v.unsafeAssumePure)

  override def toString: String = name

/** An input port. */
@caps.assumeSafe
final class Input[T] private[cap] (core: reactors.Port[T]) extends Port[T](core)

/** An output port. */
@caps.assumeSafe
final class Output[T] private[cap] (core: reactors.Port[T]) extends Port[T](core)

/** A logical or physical action. Scheduling is an effect. */
@caps.assumeSafe
sealed abstract class Action[T] private[cap] (private[cap] val core: reactors.Action[T])
    extends Trigger,
      Effect:
  private[cap] def triggerRef: reactors.TriggerRef = core
  private[cap] def effectRef: reactors.EffectRef = core
  def name: String = core.fqn

  def isPresent(using c: Ctx): Boolean = c.rc.readAction(core).isDefined
  def getOption(using c: Ctx): Option[T] = c.rc.readAction(core)
  def get(using c: Ctx): T = c.rc.readAction(core).getOrElse(absent(s"action $name"))

  /** Schedules the action at `min_delay + extra` after the current tag (logical) or the current
    * physical time (physical).
    */
  update def schedule(v: T, extra: Duration = Duration.Zero)(using c: Ctx): Unit =
    c.rc.schedule(core, v, extra)

  override def toString: String = name

/** A logical action. */
@caps.assumeSafe
final class LogicalAction[T] private[cap] (core: reactors.Action[T]) extends Action[T](core)

/** A physical action. Outside events reach it through a [[PhysicalHandle]] (see
  * `Reactor.physicalSource`).
  */
@caps.assumeSafe
final class PhysicalAction[T] private[cap] (core: reactors.Action[T]) extends Action[T](core):

  /** A thread-safe handle, usable outside reactions. Needs the action declared as an effect. */
  update def handle(using c: Ctx): PhysicalHandle[T] = c.rc.physicalHandle(core)

/** `schedule()` for actions without a value. */
extension (a: Action[Unit]^)
  @caps.assumeSafe
  def schedule()(using c: Ctx): Unit = a.schedule((), Duration.Zero)

/** A timer. */
@caps.assumeSafe
final class Timer private[cap] (private[cap] val core: reactors.Timer) extends Trigger:
  private[cap] def triggerRef: reactors.TriggerRef = core
  def isPresent(using c: Ctx): Boolean = c.rc.timerPresent(core)
  override def toString: String = core.fqn

/** `startup` or `shutdown` of a reactor. */
@caps.assumeSafe
final class Builtin private[cap] (private[cap] val core: reactors.Builtin) extends Trigger:
  private[cap] def triggerRef: reactors.TriggerRef = core
  def isPresent(using c: Ctx): Boolean = c.rc.builtinPresent(core)
  override def toString: String = core.toString

/** LF `watchdog`: expires `timeout` after [[start]] unless restarted or stopped; then its handler
  * runs and it triggers reactions. Starting and stopping are effects.
  */
@caps.assumeSafe
final class Watchdog private[cap] (private[cap] val core: reactors.Watchdog)
    extends Trigger,
      Effect:
  private[cap] def triggerRef: reactors.TriggerRef = core
  private[cap] def effectRef: reactors.EffectRef = core
  def isPresent(using c: Ctx): Boolean = c.rc.watchdogPresent(core)
  update def start(extra: Duration = Duration.Zero)(using c: Ctx): Unit =
    c.rc.watchdogStart(core, extra)
  update def stop()(using c: Ctx): Unit = c.rc.watchdogStop(core)
  override def toString: String = core.fqn

/** A mode of a modal reactor. Switching to it is an effect: declare [[reset]] or [[history]]. */
@caps.assumeSafe
final class Mode private[cap] (private[cap] val core: reactors.Mode) extends caps.Mutable:

  /** Effect: reset transition (LF `reset(M)`, the default). */
  val reset: Transition^ = Transition(core.reset)

  /** Effect: history transition (LF `history(M)`). */
  val history: Transition^ = Transition(core.history)
  override def toString: String = core.fqn

/** A transition into a mode (LF `reset(M)` or `history(M)`). */
@caps.assumeSafe
final class Transition private[cap] (private[cap] val core: reactors.ModeTransition) extends Effect:
  private[cap] def effectRef: reactors.EffectRef = core

  /** Switches to the mode at the end of the tag (LF `lf_set_mode`). */
  update def set()(using c: Ctx): Unit = c.rc.setMode(core.mode)

/** Reactor state. A body declares it per reaction: `reads(s)` (read-only) or `writes(s)`. Only
  * a reaction of its [[Owner]] may declare it (another reactor's state is a type error).
  */
@caps.assumeSafe
class State[T] private[cap] (private[cap] val core: reactors.State[T]) extends caps.Mutable:
  /** The reactor this state belongs to (`R.this.type`). */
  type Owner
  def get(using c: Ctx): T = c.rc.stateGet(core)
  update def set(v: T)(using c: Ctx): Unit = c.rc.stateSet(core, v)
  update def modify(f: T => T)(using c: Ctx): Unit = c.rc.stateSet(core, f(c.rc.stateGet(core)))
  override def toString: String = core.fqn

@caps.assumeSafe
object State:
  /** A state of reactor `R`, for an explicit field type: `val n: State.Of[Int, this.type]^`. */
  type Of[T, R] = State[T] { type Owner = R }

/** A supervisor of some children (see [[reactors.Supervisor]]); its `faults` action triggers
  * reactions with the faults of a tag.
  */
@caps.assumeSafe
final class Supervisor private[cap] (private[cap] val core: reactors.Supervisor)
    extends caps.Mutable:
  val faults: LogicalAction[Vector[reactors.Fault]]^ = LogicalAction(core.faults)
  override def toString: String = core.fqn
