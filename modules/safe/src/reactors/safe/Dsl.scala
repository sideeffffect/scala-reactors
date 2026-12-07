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

/** The context of a reaction that may read physical time: triggered by a physical action
  * (`physicalReaction`) or declared with `withPhysicalTime`.
  */
@caps.assumeSafe
final class PhysicalCtx private[safe] (rc: ReactionContext) extends Ctx(rc):

  /** Physical time (ns since epoch) when the reaction started. */
  def physicalTime: Long = rc.physicalTime

  /** Physical time (ns since epoch) now. */
  def physicalNow(): Long = rc.physicalNow()

  /** LF `lf_sleep(d)`: the body takes `d` more physical time. */
  def sleep(d: Duration): Unit = rc.sleep(d)

  /** LF `lf_check_deadline(self, invoke)`: true if physical time is past the tag plus the deadline
    * of this reaction; with `invokeHandler` the deadline handler runs at once.
    */
  def checkDeadline(invokeHandler: Boolean): Boolean = rc.checkDeadline(invokeHandler)

  /** LF `lf_update_deadline(self, d)`. */
  def updateDeadline(d: Duration): Unit = rc.updateDeadline(d)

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

/** Ports that a connection can join: a port, a multiport, the ports of a bank. */
@caps.assumeSafe
sealed trait PortSet[T] extends Trigger with Source with Effect:
  private[safe] def coreSet: reactors.PortSet[T]
  private[safe] def triggerRef = coreSet
  private[safe] def sourceRef = coreSet
  private[safe] def effectRef = coreSet

  /** Number of channels. */
  def width: Int = coreSet.width

/** A port of a safe reactor. */
@caps.assumeSafe
sealed abstract class Port[T] private[safe] (val core: reactors.Port[T]) extends PortSet[T]:
  private[safe] def coreSet = core
  def name: String = core.name

  /** Value at the current tag, if present. */
  def getOption(using c: Ctx): Option[T] = c.rc.read(core)

  /** Value at the current tag. Fails if absent. */
  def get(using c: Ctx): T = core.get(using c.rc)
  def isPresent(using c: Ctx): Boolean = c.rc.read(core).isDefined

  /** LF `in->intended_tag`: the tag the value was sent for (differs for a tardy message). */
  def intendedTag(using c: Ctx): Option[Tag] = c.rc.intendedTag(core)

  /** Makes the port present with value `v` at the current tag. Only in a reaction that declares
    * this port as an effect.
    */
  def set(v: T)(using h: Handle[this.type]^): Unit = h.rc.write(core, v)
  override def toString: String = core.toString

@caps.assumeSafe
final class Input[T] private[safe] (core: reactors.Input[T]) extends Port[T](core)

@caps.assumeSafe
final class Output[T] private[safe] (core: reactors.Output[T]) extends Port[T](core)

/** Channels read or written by index: a multiport, or the same port of all members of a bank. */
@caps.assumeSafe
sealed abstract class Channels[T] private[safe] extends PortSet[T]:

  /** Values of all channels at the current tag. */
  def values(using c: Ctx): Vector[Option[T]] = coreSet.channels.map(c.rc.read)
  def isPresent(using c: Ctx): Boolean = coreSet.channels.exists(c.rc.read(_).isDefined)

  /** Indices of the present channels. */
  def presentChannels(using c: Ctx): Vector[Int] =
    coreSet.channels.indices.filter(i => c.rc.read(coreSet.channels(i)).isDefined).toVector
  def getOption(i: Int)(using c: Ctx): Option[T] = c.rc.read(coreSet.channels(i))
  def get(i: Int)(using c: Ctx): T = coreSet.channels(i).get(using c.rc)

  /** Sets channel `i`. Only in a reaction that declares this port set as an effect. */
  def set(i: Int, v: T)(using h: Handle[this.type]^): Unit = h.rc.write(coreSet.channels(i), v)
  override def toString: String = coreSet.toString

/** LF `input[w] in: T` / `output[w] out: T`. */
@caps.assumeSafe
final class MultiPort[T] private[safe] (val core: reactors.MultiPort[T]) extends Channels[T]:
  private[safe] def coreSet = core

