package reactors

import language.experimental.captureChecking

import scala.collection.mutable.ArrayBuffer

// Reference kinds used in reaction signatures.

/** Can appear in the trigger list of a reaction. */
@caps.assumeSafe
sealed trait TriggerRef

/** Can appear in the `uses` (sources) list of a reaction. */
@caps.assumeSafe
sealed trait SourceRef

/** Can appear in the effects list of a reaction. `Key`: what declaring it permits (the body gets
  * `Ctx[Key]`); the element itself, or the bank for the ports of a bank.
  */
@caps.assumeSafe
sealed trait EffectRef:
  type Key

/** A declared element of a reactor. */
@caps.assumeSafe
sealed trait Element:
  def name: String
  def owner: Reactor

  /** Mode of `owner` that contains this element, if any. */
  def mode: Option[Mode]
  def fqn: String = s"${owner.fqn}.$name"

@caps.assumeSafe
object Element:
  /** Elements compare by identity. */
  given CanEqual[Element, Element] = CanEqual.derived

/** Direction of a port set at the type level (see [[Reactor.Source]]). */
@caps.assumeSafe
sealed trait PortDirection
@caps.assumeSafe
final abstract class InputDir extends PortDirection
@caps.assumeSafe
final abstract class OutputDir extends PortDirection

/** One or more port channels, in connection order. */
@caps.assumeSafe
sealed trait PortSet[T] extends TriggerRef with SourceRef with EffectRef:
  def channels: Vector[Port[T]]
  def width: Int = channels.size

  /** [[InputDir]] or [[OutputDir]]; abstract if the direction is known only at run time. */
  type Dir <: PortDirection

  /** The reactor that owns the channels (for a bank: a reactor with the bank's parent). The
    * declaring builders refine it, so that `connect` can check the level of hierarchy.
    */
  type Owner <: Reactor

  /** The reactor that contains [[Owner]] (its [[Reactor.Enclosing]]). */
  type Up

/** Several channels, read and written by index: a multiport, the ports of a bank. */
@caps.assumeSafe
sealed trait Channels[T] extends PortSet[T]:

  /** What else permits writing all channels (see [[Port.Group]]). */
  type Group

  /** Channel `i`: declaring this set (or its [[Group]]) as an effect permits writing it. (The
    * refinement is spelled out: an alias would not survive an unstable prefix such as `b(i).m`.)
    */
  def apply(i: Int): Port[T] {
    type Group = Channels.this.Key & Channels.this.Group; type Dir = Channels.this.Dir
    type Owner = Channels.this.Owner; type Up = Channels.this.Up
  } =
    channels(i).asInstanceOf[Port[T] {
    type Group = Channels.this.Key & Channels.this.Group; type Dir = Channels.this.Dir
    type Owner = Channels.this.Owner; type Up = Channels.this.Up
  }]

  /** All channels, as [[apply]] gives them. */
  def all: Vector[Port[T] {
    type Group = Channels.this.Key & Channels.this.Group; type Dir = Channels.this.Dir
    type Owner = Channels.this.Owner; type Up = Channels.this.Up
  }] =
    channels.asInstanceOf[Vector[Port[T] {
    type Group = Channels.this.Key & Channels.this.Group; type Dir = Channels.this.Dir
    type Owner = Channels.this.Owner; type Up = Channels.this.Up
  }]]

  /** Values of all channels at the current tag. */
  def values(using c: Ctx[Nothing]): Vector[Option[T]] = channels.map(c.rc.read)
  def isPresent(using c: Ctx[Nothing]): Boolean = channels.exists(c.rc.read(_).isDefined)

  /** Indices of present channels. */
  def presentChannels(using c: Ctx[Nothing]): Vector[Int] =
    channels.indices.filter(i => c.rc.read(channels(i)).isDefined).toVector
  def getOption(i: Int)(using c: Ctx[Nothing]): Option[T] = c.rc.read(channels(i))

  /** Sets channel `i`. Only in a reaction that declares this set as an effect. */
  def set(i: Int, v: T)(using c: Ctx[Key & Group]): Unit = c.rc.write(channels(i), v)

/** A single port channel. */
@caps.assumeSafe
sealed abstract class Port[T](
    val name: String,
    val owner: Reactor,
    val typeName: String,
    val multiport: Option[(MultiPort[T], Int)]
) extends PortSet[T]
    with Element:
  def mode: Option[Mode] = None
  def channels: Vector[Port[T]] = Vector(this)
  def isInput: Boolean

  type Key = this.type

  /** What else permits writing this port: the multiport it is a channel of (`m(i)`), or the bank
    * of the reactor that owns it (`b(i).in`, see [[Reactor.Member]]).
    */
  type Group

  /** Value at the current tag, if present. */
  def getOption(using c: Ctx[Nothing]): Option[T] = c.rc.read(this)

  /** Value at the current tag. Fails if absent. */
  def get(using c: Ctx[Nothing]): T =
    c.rc
      .read(this)
      .getOrElse(throw ReactorError(s"port $fqn is absent at ${c.tag.relativeTo(c.startTime)}"))
  def isPresent(using c: Ctx[Nothing]): Boolean = c.rc.read(this).isDefined

  /** Makes the port present with value `v` at the current tag. Only in a reaction that declares
    * this port (or its [[Group]]) as an effect: a compile error otherwise.
    */
  def set(v: T)(using c: Ctx[this.type & Group]): Unit = c.rc.write(this, v)

  /** Pure form of [[set]]. */
  def :=(v: T): Effects[this.type & Group] = Effects(Vector(Effect.SetPort(this, v)))

  override def toString: String = fqn

@caps.assumeSafe
final class Input[T] private[reactors] (
    name: String,
    owner: Reactor,
    typeName: String,
    multiport: Option[(MultiPort[T], Int)] = None
) extends Port[T](name, owner, typeName, multiport):
  type Dir = InputDir
  def isInput = true

@caps.assumeSafe
final class Output[T] private[reactors] (
    name: String,
    owner: Reactor,
    typeName: String,
    multiport: Option[(MultiPort[T], Int)] = None
) extends Port[T](name, owner, typeName, multiport):
  type Dir = OutputDir
  def isInput = false

/** A multiport: `input[4] in: T`. */
@caps.assumeSafe
final class MultiPort[T] private[reactors] (
    val name: String,
    val owner: Reactor,
    val typeName: String,
    val isInput: Boolean,
    w: Int,
    val widthSource: String
) extends Channels[T]
    with Element:
  type Key = this.type
  def mode: Option[Mode] = None
  val channels: Vector[Port[T]] = Vector.tabulate(w) { i =>
    if isInput then Input[T](s"$name[$i]", owner, typeName, Some(this -> i))
    else Output[T](s"$name[$i]", owner, typeName, Some(this -> i))
  }
  override def toString: String = fqn

/** The same port selected in every member of a bank: `b.out` in LF. */
@caps.assumeSafe
final class BankPorts[T] private[reactors] (
    val bank: Bank[?],
    val portName: String,
    val channels: Vector[Port[T]]
) extends Channels[T]:
  type Key = this.type

  /** LF `interleaved(b.out)`. */
  def interleaved: Interleaved[T] {
    type Dir = BankPorts.this.Dir; type Owner = BankPorts.this.Owner; type Up = BankPorts.this.Up
  } =
    Interleaved(this).asInstanceOf[Interleaved[T] {
      type Dir = BankPorts.this.Dir; type Owner = BankPorts.this.Owner; type Up = BankPorts.this.Up
    }]
  override def toString: String = s"${bank.name}.$portName"

/** LF `interleaved(b.out)`: port-major order of a bank port set. */
@caps.assumeSafe
final class Interleaved[T] private[reactors] (val inner: BankPorts[T]) extends Channels[T]:
  type Key = inner.Key
  val channels: Vector[Port[T]] =
    val n = inner.bank.width
    val perMember = if n == 0 then 0 else inner.channels.size / n
    Vector.tabulate(perMember, n)((p, b) => inner.channels(b * perMember + p)).flatten

