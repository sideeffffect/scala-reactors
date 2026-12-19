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
    extends Ports[T]:
  private[cap] def portSet: reactors.PortSet[T] = core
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

  /** The effect of a pure reaction that sets the port. */
  update def :=(v: T): Effects = Effects(reactors.Effect.SetPort(core, v))

  /** Sends a mutable value without a copy. `consume`: the caller cannot use `v` afterwards. */
  update def give(consume v: T^)(using c: Ctx): Unit = c.rc.write(core, v.unsafeAssumePure)

  override def toString: String = name

/** A port or a group of ports (multiport, the same port of every bank member): what `connect`
  * takes.
  */
@caps.assumeSafe
sealed trait Ports[T] extends Source, Effect:
  private[cap] def portSet: reactors.PortSet[T]

/** A multiport (LF `input[4] in: T`) or the same port of every bank member (LF `b.out`), as one
  * capability: declared as an effect, the body may write any channel. [[split2]] (`split3`,
  * `split4`) consumes it and gives one capability per channel, so a reaction can declare one
  * channel and the separation checker can tell the channels apart (see [[Split2]]).
  */
@caps.assumeSafe
sealed abstract class Multiport[T] private[cap] (
    private[cap] val core: reactors.PortSet[T],
    private[cap] val groups: Vector[reactors.PortSet[T]]
) extends Ports[T]:
  private[cap] def portSet: reactors.PortSet[T] = core
  private[cap] def triggerRef: reactors.TriggerRef = core
  private[cap] def sourceRef: reactors.SourceRef = core
  private[cap] def effectRef: reactors.EffectRef = core
  private[cap] def view(ch: reactors.Port[T]): Port[T]^
  private[cap] def group(ps: reactors.PortSet[T]): Multiport[T]^

  def name: String = core.toString
  def width: Int = core.width
  private def channel(i: Int): reactors.Port[T] = core.channels(i)

  def isPresent(i: Int)(using c: Ctx): Boolean = c.rc.read(channel(i)).isDefined
  def getOption(i: Int)(using c: Ctx): Option[T] = c.rc.read(channel(i))
  def get(i: Int)(using c: Ctx): T = c.rc.read(channel(i)).getOrElse(absent(s"port $name[$i]"))

  /** The values of all channels, by index. */
  def values(using c: Ctx): Vector[Option[T]] = core.channels.map(c.rc.read)

  /** True if some channel is present. */
  def anyPresent(using c: Ctx): Boolean = core.channels.exists(c.rc.read(_).isDefined)

  /** The indices of the present channels. */
  def presentChannels(using c: Ctx): Vector[Int] =
    core.channels.indices.filter(i => c.rc.read(core.channels(i)).isDefined).toVector

  /** Makes channel `i` present with value `v` at the current tag. */
  update def set(i: Int, v: T)(using c: Ctx): Unit = c.rc.write(channel(i), v)

  /** Sets channel `j` of bank member `i`, for the same multiport of every member (LF
    * `b[i].out[j]`).
    */
  update def set(i: Int, j: Int, v: T)(using c: Ctx): Unit = c.rc.write(groupOf(i).channels(j), v)

  /** Channel `i`, read-only (LF `in(i).get`): reading it needs the multiport as a trigger or
    * source. Write a channel with [[set]] (`out.set(i, v)`), which needs it as an effect.
    */
  def apply(i: Int): Port[T]^{this.rd} = channelView(i).asInstanceOf[Port[T]^{this.rd}]

  /** The channels of bank member `i`, read-only, for the same multiport of every member (LF
    * `b[i].in`).
    */
  def member(i: Int): Multiport[T]^{this.rd} =
    group(groupOf(i)).asInstanceOf[Multiport[T]^{this.rd}]

  private def groupOf(i: Int): reactors.PortSet[T] =
    if groups.isEmpty then throw reactors.ReactorError(s"$name is not a multiport of a bank")
    groups(i)

  private[cap] def check(n: Int): Unit =
    if width != n then
      throw reactors.ReactorError(s"$name has width $width; split$n needs width $n")
  private[cap] def channelView(i: Int): Port[T]^ = view(core.channels(i))

  override def toString: String = name

// Extension methods, not `consume` methods of the class: a second `consume def` whose body
// passes `this` on is rejected ("hidden by the previous definition of method split2", nightly
// 2026-12-18).
@caps.assumeSafe
object Multiport:
  /** LF `interleaved(b.out)`: the channels of bank ports, member-minor. */
  def interleaved[T](m: Multiport[T]^): Multiport[T]^{m} = m.core match
    case bp: reactors.BankPorts[T] @unchecked =>
      m match
        case _: MultiInput[?] => MultiInput(bp.interleaved, Vector.empty).asInstanceOf[Multiport[T]^{m}]
        case _                => MultiOutput(bp.interleaved, Vector.empty).asInstanceOf[Multiport[T]^{m}]
    case _ => throw reactors.ReactorError(s"interleaved($m): not a bank port")

  extension [T](consume m: Multiport[T]^)
    /** One capability per channel; consumes the multiport (use [[Split2.all]] for the whole). */
    def split2(): Split2[T]^ =
      m.check(2)
      Split2(m.channelView(0), m.channelView(1), m)
    def split3(): Split3[T]^ =
      m.check(3)
      Split3(m.channelView(0), m.channelView(1), m.channelView(2), m)
    def split4(): Split4[T]^ =
      m.check(4)
      Split4(m.channelView(0), m.channelView(1), m.channelView(2), m.channelView(3), m)