/** LF `b.out` for a bank `b`: the port `out` of every member, bank-major. */
@caps.assumeSafe
final class BankPorts[T] private[safe] (val core: reactors.BankPorts[T]) extends Channels[T]:
  private[safe] def coreSet = core

  /** LF `interleaved(b.out)`: port-major order. */
  def interleaved: Interleaved[T] = Interleaved(reactors.interleaved(core))

/** LF `interleaved(b.out)`. */
@caps.assumeSafe
final class Interleaved[T] private[safe] (val core: reactors.Interleaved[T]) extends Channels[T]:
  private[safe] def coreSet = core

/** A bank of safe reactors: LF `b = new[w] R()`. */
@caps.assumeSafe
final class Bank[R <: SafeReactor] private[safe] (
    val core: reactors.Bank[reactors.Reactor],
    val members: Vector[R]
):
  def width: Int = members.size
  def apply(i: Int): R = members(i)

  /** The same port of every member: LF `b.out`. */
  def ports[T](f: R -> PortSet[T]): BankPorts[T] =
    BankPorts(core.ports(n => f(members(n.bankIndex.getOrElse(0))).coreSet))
  override def toString: String = core.name

@caps.assumeSafe
final class Timer private[safe] (val core: reactors.Timer) extends Trigger:
  private[safe] def triggerRef = core
  def isPresent(using c: Ctx): Boolean = c.rc.timerPresent(core)
  override def toString: String = core.toString

/** `startup`, `shutdown` or `reset` of a safe reactor. */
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

/** LF `watchdog w(timeout) {= handler =}`. A trigger (its expiry) and an effect (start, stop). */
@caps.assumeSafe
final class Watchdog private[safe] (val core: reactors.Watchdog) extends Trigger with Effect:
  private[safe] def triggerRef = core
  private[safe] def effectRef = core

  /** Arms the watchdog: it expires `timeout + extra` after the current tag. */
  def start(extra: Duration = Duration.Zero)(using h: Handle[this.type]^): Unit =
    h.rc.watchdogStart(core, extra)

  /** Disarms the watchdog. */
  def stop()(using h: Handle[this.type]^): Unit = h.rc.watchdogStop(core)

  /** True in a reaction triggered by the expiry. */
  def isPresent(using c: Ctx): Boolean = c.rc.watchdogPresent(core)
  override def toString: String = core.toString

/** A supervisor of children of a safe reactor. `faults` triggers reactions with the faults of a
  * tag. See [[supervision]] for strategies.
  */
@caps.assumeSafe
final class Supervisor private[safe] (val core: reactors.Supervisor):
  val faults: LogicalAction[Vector[reactors.Fault]] = LogicalAction(core.faults)
  override def toString: String = core.toString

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
  inline def deadline(d: Duration)(handler: Ctx ?-> Unit): Reaction =
    withDeadline(d, handler, BodyCheck.inspect[Ctx ?-> Unit](handler, this))

  /** LF `deadline(d)` without a handler: a scheduling hint only. */
  def deadlineHint(d: Duration): Reaction =
    val _ = core.deadlineHint(d)
    this

  /** A deadline whose violation is a fault for the supervisor: the body does not run. */
  def deadlineFault(d: Duration): Reaction =
    val _ = core.deadlineFault(d)
    this

  /** LF `tardy {= handler =}`: runs instead of the body when an input is tardy. */
  inline def tardy(handler: Ctx ?-> Unit): Reaction =
    withTardy(handler, BodyCheck.inspect[Ctx ?-> Unit](handler, this))

  private def ctx(rc: ReactionContext): Ctx = if physical then PhysicalCtx(rc) else Ctx(rc)

  private[safe] def withDeadline(d: Duration, handler: Ctx ?-> Unit, code: String): Reaction =
    val run: ReactionContext -> Unit = rc => handler(using ctx(rc))
    val _ = core.setDeadline(reactors.Deadline(d, Some(reactors.Body.Imperative(run, code))))
    this

  private[safe] def withTardy(handler: Ctx ?-> Unit, code: String): Reaction =
    val run: ReactionContext -> Unit = rc => handler(using ctx(rc))
    val _ = core.setTardy(reactors.Body.Imperative(run, code))
    this