@caps.assumeSafe
final class Timer private[reactors] (
    val name: String,
    val owner: Reactor,
    val mode: Option[Mode],
    val offset: Duration,
    val period: Option[Duration]
) extends Element
    with TriggerRef:
  def isPresent(using c: Ctx[Nothing]): Boolean = c.rc.timerPresent(this)
  override def toString: String = fqn

/** Spacing policy of an action with a `min_spacing`. */
@caps.assumeSafe
enum Policy derives CanEqual:
  case Defer, Drop, Replace, Update

@caps.assumeSafe
final class Action[T] private[reactors] (
    val name: String,
    val owner: Reactor,
    val mode: Option[Mode],
    val physical: Boolean,
    val minDelay: Duration,
    val minSpacing: Option[Duration],
    val policy: Policy,
    val typeName: String
) extends Element
    with TriggerRef
    with EffectRef:
  type Key = this.type
  def getOption(using c: Ctx[Nothing]): Option[T] = c.rc.readAction(this)
  def get(using c: Ctx[Nothing]): T =
    c.rc
      .readAction(this)
      .getOrElse(
        throw ReactorError(s"action $fqn is absent at ${c.tag.relativeTo(c.startTime)}")
      )
  def isPresent(using c: Ctx[Nothing]): Boolean = c.rc.readAction(this).isDefined

  /** Schedules the action at `min_delay + extra` after the current tag. Only in a reaction that
    * declares this action as an effect.
    */
  def schedule(v: T, extra: Duration = Duration.Zero)(using c: Ctx[this.type]): Unit =
    c.rc.schedule(this, v, extra)

  /** Pure form of [[schedule]]. */
  def scheduled(v: T, extra: Duration = Duration.Zero): Effects[this.type] =
    Effects(Vector(Effect.Schedule(this, v, extra)))

  /** Thread-safe handle for a physical action, usable outside reactions. Only in a reaction that
    * declares this action as an effect.
    */
  def handle(using c: Ctx[this.type]): PhysicalHandle[T] = c.rc.physicalHandle(this)
  override def toString: String = fqn

/** LF `watchdog w(timeout) -> effects {= handler =}`: expires `timeout` after the logical time of
  * [[start]] unless restarted or stopped. On expiry the handler runs and `w` triggers reactions. In
  * real-time mode expiry is physical time passing the expiration (the handler runs on its own
  * fiber, mutually exclusive with the owner's reactions); in fast mode expiry is the logical time
  * reaching it.
  */
@caps.assumeSafe
final class Watchdog private[reactors] (
    val name: String,
    val owner: Reactor,
    val mode: Option[Mode],
    val timeout: Duration,
    val effects: Vector[EffectRef],
    val handler: Body
) extends Element
    with TriggerRef
    with EffectRef:
  type Key = this.type

  /** Arms the watchdog: expiration = current logical time + timeout + extra. Only in a reaction
    * that declares this watchdog as an effect.
    */
  def start(extra: Duration = Duration.Zero)(using c: Ctx[this.type]): Unit =
    c.rc.watchdogStart(this, extra)

  /** Disarms the watchdog. */
  def stop()(using c: Ctx[this.type]): Unit = c.rc.watchdogStop(this)

  /** True in a reaction triggered by the expiry of this watchdog. */
  def isPresent(using c: Ctx[Nothing]): Boolean = c.rc.watchdogPresent(this)

  /** Pure form of [[start]]. */
  def started(extra: Duration = Duration.Zero): Effects[this.type] =
    Effects(Vector(Effect.WatchdogStart(this, extra)))

  /** Pure form of [[stop]]. */
  def stopped: Effects[this.type] = Effects(Vector(Effect.WatchdogStop(this)))
  override def toString: String = fqn

/** A supervisor of some children of `owner` (Erlang/OTP style, but deterministic). Faults of the
  * children (and their descendants) are logical events: `faults` is a logical action, present one
  * microstep after the fault's tag with all faults of that tag in a fixed order. The strategy's
  * directive (restart, stop, ...) applies at defined tags. See [[Strategy]].
  */
@caps.assumeSafe
final class Supervisor private[reactors] (
    val name: String,
    val owner: Reactor,
    val mode: Option[Mode],
    val children: Vector[Reactor],
    val strategy: Strategy,
    val faults: Action[Vector[Fault]]
) extends Element:
  private var added = Vector.empty[Reactor]

  /** All supervised children: the declared ones, then those a mutation added
    * ([[Mutation.supervise]], OTP `start_child`), in that order. Deleted children stay here; the
    * assembly ignores them.
    */
  def supervised: Vector[Reactor] = children ++ added

  private[reactors] def dynamicChildren: Vector[Reactor] = added
  private[reactors] def setDynamicChildren(cs: Vector[Reactor]): Unit = added = cs
  override def toString: String = fqn

@caps.assumeSafe
final class State[T] private[reactors] (
    val name: String,
    val owner: Reactor,
    val mode: Option[Mode],
    val init: () -> T,
    val reset: Boolean,
    val typeName: String,
    val initSource: String
) extends Element:
  def get(using c: Ctx[Nothing]): T = c.rc.stateGet(this)
  def apply()(using c: Ctx[Nothing]): T = c.rc.stateGet(this)
  def set(v: T)(using c: Ctx[Nothing]): Unit = c.rc.stateSet(this, v)
  def update(f: T => T)(using c: Ctx[Nothing]): Unit =
    c.rc.stateSet(this, f(c.rc.stateGet(this)))

  /** Pure form of [[set]]. */
  def :=(v: T): Effects[Nothing] = Effects(Vector(Effect.SetState(this, v)))
  override def toString: String = fqn

/** A mode of a modal reactor. */
@caps.assumeSafe
final class Mode private[reactors] (val name: String, val owner: Reactor, val initial: Boolean)
    extends Element derives CanEqual:
  def mode: Option[Mode] = None

  /** Effect: reset transition (LF `reset(M)`, the default). */
  val reset: ModeTransition = ModeTransition(this, history = false)

  /** Effect: history transition (LF `history(M)`). */
  val history: ModeTransition = ModeTransition(this, history = true)
  override def toString: String = fqn

@caps.assumeSafe
final case class ModeTransition(mode: Mode, history: Boolean) extends EffectRef:
  type Key = this.type

@caps.assumeSafe
enum BuiltinKind derives CanEqual:
  case Startup, Shutdown, Reset

/** `startup`, `shutdown` or `reset` of one reactor. */
@caps.assumeSafe
final class Builtin private[reactors] (val kind: BuiltinKind, val owner: Reactor)
    extends TriggerRef:
  def isPresent(using c: Ctx[Nothing]): Boolean = c.rc.builtinPresent(this)
  override def toString: String = s"${owner.fqn}.${kind.toString.toLowerCase}"

/** A reaction body. */
@caps.assumeSafe
enum Body:
  case Imperative(run: ReactionContext -> Unit, code: String)
  case Pure(run: View -> Effects[Any], code: String)

  /** Declared without a body (LF reaction declaration). Does nothing. */
  case Empty

  /** Body of a mutation: as [[Imperative]], with a [[MutCtx]] for structural changes. */
  case Mutate(run: ReactionContext -> Unit, code: String)

  def source: String = this match
    case Imperative(_, s) => s
    case Pure(_, s)       => s
    case Empty            => ""
    case Mutate(_, s)     => s

@caps.assumeSafe
final case class Deadline(delay: Duration, handler: Option[Body])