/** An input multiport, or the inputs of a bank (an effect of the bank's parent). */
@caps.assumeSafe
final class MultiInput[T] private[cap] (
    core: reactors.PortSet[T],
    groups: Vector[reactors.PortSet[T]]
) extends Multiport[T](core, groups):
  private[cap] def view(ch: reactors.Port[T]): Port[T]^ = Input(ch)
  private[cap] def group(ps: reactors.PortSet[T]): Multiport[T]^ = MultiInput(ps, Vector.empty)

/** An output multiport, or the outputs of a bank (a trigger of the bank's parent). */
@caps.assumeSafe
final class MultiOutput[T] private[cap] (
    core: reactors.PortSet[T],
    groups: Vector[reactors.PortSet[T]]
) extends Multiport[T](core, groups):
  private[cap] def view(ch: reactors.Port[T]): Port[T]^ = Output(ch)
  private[cap] def group(ps: reactors.PortSet[T]): Multiport[T]^ = MultiOutput(ps, Vector.empty)

// Split views. Each channel is a field of its own, so the separation checker treats `v.c0` and
// `v.c1` as separate capabilities; `all` captures exactly the channels, so it interferes with each
// of them. Two different split groups of one class may be reported as overlapping (field roots
// are per class): sound, but conservative.

/** Two channels of a multiport, as separate capabilities. */
@caps.assumeSafe
final class Split2[T] private[cap] (val c0: Port[T]^, val c1: Port[T]^, w: Multiport[T]^)
    extends caps.Mutable:
  val all: Multiport[T]^{c0, c1} = w.unsafeAssumePure

/** Three channels of a multiport, as separate capabilities. */
@caps.assumeSafe
final class Split3[T] private[cap] (
    val c0: Port[T]^,
    val c1: Port[T]^,
    val c2: Port[T]^,
    w: Multiport[T]^
) extends caps.Mutable:
  val all: Multiport[T]^{c0, c1, c2} = w.unsafeAssumePure

/** Four channels of a multiport, as separate capabilities. */
@caps.assumeSafe
final class Split4[T] private[cap] (
    val c0: Port[T]^,
    val c1: Port[T]^,
    val c2: Port[T]^,
    val c3: Port[T]^,
    w: Multiport[T]^
) extends caps.Mutable:
  val all: Multiport[T]^{c0, c1, c2, c3} = w.unsafeAssumePure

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

  /** The effect of a pure reaction that schedules the action. */
  update def scheduled(v: T, extra: Duration = Duration.Zero): Effects =
    Effects(reactors.Effect.Schedule(core, v, extra))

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

  /** The effects of a pure reaction that start or stop the watchdog. */
  update def started(extra: Duration = Duration.Zero): Effects =
    Effects(reactors.Effect.WatchdogStart(core, extra))
  update def stopped: Effects = Effects(reactors.Effect.WatchdogStop(core))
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

  /** The effect of a pure reaction that switches to the mode. */
  update def switched: Effects = Effects(reactors.Effect.SetMode(core.mode))

/** Reactor state. A body declares it per reaction: `reads(s)` (read-only) or `writes(s)`. Only
  * a reaction of its [[Owner]] may declare it (another reactor's state is a type error).
  */
@caps.assumeSafe
class State[T] private[cap] (private[cap] val core: reactors.State[T]) extends caps.Mutable:
  /** The reactor this state belongs to (`R.this.type`). */
  type Owner
  def get(using c: Ctx): T = c.rc.stateGet(core)
  def apply()(using c: Ctx): T = c.rc.stateGet(core)
  update def set(v: T)(using c: Ctx): Unit = c.rc.stateSet(core, v)
  update def modify(f: T => T)(using c: Ctx): Unit = c.rc.stateSet(core, f(c.rc.stateGet(core)))

  /** As [[modify]] (LF target code: `count.update(_ + 1)`). */
  update def update(f: T => T)(using c: Ctx): Unit = c.rc.stateSet(core, f(c.rc.stateGet(core)))

  /** The effect of a pure reaction that sets the state. */
  update def :=(v: T): Effects = Effects(reactors.Effect.SetState(core, v))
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

/** The effects of a pure reaction (`ReactionBuilder.pure`), applied in order. */
@caps.assumeSafe
final class Effects private[cap] (private[cap] val core: reactors.Effects[Any]):
  def ++(o: Effects): Effects = new Effects(core ++ o.core)

@caps.assumeSafe
object Effects:
  private[cap] def apply(e: reactors.Effect): Effects = new Effects(reactors.Effects(Vector(e)))
  val none: Effects = new Effects(reactors.Effects.none)

  /** Stops the program at the next microstep. */
  val stop: Effects = Effects(reactors.Effect.RequestStop)
  def all(es: IterableOnce[Effects]): Effects =
    new Effects(reactors.Effects(es.iterator.flatMap(_.core.items).toVector))