private[safe] object Bodies:

  /** A core body that gives `body` a fresh context of type `C`. */
  def imperative[K <: Clock](physical: Boolean, body: CtxOf[K]^ ?-> Unit, code: String): reactors.Body =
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
  type Tag = reactors.Tag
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
    def *(k: Long): Duration = reactors.Duration.nanos(reactors.Duration.toNanos(d) * k)
    def <(o: Duration): Boolean = reactors.Duration.<(d)(o)
    def <=(o: Duration): Boolean = reactors.Duration.<=(d)(o)
    def >(o: Duration): Boolean = reactors.Duration.<(o)(d)
    def >=(o: Duration): Boolean = reactors.Duration.<=(o)(d)
    def isZero: Boolean = reactors.Duration.isZero(d)

/** Action policies for safe code: LF `logical action a(min_delay, min_spacing, policy)`. */
@caps.assumeSafe
object policy:
  type Policy = reactors.Policy
  val Defer: Policy = reactors.Policy.Defer
  val Drop: Policy = reactors.Policy.Drop
  val Replace: Policy = reactors.Policy.Replace
  val Update: Policy = reactors.Policy.Update

/** Supervision for safe code: strategies, directives and fault kinds (see [[reactors.Strategy]]).
  * `import reactors.safe.supervision.*`.
  */
@caps.assumeSafe
object supervision:
  type Strategy = reactors.Strategy
  type Directive = reactors.Directive
  type FaultKind = reactors.FaultKind
  type Fault = reactors.Fault

  val oneForOne: Strategy = reactors.Strategy.oneForOne
  val oneForAll: Strategy = reactors.Strategy.oneForAll
  val restForOne: Strategy = reactors.Strategy.restForOne

  val Resume: Directive = reactors.Directive.Resume
  val Restart: Directive = reactors.Directive.Restart
  val Stop: Directive = reactors.Directive.Stop
  val Escalate: Directive = reactors.Directive.Escalate

  /** On a fault, take transition `t` of the supervisor's reactor. */
  def switchTo(t: ModeTransition): Directive =
    reactors.Directive.Switch(t.effectRef.asInstanceOf[reactors.ModeTransition])

  val Crashed: FaultKind = reactors.FaultKind.Crashed
  val DeadlineMissed: FaultKind = reactors.FaultKind.DeadlineMissed
  val WatchdogExpired: FaultKind = reactors.FaultKind.WatchdogExpired
  val Tardy: FaultKind = reactors.FaultKind.Tardy
  val TooManyRestarts: FaultKind = reactors.FaultKind.TooManyRestarts
  val Escalated: FaultKind = reactors.FaultKind.Escalated

  extension (s: Strategy)
    /** Watchdogs whose expiry counts as a fault of their reactor. */
    def watchingAll(ws: Watchdog*): Strategy = s.watching(ws.map(_.core)*)

/** Structural changes for safe mutations: `import reactors.safe.mutations.*`. */
@caps.assumeSafe
object mutations:
  type Mutation[+A] = reactors.Mutation[A]

  val unit: Mutation[Unit] = reactors.Mutation.unit
  def pure[A](a: A): Mutation[A] = reactors.Mutation.pure(a)

  /** Creates `r` as a child named `name`; its startup reactions run at the current tag. */
  def create[R <: SafeReactor](name: String, r: R): Mutation[R] =
    reactors.Mutation.create(name, r.reactor).map(_ => r)

  /** Deletes a child at the end of the tag. */
  def delete(r: SafeReactor): Mutation[Unit] = reactors.Mutation.delete(r.reactor)

  def connect(from: PortSet[?], to: PortSet[?]): Mutation[Unit] =
    reactors.Mutation.connect(from.coreSet, to.coreSet)

  def connect(from: PortSet[?], to: PortSet[?], after: Duration): Mutation[Unit] =
    reactors.Mutation.connect(from.coreSet, to.coreSet, after)

  def connectPhysical(from: PortSet[?], to: PortSet[?]): Mutation[Unit] =
    reactors.Mutation.connectPhysical(from.coreSet, to.coreSet)

  def disconnect(from: PortSet[?], to: PortSet[?]): Mutation[Unit] =
    reactors.Mutation.disconnect(from.coreSet, to.coreSet)

  /** Adds child `r` to supervisor `s` (OTP `start_child`). */
  def supervise(s: Supervisor, r: SafeReactor): Mutation[Unit] =
    reactors.Mutation.supervise(s.core, r.reactor)

  def traverse[A, B](as: Iterable[A])(f: A => Mutation[B]): Mutation[Vector[B]] =
    reactors.Mutation.traverse(as)(f)