@caps.assumeSafe
final class Reaction private[reactors] (
    val owner: Reactor,
    val mode: Option[Mode],
    val index: Int,
    val label: Option[String],
    val triggers: Vector[TriggerRef],
    val sources: Vector[SourceRef],
    val effects: Vector[EffectRef],
    val body: Body
):
  private var dl: Option[Deadline] = None
  private var dlFault = false
  private var phys = false
  private var thr = false

  /** True if the body declares checked exceptions (`throws`): its reactor needs a supervisor. */
  def declaresThrows: Boolean = thr
  private[reactors] def markThrows(): Reaction =
    thr = true
    this

  /** True if the body may read physical time (`withPhysicalTime`, LF `@physical`). */
  def readsPhysicalTime: Boolean = phys

  private var used: Set[Capability.Kind] = Set.empty

  /** The effect capabilities the body declares (`uses[Io]`, `uses[Rng]`; feature 034). */
  def capabilities: Set[Capability.Kind] = used

  /** True if the body declares `uses[Io]`: it has effects outside the program. */
  def usesIo: Boolean = used(Capability.Kind.Io)

  /** True if the body declares `uses[Rng]` (deterministic random numbers). */
  def usesRng: Boolean = used(Capability.Kind.Rng)

  /** No I/O and no physical time: a second run on the same inputs, state and tag has the same
    * effects (the engine checks it with [[RunConfig.verifyDeterminism]]).
    */
  def isPure: Boolean = !usesIo && !readsPhysicalTime
  private[reactors] def markUses(ks: Set[Capability.Kind]): Reaction =
    used = used ++ ks
    this
  private[reactors] def markPhysical(): Reaction =
    phys = true
    this

  private var stateFp: Option[(Set[State[?]], Set[State[?]])] = None

  /** The state the body reads and writes, if declared per reaction (capability DSL `reads`,
    * `writes`); `None`: it may use every state of its reactor.
    */
  def stateFootprint: Option[(Set[State[?]], Set[State[?]])] = stateFp
  private[reactors] def markState(reads: Set[State[?]], writes: Set[State[?]]): Reaction =
    stateFp = Some((reads -- writes, writes))
    this

  private var static = false

  /** True if the compiler proved the body's accesses (capability DSL): the engine does not check
    * them again at run time.
    */
  def isStatic: Boolean = static
  private[reactors] def markStatic(): Reaction =
    static = true
    this

  private var parId: Option[Int] = None

  /** The `par` group of the reaction (capability DSL): the compiler proved its members separate. */
  def parGroup: Option[Int] = parId
  private[reactors] def markPar(group: Int): Reaction =
    parId = Some(group)
    this
  def deadline: Option[Deadline] = dl
  private var td: Option[Body] = None

  /** LF `tardy {= handler =}`: runs instead of the body when an input is tardy. */
  def tardyHandler: Option[Body] = td

  private[reactors] def setTardy(b: Body): Reaction =
    owner.checkOpen()
    td = Some(b)
    this

  /** True if a deadline violation is reported to the supervisor (see [[deadlineFault]]). */
  def deadlineIsFault: Boolean = dlFault

  /** LF `deadline(d)` whose violation is a [[Fault.DeadlineMissed]] for the supervisor of this
    * reactor: the body does not run and the reaction has no effects.
    */
  def deadlineFault(d: Duration): Reaction =
    setDeadline(Deadline(d, None))
    dlFault = true
    this

  /** LF `deadline(d)` without a handler: a scheduling hint only. */
  def deadlineHint(d: Duration): Reaction = setDeadline(Deadline(d, None))

  /** Records the LF source of a field, for LF export (see [[Reactor.lfSource]]). */
  def withLfSource(field: String, source: String): Reaction =
    owner.recordSource(this, field, source)
    this

  private[reactors] def setDeadline(d: Deadline): Reaction =
    owner.checkOpen()
    dl = Some(d)
    this

  /** True for a mutation: it may change the structure and runs before the other reactions of its
    * reactor and before all reactions of the reactors it contains.
    */
  def isMutation: Boolean = body match
    case Body.Mutate(_, _) => true
    case _                 => false

  def fqn: String = s"${owner.fqn}.${label.getOrElse(s"reaction_${index + 1}")}"
  override def toString: String = fqn

/** Which clocks a body may read: logical time only, or also physical time. */
@caps.assumeSafe
sealed trait Clock
@caps.assumeSafe
final abstract class LogicalClock extends Clock
@caps.assumeSafe
final abstract class PhysicalClock extends Clock

/** The context of a body for clock `K` and effects `E`. */
type CtxOf[K <: Clock, -E] = K match
  case PhysicalClock => PhysicalCtx[E]
  case LogicalClock  => Ctx[E]

@caps.assumeSafe
object Reaction:

  /** A reaction whose body declared effects `E`: its deadline and tardy handlers get the same
    * effects.
    */
  opaque type Of[E] <: Reaction = Reaction

  object Of:
    private[reactors] def apply[E](r: Reaction): Of[E] = r

    extension [E](r: Of[E])
      /** LF `deadline(d) {= handler =}`: the handler runs instead of the body when it is late. */
      inline def deadline(d: Duration)(handler: PhysicalCtx[E] ?-> Unit): Of[E] =
        r.setDeadline(
          Deadline(
            d,
            Some(
              Body.Imperative(
                c => handler(using c),
                BodyCheck.inspect[PhysicalCtx[E] ?-> Unit](handler, r)
              )
            )
          )
        )

      /** LF `tardy {= handler =}`: runs instead of the body when a triggering or used input carries
        * a tardy message (it came after its federate passed its tag). An empty handler only
        * silences the error. `intendedTag(port)` gives the original tag.
        */
      inline def tardy(handler: PhysicalCtx[E] ?-> Unit): Of[E] =
        r.setTardy(
          Body.Imperative(c => handler(using c), BodyCheck.inspect[PhysicalCtx[E] ?-> Unit](handler, r))
        )

/** Runs a body that may throw declared checked exceptions. The compiler checks the throws against
  * the declared `X` in the body; here every exception is allowed, and the engine turns a throw into
  * a fault.
  */
@caps.assumeSafe
object Throwing:
  def run[C, X <: Exception](body: (C, CanThrow[X]) ?-> Unit, c: C): Unit =
    import scala.unsafeExceptions.canThrowAny
    body(using c, canThrowAny)

/** Builder returned by `reaction(triggers*)`. `E`: the declared effects (the body gets
  * `Ctx[E]`); `K`: the clock the body may read ([[CtxOf]]).
  */
@caps.assumeSafe
final class ReactionBuilder[E, K <: Clock, X <: Exception] private[reactors] (
    owner: Reactor,
    triggers: Vector[TriggerRef],
    sources: Vector[SourceRef],
    effectRefs: Vector[EffectRef],
    label: Option[String],
    physical: Boolean,
    throwing: Boolean,
    capabilities: Set[Capability.Kind]
):
  def uses(s: SourceRef*): ReactionBuilder[E, K, X] =
    ReactionBuilder(owner, triggers, sources ++ s, effectRefs, label, physical, throwing, capabilities)

  /** Declares effects: the body may write, schedule, start or switch exactly these. */
  def effects(e1: EffectRef): ReactionBuilder[E | e1.Key, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ Vector(e1), label, physical, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef): ReactionBuilder[E | e1.Key | e2.Key, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2), label, physical, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef): ReactionBuilder[E | e1.Key | e2.Key | e3.Key, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3), label, physical, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef, e4: EffectRef): ReactionBuilder[E | e1.Key | e2.Key | e3.Key | e4.Key, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3, e4), label, physical, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef, e4: EffectRef, e5: EffectRef): ReactionBuilder[E | e1.Key | e2.Key | e3.Key | e4.Key | e5.Key, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3, e4, e5), label, physical, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef, e4: EffectRef, e5: EffectRef, e6: EffectRef): ReactionBuilder[E | e1.Key | e2.Key | e3.Key | e4.Key | e5.Key | e6.Key, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3, e4, e5, e6), label, physical, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef, e4: EffectRef, e5: EffectRef, e6: EffectRef, e7: EffectRef): ReactionBuilder[E | e1.Key | e2.Key | e3.Key | e4.Key | e5.Key | e6.Key | e7.Key, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3, e4, e5, e6, e7), label, physical, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef, e4: EffectRef, e5: EffectRef, e6: EffectRef, e7: EffectRef, e8: EffectRef): ReactionBuilder[E | e1.Key | e2.Key | e3.Key | e4.Key | e5.Key | e6.Key | e7.Key | e8.Key, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3, e4, e5, e6, e7, e8), label, physical, throwing, capabilities)
  /** Effects chosen at run time, for programs built from data: the compiler does not check the
    * writes of the body (the engine still does, at run time).
    */
  def dynamicEffects(es: EffectRef*): ReactionBuilder[E | EffectRef, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ es, label, physical, throwing, capabilities)

  def named(n: String): ReactionBuilder[E, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs, Some(n), physical, throwing, capabilities)

  /** The body may throw the checked exception `X2` (it gets `CanThrow[X2]`; repeat for more). A
    * throw is a fault, so the reactor needs a supervisor or a federate: the engine checks this when
    * it assembles the program.
    */
  def throws[X2 <: Exception]: ReactionBuilder[E, K, X | X2] =
    ReactionBuilder(owner, triggers, sources, effectRefs, label, physical, true, capabilities)

  /** The body may use effect capability `C` ([[Io]] or [[Rng]]): it gets `Ctx[C]`, which the
    * operations of `C`'s companion need. Repeat for more.
    */
  def uses[C <: Capability](using k: Capability.Of[C]): ReactionBuilder[E | C, K, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs, label, physical, throwing, capabilities + k.kind)

  /** The body may also read physical time (`physicalNow`, `sleep`, `checkDeadline`). */
  def withPhysicalTime: ReactionBuilder[E, PhysicalClock, X] =
    ReactionBuilder(owner, triggers, sources, effectRefs, label, true, throwing, capabilities)

  /** Imperative body. Checked at compile time: effects by type, reads and determinism by
    * [[BodyCheck]]. By value on purpose (see [[BodyCheck.inspect]]).
    *
    * Capture checking (Scala nightly) needs two workarounds here: one context function of two
    * parameters, since a curried one (`Ctx ?-> CanThrow[X] ?-> Unit`) is rejected (its inner
    * closure captures the context); and `& Ctx[E]`, since a closure for the bare match type
    * `CtxOf[K, E]` is rejected (it gets the reduced parameter type with a fresh capability).
    */
  inline def apply(body: (CtxOf[K, E] & Ctx[E], CanThrow[X]) ?-> Unit): Reaction.Of[E] =
    Reaction.Of(
      register(
        Body.Imperative(
          c => Throwing.run(body, c.asInstanceOf[CtxOf[K, E] & Ctx[E]]),
          BodyCheck.inspect[(CtxOf[K, E] & Ctx[E], CanThrow[X]) ?-> Unit](body, this)
        )
      )
    )

  /** Pure body: a function from a read-only view to effects. */
  inline def pure(f: View -> Effects[E]): Reaction.Of[E] =
    // The check only; the source text keeps the lambda parameter (`v => ...`).
    val _ = BodyCheck.inspect[View -> Effects[E]](f, this)
    Reaction.Of(register(Body.Pure(f, SourceText.ofValue(f))))

  /** Reaction declaration without a body. */
  def declared: Reaction = register(Body.Empty)

  def register(body: Body): Reaction =
    val r0 = owner.addReaction(label, triggers, sources, effectRefs, body)
    val r = (if throwing then r0.markThrows() else r0).markUses(capabilities)
    if physical then r.markPhysical() else r

/** Builder returned by `mutation(triggers*)`. `E`: the declared effects (the body gets
  * `MutCtx[E]`, so it can also call [[Mutation.create]] and the other structural changes).
  */
@caps.assumeSafe
final class MutationBuilder[E, X <: Exception] private[reactors] (
    owner: Reactor,
    triggers: Vector[TriggerRef],
    sources: Vector[SourceRef],
    effectRefs: Vector[EffectRef],
    label: Option[String],
    throwing: Boolean,
    capabilities: Set[Capability.Kind]
):
  def uses(s: SourceRef*): MutationBuilder[E, X] =
    MutationBuilder(owner, triggers, sources ++ s, effectRefs, label, throwing, capabilities)

  /** Declares effects, as [[ReactionBuilder.effects]]. */
  def effects(e1: EffectRef): MutationBuilder[E | e1.Key, X] =
    MutationBuilder(owner, triggers, sources, effectRefs ++ Vector(e1), label, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef): MutationBuilder[E | e1.Key | e2.Key, X] =
    MutationBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2), label, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef): MutationBuilder[E | e1.Key | e2.Key | e3.Key, X] =
    MutationBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3), label, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef, e4: EffectRef): MutationBuilder[E | e1.Key | e2.Key | e3.Key | e4.Key, X] =
    MutationBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3, e4), label, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef, e4: EffectRef, e5: EffectRef): MutationBuilder[E | e1.Key | e2.Key | e3.Key | e4.Key | e5.Key, X] =
    MutationBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3, e4, e5), label, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef, e4: EffectRef, e5: EffectRef, e6: EffectRef): MutationBuilder[E | e1.Key | e2.Key | e3.Key | e4.Key | e5.Key | e6.Key, X] =
    MutationBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3, e4, e5, e6), label, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef, e4: EffectRef, e5: EffectRef, e6: EffectRef, e7: EffectRef): MutationBuilder[E | e1.Key | e2.Key | e3.Key | e4.Key | e5.Key | e6.Key | e7.Key, X] =
    MutationBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3, e4, e5, e6, e7), label, throwing, capabilities)
  def effects(e1: EffectRef, e2: EffectRef, e3: EffectRef, e4: EffectRef, e5: EffectRef, e6: EffectRef, e7: EffectRef, e8: EffectRef): MutationBuilder[E | e1.Key | e2.Key | e3.Key | e4.Key | e5.Key | e6.Key | e7.Key | e8.Key, X] =
    MutationBuilder(owner, triggers, sources, effectRefs ++ Vector(e1, e2, e3, e4, e5, e6, e7, e8), label, throwing, capabilities)

  /** Effects chosen at run time: the engine checks the effects of the mutation. */
  def dynamicEffects(es: EffectRef*): MutationBuilder[E | EffectRef, X] =
    MutationBuilder(owner, triggers, sources, effectRefs ++ es, label, throwing, capabilities)
  /** As [[ReactionBuilder.uses]] with a capability. */
  def uses[C <: Capability](using k: Capability.Of[C]): MutationBuilder[E | C, X] =
    MutationBuilder(owner, triggers, sources, effectRefs, label, throwing, capabilities + k.kind)

  /** As [[ReactionBuilder.throws]]. */
  def throws[X2 <: Exception]: MutationBuilder[E, X | X2] =
    MutationBuilder(owner, triggers, sources, effectRefs, label, true, capabilities)

  def named(n: String): MutationBuilder[E, X] =
    MutationBuilder(owner, triggers, sources, effectRefs, Some(n), throwing, capabilities)

  /** Direct-style body, checked as [[ReactionBuilder.apply]]. By value on purpose (see
    * [[BodyCheck.inspect]]).
    */
  inline def apply(body: (MutCtx[E], CanThrow[X]) ?-> Unit): Reaction =
    register(
      Body.Mutate(
        c => Throwing.run(body, c.asInstanceOf[MutCtx[E]]),
        BodyCheck.inspect[(MutCtx[E], CanThrow[X]) ?-> Unit](body, this)
      )
    )

  def register(body: Body): Reaction =
    val r = owner.addReaction(label, triggers, sources, effectRefs, body).markUses(capabilities)
    if throwing then r.markThrows() else r

/** A bank of reactors: `b = new[n] R()`. */
@caps.assumeSafe
final class Bank[R <: Reactor] private[reactors] (val name: String, ms: Vector[R]):
  def width: Int = ms.size

  /** The reactor that declares the bank ([[Reactor.Enclosing]] of the members). */
  type Enclosing

  /** A member, as [[apply]] gives it. */
  type MemberOf = R { type Member = Bank.this.type; type Enclosing = Bank.this.Enclosing }

  /** Member `i`: declaring a port set of this bank as an effect permits writing its ports. */
  def apply(i: Int): MemberOf = members(i)

  /** The members; see [[apply]]. */
  def members: Vector[MemberOf] = ms.asInstanceOf[Vector[MemberOf]]

  /** The same port of every member, bank-major: LF `b.out`. Declared as an effect, it permits
    * writing the ports of the members (`b(i).out.set(v)`; the engine checks the port at run time).
    */
  def ports[T, D <: PortDirection](f: R => PortSet[T] { type Dir <: D }): BankPorts[T] {
    type Key = Bank.this.type; type Dir = D; type Owner = MemberOf; type Up = Bank.this.Enclosing
  } =
    val sets = ms.map(f)
    val portName = sets.headOption match
      case Some(p: Port[T] @unchecked)      => p.name
      case Some(m: MultiPort[T] @unchecked) => m.name
      case _                                => "?"
    BankPorts(this, portName, sets.flatMap(_.channels)).asInstanceOf[BankPorts[T] {
      type Key = Bank.this.type; type Dir = D; type Owner = MemberOf; type Up = Bank.this.Enclosing
    }]

/** A connection statement. Channels are paired at assembly. `allow`: warnings that this statement
  * may cause (see [[Assembly.of]]).
  */
@caps.assumeSafe
final case class Connection private[reactors] (
    owner: Reactor,
    mode: Option[Mode],
    left: Vector[PortSet[?]],
    right: Vector[PortSet[?]],
    iterated: Boolean,
    delay: Option[Duration],
    physical: Boolean,
    link: Option[LinkSpec] = None,
    allow: Set[Warning] = Set.empty
)

/** Ordered declarations of a reactor, kept for assembly and LF export. */
@caps.assumeSafe
enum Decl derives CanEqual:
  case PortDecl(port: PortSet[?] & Element)
  case TimerDecl(timer: Timer)
  case ActionDecl(action: Action[?])
  case WatchdogDecl(watchdog: Watchdog)
  case SupervisorDecl(supervisor: Supervisor)
  case StateDecl(state: State[?])

  /** `defaultSource`: LF source of the class default (or of the value, if unknown). */
  case ParamDecl(name: String, typeName: String, defaultSource: String, value: Any)
  case ChildDecl(name: String, mode: Option[Mode], members: Vector[Reactor], bank: Boolean)
  case ConnectionDecl(connection: Connection)
  case ReactionDecl(reaction: Reaction)
  case ModeDecl(mode: Mode)
  case MethodDecl(
      mode: Option[Mode],
      name: String,
      args: Vector[(String, String)],
      returnType: Option[String],
      body: String,
      const: Boolean
  )
  case PreambleDecl(code: String)

@caps.assumeSafe
final case class ReactorError(msg: String) extends RuntimeException(msg)

/** Base class of all reactors. Declare elements in the constructor. */
@caps.assumeSafe
object Reactor:
  /** Reactors compare by identity. */
  given CanEqual[Reactor, Reactor] = CanEqual.derived

  /** What `connect` in reactor `R` accepts as a source of values of type `T`: an input of `R` or
    * an output of a child of `R` (one level of hierarchy, LF). Subtypes of `T` are accepted.
    */
  type Source[R <: Reactor, T] =
    (PortSet[? <: T] { type Dir = InputDir; type Owner = R }) |
      (PortSet[? <: T] { type Dir = OutputDir; type Up = R })

  /** What `connect` in reactor `R` accepts as a destination of values of type `T`: an output of
    * `R` or an input of a child of `R`.
    */
  type Target[R <: Reactor, T] =
    (PortSet[T] { type Dir = OutputDir; type Owner = R }) |
      (PortSet[T] { type Dir = InputDir; type Up = R })

@caps.assumeSafe
abstract class Reactor extends caps.Pure:

  /** The bank this reactor is a member of, as seen through `bank(i)`: then declaring a port set of
    * the bank permits writing the ports of this reactor ([[Port.Group]]). Abstract otherwise.
    */
  type Member

  /** The reactor that contains this one, as seen through `child(r)` or `bank(i)`: then `connect`
    * accepts the ports of this reactor in the parent. Abstract otherwise.
    */
  type Enclosing

  /** Types of declared ports: they keep [[Member]] (a bank member's ports can be written by a
    * reaction that declares the bank's ports) and the owner (for `connect`). Use them when a port
    * `val` has an explicit type.
    */
  type In[T] = Input[T] { type Group = Member; type Owner = Reactor.this.type; type Up = Enclosing }
  type Out[T] = Output[T] { type Group = Member; type Owner = Reactor.this.type; type Up = Enclosing }
  type MultiIn[T] = MultiPort[T] {
    type Group = Member; type Dir = InputDir; type Owner = Reactor.this.type; type Up = Enclosing
  }
  type MultiOut[T] = MultiPort[T] {
    type Group = Member; type Dir = OutputDir; type Owner = Reactor.this.type; type Up = Enclosing
  }

  /** A multiport whose direction is known only at run time: it cannot be a typed `connect` end. */
  type Multi[T] = MultiPort[T] {
    type Group = Member; type Owner = Reactor.this.type; type Up = Enclosing
  }

  private var instName: String = "main"
  private var parentRef: Option[Reactor] = None
  private var parentModeRef: Option[Mode] = None
  private var bankIdx: Option[Int] = None
  private var enclaveFlag = false
  private var federateRef: Option[FederateSpec] = None
  private var maxwaitOpt: Option[Duration] = None
  private var currentMode: Option[Mode] = None
  private var sealedFlag = false
  // Internal buffers: not capabilities of the reactor (capture checking).
  @caps.unsafe.untrackedCaptures private val declBuf = ArrayBuffer.empty[Decl]
  private var declaredDecls: Option[Vector[Decl]] = None
  private var structureLogRef: StructureLog | Null = null
  @caps.unsafe.untrackedCaptures private val sources = java.util.IdentityHashMap[AnyRef, Map[String, String]]()
  private var reactionCount = 0

  /** LF class name; defaults to the Scala class name. */
  def className: String = getClass.getSimpleName.stripSuffix("$")

  /** Optional LF type parameters, for export. */
  def typeParams: Vector[String] = Vector.empty

  def name: String = instName
  def parent: Option[Reactor] = parentRef

  /** Mode of the parent that contains this instance. */
  def parentMode: Option[Mode] = parentModeRef
  def bankIndex: Option[Int] = bankIdx

  /** True if this instance runs as an enclave: its own event queue and logical clock. */
  def isEnclave: Boolean = enclaveFlag

  /** Where this instance runs if it is a federate (a direct child of a [[Federation]]). */
  def federateSpec: Option[FederateSpec] = federateRef

  private[reactors] def markFederate(spec: FederateSpec): Unit =
    enclaveFlag = true
    federateRef = Some(spec)

  /** LF `@maxwait`: an enclave may start a tag `t` once physical time passes `t + maxwait`, even if
    * an upstream enclave has not finished `t` (decentralized coordination, real time only).
    * Messages that arrive for a tag it has passed are tardy.
    */
  def maxwait: Option[Duration] = maxwaitOpt
  def fqn: String = parentRef.fold(instName)(p => s"${p.fqn}.$instName")
  def decls: Vector[Decl] = declBuf.toVector
  override def toString: String = fqn

  final lazy val startup: Builtin = Builtin(BuiltinKind.Startup, this)
  final lazy val shutdown: Builtin = Builtin(BuiltinKind.Shutdown, this)
  final lazy val reset: Builtin = Builtin(BuiltinKind.Reset, this)

  private[reactors] def checkOpen(): Unit =
    if sealedFlag && !frozenStatically then
      throw ReactorError(s"$fqn is already assembled; it cannot change")

  /** True if the compiler proves that nothing declares after assembly (the capability DSL:
    * `Program.of` consumes the reactor).
    */
  private[reactors] def frozenStatically: Boolean = false

  private[reactors] def seal(): Unit =
    if !sealedFlag then declaredDecls = Some(declBuf.toVector)
    sealedFlag = true
  private[reactors] def isSealed: Boolean = sealedFlag

  /** Structural changes of the program rooted here (used on the top-level reactor). */
  private[reactors] def structureLog: StructureLog = synchronized {
    if structureLogRef eq null then structureLogRef = StructureLog()
    structureLogRef.nn
  }

  /** The declarations made by the constructor, before any mutation. */
  private[reactors] def declared: Vector[Decl] = declaredDecls.getOrElse(decls)

  /** Restores the declared structure of this subtree (a supervisor restart): children created by
    * mutations are dropped, deleted declared children come back, connections and dynamically
    * supervised children are as declared. Returns the reactors whose declarations changed.
    */
  private[reactors] def restoreDeclared(): Vector[Reactor] =
    val mine = declared
    val changed = Vector.newBuilder[Reactor]
    if declBuf.toVector != mine then
      declBuf.clear()
      declBuf ++= mine
      changed += this
    mine.foreach {
      case Decl.SupervisorDecl(s) if s.dynamicChildren.nonEmpty =>
        s.setDynamicChildren(Vector.empty)
        changed += this
      case _ => ()
    }
    mine.foreach {
      case Decl.ChildDecl(_, _, ms, _) =>
        ms.foreach { c =>
          if !c.parentRef.exists(_ eq this) then
            c.parentRef = Some(this)
            changed += this
          changed ++= c.restoreDeclared()
        }
      case _ => ()
    }
    changed.result().distinct

  /** Current declarations, to roll back a rejected mutation. */
  private[reactors] def snapshotDecls: Vector[Decl] = declBuf.toVector

  private[reactors] def restoreDecls(ds: Vector[Decl]): Unit =
    declBuf.clear()
    declBuf ++= ds

  /** Undoes [[adoptDynamic]] of a rejected mutation. */
  private[reactors] def detach(): Unit = parentRef = None

  private def add[A](d: Decl, a: A): A =
    checkOpen()
    declBuf += d
    a

  // Ports

  protected def input[T](using n: ValName, t: TypeName[T]): In[T] = inputNamed(n.value, t.value)
  protected def output[T](using n: ValName, t: TypeName[T]): Out[T] = outputNamed(n.value, t.value)
  protected def multiInput[T](width: Int)(using n: ValName, t: TypeName[T]): MultiIn[T] =
    multiInputNamed(n.value, t.value, width, width.toString)
  protected def multiOutput[T](width: Int)(using n: ValName, t: TypeName[T]): MultiOut[T] =
    multiOutputNamed(n.value, t.value, width, width.toString)

  protected def inputNamed[T](name: String, typeName: String): In[T] =
    val p = Input[T](name, this, typeName)
    add(Decl.PortDecl(p), p.asInstanceOf[In[T]])
  protected def outputNamed[T](name: String, typeName: String): Out[T] =
    val p = Output[T](name, this, typeName)
    add(Decl.PortDecl(p), p.asInstanceOf[Out[T]])
  protected def multiInputNamed[T](
      name: String,
      typeName: String,
      width: Int,
      widthSource: String
  ): MultiIn[T] =
    multiportNamed[T](name, typeName, isInput = true, width, widthSource).asInstanceOf[MultiIn[T]]
  protected def multiOutputNamed[T](
      name: String,
      typeName: String,
      width: Int,
      widthSource: String
  ): MultiOut[T] =
    multiportNamed[T](name, typeName, isInput = false, width, widthSource).asInstanceOf[MultiOut[T]]

  /** A multiport whose direction is a run-time value (programs built from data). */
  protected def multiportNamed[T](
      name: String,
      typeName: String,
      isInput: Boolean,
      width: Int,
      widthSource: String
  ): Multi[T] =
    val p = MultiPort[T](name, this, typeName, isInput, width, widthSource)
    add(Decl.PortDecl(p), p.asInstanceOf[Multi[T]])

  // Timers and actions

  protected def timer(offset: Duration = Duration.Zero, period: Duration = Duration.Zero)(using
      n: ValName
  ): Timer = timerNamed(n.value, offset, Option.when(!period.isZero)(period))

  protected def timerNamed(name: String, offset: Duration, period: Option[Duration]): Timer =
    val t = Timer(name, this, currentMode, offset, period)
    add(Decl.TimerDecl(t), t)

  protected def logicalAction[T](
      minDelay: Duration = Duration.Zero,
      minSpacing: Option[Duration] = None,
      policy: Policy = Policy.Defer
  )(using n: ValName, t: TypeName[T]): Action[T] =
    actionNamed(n.value, physical = false, minDelay, minSpacing, policy, t.value)

  protected def physicalAction[T](
      minDelay: Duration = Duration.Zero,
      minSpacing: Option[Duration] = None,
      policy: Policy = Policy.Defer
  )(using n: ValName, t: TypeName[T]): Action[T] =
    actionNamed(n.value, physical = true, minDelay, minSpacing, policy, t.value)

  protected def actionNamed[T](
      name: String,
      physical: Boolean,
      minDelay: Duration,
      minSpacing: Option[Duration],
      policy: Policy,
      typeName: String
  ): Action[T] =
    val a = Action[T](name, this, currentMode, physical, minDelay, minSpacing, policy, typeName)
    add(Decl.ActionDecl(a), a)

  // Watchdogs

  /** LF `watchdog w(timeout) -> effects {= handler =}`: `effects` (actions of this reactor) are
    * what the handler may schedule. The handler gets a [[ClockCtx]]: it may read physical time,
    * the state of its reactor and request a stop; it cannot write ports, switch modes, start
    * watchdogs or update a deadline (compile errors). It reads no ports ([[BodyCheck]]).
    */
  protected inline def watchdog(timeout: Duration)(
      handler: ClockCtx[Nothing] ?-> Unit
  )(using n: ValName): Watchdog =
    watchdogWith(
      n.value,
      timeout,
      Vector(),
      Body.Imperative(
        c => handler(using c),
        BodyCheck.inspectHandler[ClockCtx[Nothing] ?-> Unit](handler, Vector())
      )
    )

  protected inline def watchdogNamed(name: String, timeout: Duration)(
      handler: ClockCtx[Nothing] ?-> Unit
  ): Watchdog =
    watchdogWith(
      name,
      timeout,
      Vector(),
      Body.Imperative(
        c => handler(using c),
        BodyCheck.inspectHandler[ClockCtx[Nothing] ?-> Unit](handler, Vector())
      )
    )

  protected inline def watchdog(timeout: Duration, e1: Action[?])(
      handler: ClockCtx[e1.Key] ?-> Unit
  )(using n: ValName): Watchdog =
    watchdogWith(
      n.value,
      timeout,
      Vector(e1),
      Body.Imperative(
        c => handler(using c),
        BodyCheck.inspectHandler[ClockCtx[e1.Key] ?-> Unit](handler, Vector(e1))
      )
    )

  protected inline def watchdogNamed(name: String, timeout: Duration, e1: Action[?])(
      handler: ClockCtx[e1.Key] ?-> Unit
  ): Watchdog =
    watchdogWith(
      name,
      timeout,
      Vector(e1),
      Body.Imperative(
        c => handler(using c),
        BodyCheck.inspectHandler[ClockCtx[e1.Key] ?-> Unit](handler, Vector(e1))
      )
    )

  protected inline def watchdog(timeout: Duration, e1: Action[?], e2: Action[?])(
      handler: ClockCtx[e1.Key | e2.Key] ?-> Unit
  )(using n: ValName): Watchdog =
    watchdogWith(
      n.value,
      timeout,
      Vector(e1, e2),
      Body.Imperative(
        c => handler(using c),
        BodyCheck.inspectHandler[ClockCtx[e1.Key | e2.Key] ?-> Unit](handler, Vector(e1, e2))
      )
    )

  protected inline def watchdogNamed(name: String, timeout: Duration, e1: Action[?], e2: Action[?])(
      handler: ClockCtx[e1.Key | e2.Key] ?-> Unit
  ): Watchdog =
    watchdogWith(
      name,
      timeout,
      Vector(e1, e2),
      Body.Imperative(
        c => handler(using c),
        BodyCheck.inspectHandler[ClockCtx[e1.Key | e2.Key] ?-> Unit](handler, Vector(e1, e2))
      )
    )

  protected inline def watchdog(timeout: Duration, e1: Action[?], e2: Action[?], e3: Action[?])(
      handler: ClockCtx[e1.Key | e2.Key | e3.Key] ?-> Unit
  )(using n: ValName): Watchdog =
    watchdogWith(
      n.value,
      timeout,
      Vector(e1, e2, e3),
      Body.Imperative(
        c => handler(using c),
        BodyCheck.inspectHandler[ClockCtx[e1.Key | e2.Key | e3.Key] ?-> Unit](handler, Vector(e1, e2, e3))
      )
    )

  protected inline def watchdogNamed(name: String, timeout: Duration, e1: Action[?], e2: Action[?], e3: Action[?])(
      handler: ClockCtx[e1.Key | e2.Key | e3.Key] ?-> Unit
  ): Watchdog =
    watchdogWith(
      name,
      timeout,
      Vector(e1, e2, e3),
      Body.Imperative(
        c => handler(using c),
        BodyCheck.inspectHandler[ClockCtx[e1.Key | e2.Key | e3.Key] ?-> Unit](handler, Vector(e1, e2, e3))
      )
    )

  protected inline def watchdog(timeout: Duration, e1: Action[?], e2: Action[?], e3: Action[?], e4: Action[?])(
      handler: ClockCtx[e1.Key | e2.Key | e3.Key | e4.Key] ?-> Unit
  )(using n: ValName): Watchdog =
    watchdogWith(
      n.value,
      timeout,
      Vector(e1, e2, e3, e4),
      Body.Imperative(
        c => handler(using c),
        BodyCheck.inspectHandler[ClockCtx[e1.Key | e2.Key | e3.Key | e4.Key] ?-> Unit](handler, Vector(e1, e2, e3, e4))
      )
    )

  protected inline def watchdogNamed(name: String, timeout: Duration, e1: Action[?], e2: Action[?], e3: Action[?], e4: Action[?])(
      handler: ClockCtx[e1.Key | e2.Key | e3.Key | e4.Key] ?-> Unit
  ): Watchdog =
    watchdogWith(
      name,
      timeout,
      Vector(e1, e2, e3, e4),
      Body.Imperative(
        c => handler(using c),
        BodyCheck.inspectHandler[ClockCtx[e1.Key | e2.Key | e3.Key | e4.Key] ?-> Unit](handler, Vector(e1, e2, e3, e4))
      )
    )

  protected def watchdogWith(
      name: String,
      timeout: Duration,
      effects: Vector[EffectRef],
      handler: Body
  ): Watchdog =
    val w = Watchdog(name, this, currentMode, timeout, effects, handler)
    add(Decl.WatchdogDecl(w), w)

  // Supervision

  /** Supervises `children` (direct children of this reactor) with the default strategy. */
  protected def supervise(children: Reactor*)(using n: ValName): Supervisor =
    superviseNamed(n.value, children.toVector, Strategy())

  /** Supervises `children` (direct children of this reactor) with `strategy`. */
  protected def supervise(strategy: Strategy, children: Reactor*)(using n: ValName): Supervisor =
    superviseNamed(n.value, children.toVector, strategy)

  protected def superviseNamed(
      name: String,
      children: Vector[Reactor],
      strategy: Strategy
  ): Supervisor =
    checkOpen()
    val faults = Action[Vector[Fault]](
      name,
      this,
      currentMode,
      physical = false,
      Duration.Zero,
      None,
      Policy.Defer,
      "Vector[Fault]"
    )
    val s = Supervisor(name, this, currentMode, children, strategy, faults)
    add(Decl.SupervisorDecl(s), s)

  // State and parameters

  /** State variable. `init` is evaluated once per run. */
  protected inline def state[T](inline init: T, reset: Boolean = false)(using
      n: ValName,
      t: TypeName[T]
  ): State[T] = stateNamed(n.value, () => init, reset, t.value, SourceText.of(init))

  protected def stateNamed[T](
      name: String,
      init: () -> T,
      reset: Boolean,
      typeName: String,
      initSource: String
  ): State[T] =
    val s = State[T](name, this, currentMode, init, reset, typeName, initSource)
    add(Decl.StateDecl(s), s)

  /** Records a constructor parameter for LF export and returns its value. */
  protected inline def param[T](inline value: T)(using t: TypeName[T]): T =
    paramNamed(SourceText.of(value), t.value, value, ShowValue(value))

  protected def paramNamed[T](name: String, typeName: String, value: T, defaultSource: String): T =
    add(Decl.ParamDecl(name, typeName, defaultSource, value), value)

  // Hierarchy

  /** A child of this reactor: its ports can be connected here ([[Reactor.Source]], [[Reactor.Target]]). */
  protected def child[R <: Reactor](r: R)(using n: ValName): R { type Enclosing = Reactor.this.type } =
    childNamed(n.value, r)

  protected def childNamed[R <: Reactor](name: String, r: R): R { type Enclosing = Reactor.this.type } =
    r.adopt(this, name, currentMode, None)
    add(Decl.ChildDecl(name, currentMode, Vector(r), bank = false), r)
      .asInstanceOf[R { type Enclosing = Reactor.this.type }]

  protected def bank[R <: Reactor](width: Int)(make: Int => R)(using
      n: ValName
  ): Bank[R] { type Enclosing = Reactor.this.type } =
    bankNamed(n.value, width)(make)

  protected def bankNamed[R <: Reactor](name: String, width: Int)(
      make: Int => R
  ): Bank[R] { type Enclosing = Reactor.this.type } =
    val ms = Vector.tabulate(width) { i =>
      val r = make(i)
      r.adopt(this, s"$name[$i]", currentMode, Some(i))
      r
    }
    add(Decl.ChildDecl(name, currentMode, ms, bank = true), Bank(name, ms))
      .asInstanceOf[Bank[R] { type Enclosing = Reactor.this.type }]

  /** LF `@enclave c = new R()`: the child runs in its own enclave. */
  protected def enclave[R <: Reactor](r: R)(using n: ValName): R { type Enclosing = Reactor.this.type } =
    enclaveNamed(n.value, r)

  /** LF `@enclave @maxwait(d) c = new R()`. */
  protected def enclave[R <: Reactor](r: R, maxwait: Duration)(using
      n: ValName
  ): R { type Enclosing = Reactor.this.type } =
    enclaveNamed(n.value, r, Some(maxwait))

  protected def enclaveNamed[R <: Reactor](
      name: String,
      r: R,
      maxwait: Option[Duration] = None
  ): R { type Enclosing = Reactor.this.type } =
    r.enclaveFlag = true
    r.maxwaitOpt = maxwait
    childNamed(name, r)

  /** LF `@enclave b = new[n] R()`: every member is an enclave. */
  protected def enclaveBankNamed[R <: Reactor](
      name: String,
      width: Int,
      maxwait: Option[Duration] = None
  )(make: Int => R): Bank[R] { type Enclosing = Reactor.this.type } =
    bankNamed(name, width) { i =>
      val r = make(i)
      r.enclaveFlag = true
      r.maxwaitOpt = maxwait
      r
    }

  // Structural changes made by mutations at run time (the reactor is sealed by then).

  private[reactors] def adoptDynamic(r: Reactor, name: String, m: Option[Mode]): Unit =
    r.adopt(this, name, m, None)
    declBuf += Decl.ChildDecl(name, m, Vector(r), bank = false)

  private[reactors] def removeChild(r: Reactor): Unit =
    val i = declBuf.indexWhere {
      case Decl.ChildDecl(_, _, Vector(c), false) => c eq r
      case _                                      => false
    }
    if i >= 0 then
      val _ = declBuf.remove(i)
      r.parentRef = None

  private[reactors] def addConnectionDynamic(c: Connection): Unit =
    declBuf += Decl.ConnectionDecl(c)

  private[reactors] def removeConnections(p: Connection => Boolean): Vector[Connection] =
    val gone = declBuf.collect { case Decl.ConnectionDecl(c) if p(c) => c }.toVector
    declBuf.filterInPlace {
      case Decl.ConnectionDecl(c) => !gone.exists(_ eq c)
      case _                      => true
    }
    gone

  private def adopt(p: Reactor, n: String, m: Option[Mode], idx: Option[Int]): Unit =
    if parentRef.isDefined then throw ReactorError(s"$fqn already has a parent")
    parentRef = Some(p)
    instName = n
    parentModeRef = m
    bankIdx = idx

  // Connections

  /** LF `from -> to`. Checked at compile time: the value types match (a subtype may flow to its
    * supertype) and the connection spans one level of hierarchy ([[Reactor.Source]], [[Reactor.Target]]).
    * `allow`: the warnings this connection may cause, for example `Set(Warning.WidthMismatch)` (LF
    * `@allow("width-mismatch")`); others fail assembly.
    */
  protected def connect[T](
      from: Reactor.Source[this.type, T],
      to: Reactor.Target[this.type, T],
      allow: Set[Warning] = Set.empty
  ): Connection =
    connectDynamic(Vector(from), Vector(to), iterated = false, None, physical = false, allow)

  /** LF `from -> to after d`. */
  protected def connect[T](
      from: Reactor.Source[this.type, T],
      to: Reactor.Target[this.type, T],
      after: Duration
  ): Connection =
    connectDynamic(Vector(from), Vector(to), iterated = false, Some(after), physical = false)

  /** LF `@allow(...) from -> to after d`. */
  protected def connect[T](
      from: Reactor.Source[this.type, T],
      to: Reactor.Target[this.type, T],
      after: Duration,
      allow: Set[Warning]
  ): Connection =
    connectDynamic(Vector(from), Vector(to), iterated = false, Some(after), physical = false, allow)

  /** LF `from ~> to`: the tag comes from physical time at delivery. */
  protected def connectPhysical[T](
      from: Reactor.Source[this.type, T],
      to: Reactor.Target[this.type, T],
      allow: Set[Warning] = Set.empty
  ): Connection =
    connectDynamic(Vector(from), Vector(to), iterated = false, None, physical = true, allow)

  /** LF `(from)+ -> to`: repeat the left side to fill the right side. */
  protected def broadcast[T](
      from: Reactor.Source[this.type, T],
      to: Reactor.Target[this.type, T],
      allow: Set[Warning] = Set.empty
  ): Connection =
    connectDynamic(Vector(from), Vector(to), iterated = true, None, physical = false, allow)

  /** LF `a, b -> c, d`: lists of port sets, paired channel by channel. */
  protected def connectAll[T](
      from: Vector[Reactor.Source[this.type, T]],
      to: Vector[Reactor.Target[this.type, T]],
      iterated: Boolean,
      after: Option[Duration],
      physical: Boolean,
      allow: Set[Warning] = Set.empty
  ): Connection = connectDynamic(from, to, iterated, after, physical, allow)

  /** A connection for programs built from data: types and directions are not checked at compile
    * time; the assembly still checks the directions.
    */
  protected def connectDynamic(
      from: Vector[PortSet[?]],
      to: Vector[PortSet[?]],
      iterated: Boolean,
      after: Option[Duration],
      physical: Boolean,
      allow: Set[Warning] = Set.empty
  ): Connection =
    val c = Connection(this, currentMode, from, to, iterated, after, physical, None, allow)
    add(Decl.ConnectionDecl(c), c)

  private[reactors] def addLink(
      from: Port[?],
      to: Port[?],
      after: Option[Duration],
      physical: Boolean,
      spec: LinkSpec
  ): Connection =
    val c =
      Connection(this, currentMode, Vector(from), Vector(to), false, after, physical, Some(spec))
    add(Decl.ConnectionDecl(c), c)

  // Modes

  protected def mode(using n: ValName): Mode = modeNamed(n.value, initial = false)
  protected def initialMode(using n: ValName): Mode = modeNamed(n.value, initial = true)

  protected def modeNamed(name: String, initial: Boolean): Mode =
    val m = Mode(name, this, initial)
    add(Decl.ModeDecl(m), m)

  /** Declarations inside `body` belong to mode `m`. */
  protected def inMode(m: Mode)(body: => Unit): Unit =
    if m.owner ne this then throw ReactorError(s"mode $m does not belong to $fqn")
    if currentMode.isDefined then throw ReactorError("modes cannot nest; use a child reactor")
    currentMode = Some(m)
    try body
    finally currentMode = None

  /** Declarations from now on belong to `m` (none: to no mode). The statement form of [[inMode]],
    * for the capability DSL (`reactors.cap`), whose declarations cannot be in a closure.
    */
  private[reactors] def declareInMode(m: Option[Mode]): Unit =
    m.foreach(x => if x.owner ne this then throw ReactorError(s"mode $x does not belong to $fqn"))
    currentMode = m

  // Reactions

  /** A reaction. Its body sees logical time only (see [[ReactionBuilder.withPhysicalTime]]). */
  protected def reaction(triggers: TriggerRef*): ReactionBuilder[Nothing, LogicalClock, Nothing] =
    ReactionBuilder(this, triggers.toVector, Vector.empty, Vector.empty, None, false, false, Set.empty)

  /** A reaction whose body may also read physical time (typically triggered by a physical action). */
  protected def physicalReaction(triggers: TriggerRef*): ReactionBuilder[Nothing, PhysicalClock, Nothing] =
    ReactionBuilder(this, triggers.toVector, Vector.empty, Vector.empty, None, true, false, Set.empty)

  /** An outside source of events for physical action `a` (a sensor, a socket, a timer thread):
    * at startup, `start` runs once on its own daemon thread, outside every reaction, and schedules
    * `a` through the handle whenever it likes. The LF idiom (a startup reaction that starts a
    * thread) written once here, so that reaction bodies stay deterministic ([[BodyCheck]]).
    */
  protected inline def physicalSource[T](a: Action[T])(start: PhysicalHandle[T] -> Unit): Reaction =
    physicalSourceWith(a, start, SourceText.ofValue(start))

  protected def physicalSourceWith[T](
      a: Action[T],
      start: PhysicalHandle[T] -> Unit,
      code: String
  ): Reaction =
    if !a.physical then throw ReactorError(s"$a is not a physical action")
    val run: ReactionContext -> Unit = c =>
      val h = c.physicalHandle(a)
      val t = Thread(() => start(h), s"${a.fqn}-source")
      t.setDaemon(true)
      t.start()
    addReaction(None, Vector(startup), Vector.empty, Vector(a), Body.Imperative(run, code))

  /** LF `mutation(triggers)`: a reaction that may create, delete, connect and disconnect. */
  protected def mutation(triggers: TriggerRef*): MutationBuilder[Nothing, Nothing] =
    MutationBuilder(this, triggers.toVector, Vector.empty, Vector.empty, None, false, Set.empty)

  private[reactors] def addReaction(
      label: Option[String],
      triggers: Vector[TriggerRef],
      sources: Vector[SourceRef],
      effects: Vector[EffectRef],
      body: Body
  ): Reaction =
    val r = Reaction(this, currentMode, reactionCount, label, triggers, sources, effects, body)
    reactionCount += 1
    add(Decl.ReactionDecl(r), r)

  // Target code kept only for LF export.

  /** Records an LF method (`def` in Scala) so that LF export can emit it. */
  protected def method(
      name: String,
      args: Vector[(String, String)],
      returnType: Option[String],
      body: String,
      const: Boolean = false
  ): Unit = add(Decl.MethodDecl(currentMode, name, args, returnType, body, const), ())

  protected def preamble(code: String): Unit = add(Decl.PreambleDecl(code), ())

  /** Records the LF source of one field of a declared element (for example the period of a timer
    * that is a parameter reference), so that LF export can reproduce it.
    */
  protected def lfSource(element: AnyRef, field: String, source: String): Unit =
    recordSource(element, field, source)

  private[reactors] def recordSource(element: AnyRef, field: String, source: String): Unit =
    val old = Option(sources.get(element)).getOrElse(Map.empty)
    val _ = sources.put(element, old + (field -> source))

  /** LF source recorded with [[lfSource]]. */
  def lfSourceOf(element: AnyRef, field: String): Option[String] =
    Option(sources.get(element)).flatMap(_.get(field))

/** Literal form of a parameter value, for LF export. */
@caps.assumeSafe
object ShowValue:
  def apply(v: Any): String = v match
    case s: String => "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    case d: Long   => d.toString
    case other     => String.valueOf(other)

// Companions, so that safe code may call the synthetic `apply`.
@caps.assumeSafe
object ModeTransition
@caps.assumeSafe
object Deadline
@caps.assumeSafe
object Connection
@caps.assumeSafe
object ReactorError
@caps.assumeSafe
object Policy
@caps.assumeSafe
object BuiltinKind
@caps.assumeSafe
object Body
@caps.assumeSafe
object Decl
