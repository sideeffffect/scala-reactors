package reactors

import scala.collection.mutable.ArrayBuffer

// Reference kinds used in reaction signatures.

/** Can appear in the trigger list of a reaction. */
sealed trait TriggerRef

/** Can appear in the `uses` (sources) list of a reaction. */
sealed trait SourceRef

/** Can appear in the effects list of a reaction. */
sealed trait EffectRef

/** A declared element of a reactor. */
sealed trait Element:
  def name: String
  def owner: Reactor

  /** Mode of `owner` that contains this element, if any. */
  def mode: Option[Mode]
  def fqn: String = s"${owner.fqn}.$name"

/** One or more port channels, in connection order. */
sealed trait PortSet[T] extends TriggerRef with SourceRef with EffectRef:
  def channels: Vector[Port[T]]
  def width: Int = channels.size

/** A single port channel. */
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

  /** Value at the current tag, if present. */
  def getOption(using ctx: ReactionContext): Option[T] = ctx.read(this)

  /** Value at the current tag. Fails if absent. */
  def get(using ctx: ReactionContext): T =
    ctx
      .read(this)
      .getOrElse(throw ReactorError(s"port $fqn is absent at ${ctx.tag.relativeTo(ctx.startTime)}"))
  def isPresent(using ctx: ReactionContext): Boolean = ctx.read(this).isDefined

  /** Makes the port present with value `v` at the current tag. */
  def set(v: T)(using ctx: ReactionContext): Unit = ctx.write(this, v)

  /** Pure form of [[set]]. */
  def :=(v: T): Effects = Effects(Vector(Effect.SetPort(this, v)))

  override def toString: String = fqn

final class Input[T] private[reactors] (
    name: String,
    owner: Reactor,
    typeName: String,
    multiport: Option[(MultiPort[T], Int)] = None
) extends Port[T](name, owner, typeName, multiport):
  def isInput = true

final class Output[T] private[reactors] (
    name: String,
    owner: Reactor,
    typeName: String,
    multiport: Option[(MultiPort[T], Int)] = None
) extends Port[T](name, owner, typeName, multiport):
  def isInput = false

/** A multiport: `input[4] in: T`. */
final class MultiPort[T] private[reactors] (
    val name: String,
    val owner: Reactor,
    val typeName: String,
    val isInput: Boolean,
    w: Int,
    val widthSource: String
) extends PortSet[T]
    with Element:
  def mode: Option[Mode] = None
  val channels: Vector[Port[T]] = Vector.tabulate(w) { i =>
    if isInput then Input[T](s"$name[$i]", owner, typeName, Some(this -> i))
    else Output[T](s"$name[$i]", owner, typeName, Some(this -> i))
  }
  def apply(i: Int): Port[T] = channels(i)

  /** Values of all channels at the current tag. */
  def values(using ctx: ReactionContext): Vector[Option[T]] = channels.map(ctx.read)
  def isPresent(using ctx: ReactionContext): Boolean = channels.exists(ctx.read(_).isDefined)

  /** Indices of present channels. */
  def presentChannels(using ctx: ReactionContext): Vector[Int] =
    channels.indices.filter(i => ctx.read(channels(i)).isDefined).toVector
  override def toString: String = fqn

/** The same port selected in every member of a bank: `b.out` in LF. */
final class BankPorts[T] private[reactors] (
    val bank: Bank[?],
    val portName: String,
    val channels: Vector[Port[T]]
) extends PortSet[T]:
  override def toString: String = s"${bank.name}.$portName"

/** LF `interleaved(b.out)`: port-major order of a bank port set. */
final class Interleaved[T] private[reactors] (val inner: BankPorts[T]) extends PortSet[T]:
  val channels: Vector[Port[T]] =
    val n = inner.bank.width
    val perMember = if n == 0 then 0 else inner.channels.size / n
    Vector.tabulate(perMember, n)((p, b) => inner.channels(b * perMember + p)).flatten

def interleaved[T](ps: BankPorts[T]): Interleaved[T] = Interleaved(ps)

final class Timer private[reactors] (
    val name: String,
    val owner: Reactor,
    val mode: Option[Mode],
    val offset: Duration,
    val period: Option[Duration]
) extends Element
    with TriggerRef:
  def isPresent(using ctx: ReactionContext): Boolean = ctx.timerPresent(this)
  override def toString: String = fqn

/** Spacing policy of an action with a `min_spacing`. */
enum Policy:
  case Defer, Drop, Replace, Update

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
  def getOption(using ctx: ReactionContext): Option[T] = ctx.readAction(this)
  def get(using ctx: ReactionContext): T =
    ctx
      .readAction(this)
      .getOrElse(
        throw ReactorError(s"action $fqn is absent at ${ctx.tag.relativeTo(ctx.startTime)}")
      )
  def isPresent(using ctx: ReactionContext): Boolean = ctx.readAction(this).isDefined

  /** Schedules the action at `min_delay + extra` after the current tag. */
  def schedule(v: T, extra: Duration = Duration.Zero)(using ctx: ReactionContext): Unit =
    ctx.schedule(this, v, extra)

  /** Pure form of [[schedule]]. */
  def scheduled(v: T, extra: Duration = Duration.Zero): Effects =
    Effects(Vector(Effect.Schedule(this, v, extra)))

  /** Thread-safe handle for a physical action, usable outside reactions. */
  def handle(using ctx: ReactionContext): PhysicalHandle[T] = ctx.physicalHandle(this)
  override def toString: String = fqn

/** LF `watchdog w(timeout) -> effects {= handler =}`: expires `timeout` after the logical time of
  * [[start]] unless restarted or stopped. On expiry the handler runs and `w` triggers reactions. In
  * real-time mode expiry is physical time passing the expiration (the handler runs on its own
  * fiber, mutually exclusive with the owner's reactions); in fast mode expiry is the logical time
  * reaching it.
  */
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

  /** Arms the watchdog: expiration = current logical time + timeout + extra. */
  def start(extra: Duration = Duration.Zero)(using ctx: ReactionContext): Unit =
    ctx.watchdogStart(this, extra)

  /** Disarms the watchdog. */
  def stop()(using ctx: ReactionContext): Unit = ctx.watchdogStop(this)

  /** True in a reaction triggered by the expiry of this watchdog. */
  def isPresent(using ctx: ReactionContext): Boolean = ctx.watchdogPresent(this)

  /** Pure form of [[start]]. */
  def started(extra: Duration = Duration.Zero): Effects =
    Effects(Vector(Effect.WatchdogStart(this, extra)))

  /** Pure form of [[stop]]. */
  def stopped: Effects = Effects(Vector(Effect.WatchdogStop(this)))
  override def toString: String = fqn

/** A supervisor of some children of `owner` (Erlang/OTP style, but deterministic). Faults of the
  * children (and their descendants) are logical events: `faults` is a logical action, present one
  * microstep after the fault's tag with all faults of that tag in a fixed order. The strategy's
  * directive (restart, stop, ...) applies at defined tags. See [[Strategy]].
  */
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

extension (a: Action[Unit])
  def schedule()(using ctx: ReactionContext): Unit = ctx.schedule(a, (), Duration.Zero)

final class State[T] private[reactors] (
    val name: String,
    val owner: Reactor,
    val mode: Option[Mode],
    val init: () => T,
    val reset: Boolean,
    val typeName: String,
    val initSource: String
) extends Element:
  def get(using ctx: ReactionContext): T = ctx.stateGet(this)
  def apply()(using ctx: ReactionContext): T = ctx.stateGet(this)
  def set(v: T)(using ctx: ReactionContext): Unit = ctx.stateSet(this, v)
  def update(f: T => T)(using ctx: ReactionContext): Unit =
    ctx.stateSet(this, f(ctx.stateGet(this)))

  /** Pure form of [[set]]. */
  def :=(v: T): Effects = Effects(Vector(Effect.SetState(this, v)))
  override def toString: String = fqn

/** A mode of a modal reactor. */
final class Mode private[reactors] (val name: String, val owner: Reactor, val initial: Boolean)
    extends Element:
  def mode: Option[Mode] = None

  /** Effect: reset transition (LF `reset(M)`, the default). */
  val reset: ModeTransition = ModeTransition(this, history = false)

  /** Effect: history transition (LF `history(M)`). */
  val history: ModeTransition = ModeTransition(this, history = true)
  override def toString: String = fqn

final case class ModeTransition(mode: Mode, history: Boolean) extends EffectRef

enum BuiltinKind:
  case Startup, Shutdown, Reset

/** `startup`, `shutdown` or `reset` of one reactor. */
final class Builtin private[reactors] (val kind: BuiltinKind, val owner: Reactor)
    extends TriggerRef:
  def isPresent(using ctx: ReactionContext): Boolean = ctx.builtinPresent(this)
  override def toString: String = s"${owner.fqn}.${kind.toString.toLowerCase}"

/** A reaction body. */
enum Body:
  case Imperative(run: ReactionContext => Unit, code: String)
  case Pure(run: View => Effects, code: String)

  /** Declared without a body (LF reaction declaration). Does nothing. */
  case Empty

  /** Body of a mutation: a pure function from a view to a [[reactors.Mutation]]. */
  case Mutate(run: View => reactors.Mutation[Any], code: String)

  def source: String = this match
    case Imperative(_, s) => s
    case Pure(_, s)       => s
    case Empty            => ""
    case Mutate(_, s)     => s

final case class Deadline(delay: Duration, handler: Option[Body])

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
  def deadline: Option[Deadline] = dl
  private var td: Option[Body] = None

  /** LF `tardy {= handler =}`: runs instead of the body when an input is tardy. */
  def tardyHandler: Option[Body] = td

  /** LF `tardy {= handler =}`: runs instead of the body when a triggering or used input carries a
    * tardy message (it came after its federate passed its tag). An empty handler only silences the
    * error. `intendedTag(port)` gives the original tag.
    */
  inline def tardy(inline handler: ReactionContext ?=> Unit): Reaction =
    setTardy(
      Body.Imperative(c => handler(using c), SourceText.of[ReactionContext ?=> Unit](handler))
    )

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

  /** LF `deadline(d) {= handler =}`. */
  inline def deadline(d: Duration)(inline handler: ReactionContext ?=> Unit): Reaction =
    setDeadline(
      Deadline(
        d,
        Some(
          Body.Imperative(c => handler(using c), SourceText.of[ReactionContext ?=> Unit](handler))
        )
      )
    )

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

/** Builder returned by `reaction(triggers*)`. */
final class ReactionBuilder private[reactors] (
    owner: Reactor,
    triggers: Vector[TriggerRef],
    sources: Vector[SourceRef],
    effectRefs: Vector[EffectRef],
    label: Option[String]
):
  def uses(s: SourceRef*): ReactionBuilder =
    ReactionBuilder(owner, triggers, sources ++ s, effectRefs, label)
  def effects(e: EffectRef*): ReactionBuilder =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ e, label)
  def named(n: String): ReactionBuilder =
    ReactionBuilder(owner, triggers, sources, effectRefs, Some(n))

  /** Imperative body: reads and writes through the reaction context. */
  inline def apply(inline body: ReactionContext ?=> Unit): Reaction =
    register(Body.Imperative(c => body(using c), SourceText.of[ReactionContext ?=> Unit](body)))

  /** Pure body: a function from a read-only view to effects. */
  inline def pure(inline f: View => Effects): Reaction =
    register(Body.Pure(f, SourceText.of(f)))

  /** Reaction declaration without a body. */
  def declared: Reaction = register(Body.Empty)

  def register(body: Body): Reaction =
    owner.addReaction(label, triggers, sources, effectRefs, body)

/** Builder returned by `mutation(triggers*)`. */
final class MutationBuilder private[reactors] (
    owner: Reactor,
    triggers: Vector[TriggerRef],
    sources: Vector[SourceRef],
    effectRefs: Vector[EffectRef],
    label: Option[String]
):
  def uses(s: SourceRef*): MutationBuilder =
    MutationBuilder(owner, triggers, sources ++ s, effectRefs, label)
  def effects(e: EffectRef*): MutationBuilder =
    MutationBuilder(owner, triggers, sources, effectRefs ++ e, label)
  def named(n: String): MutationBuilder =
    MutationBuilder(owner, triggers, sources, effectRefs, Some(n))

  /** The body: a pure function from a read-only view to a [[Mutation]]. */
  inline def apply(inline f: View => Mutation[Any]): Reaction =
    register(Body.Mutate(f, SourceText.of(f)))

  def register(body: Body): Reaction =
    owner.addReaction(label, triggers, sources, effectRefs, body)

/** A bank of reactors: `b = new[n] R()`. */
final class Bank[R <: Reactor] private[reactors] (val name: String, val members: Vector[R]):
  def width: Int = members.size
  def apply(i: Int): R = members(i)

  /** The same port of every member, bank-major: LF `b.out`. */
  def ports[T](f: R => PortSet[T]): BankPorts[T] =
    val sets = members.map(f)
    val portName = sets.headOption match
      case Some(p: Port[T] @unchecked)      => p.name
      case Some(m: MultiPort[T] @unchecked) => m.name
      case _                                => "?"
    BankPorts(this, portName, sets.flatMap(_.channels))

/** A connection statement. Channels are paired at assembly. `allow`: warnings that this statement
  * may cause (see [[Assembly.of]]).
  */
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
enum Decl:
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

final case class ReactorError(msg: String) extends RuntimeException(msg)

/** Base class of all reactors. Declare elements in the constructor. */
abstract class Reactor:
  private var instName: String = "main"
  private var parentRef: Option[Reactor] = None
  private var parentModeRef: Option[Mode] = None
  private var bankIdx: Option[Int] = None
  private var enclaveFlag = false
  private var federateRef: Option[FederateSpec] = None
  private var maxwaitOpt: Option[Duration] = None
  private var currentMode: Option[Mode] = None
  private var sealedFlag = false
  private val declBuf = ArrayBuffer.empty[Decl]
  private var declaredDecls: Option[Vector[Decl]] = None
  private var structureLogRef: StructureLog | Null = null
  private val sources = java.util.IdentityHashMap[AnyRef, Map[String, String]]()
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
    if sealedFlag then throw ReactorError(s"$fqn is already assembled; it cannot change")

  private[reactors] def seal(): Unit =
    if !sealedFlag then declaredDecls = Some(declBuf.toVector)
    sealedFlag = true
  private[reactors] def isSealed: Boolean = sealedFlag

  /** Structural changes of the program rooted here (used on the top-level reactor). */
  private[reactors] def structureLog: StructureLog = synchronized {
    if structureLogRef == null then structureLogRef = StructureLog()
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

  protected def input[T](using n: ValName, t: TypeName[T]): Input[T] = inputNamed(n.value, t.value)
  protected def output[T](using n: ValName, t: TypeName[T]): Output[T] =
    outputNamed(n.value, t.value)
  protected def multiInput[T](width: Int)(using n: ValName, t: TypeName[T]): MultiPort[T] =
    multiportNamed(n.value, t.value, isInput = true, width, width.toString)
  protected def multiOutput[T](width: Int)(using n: ValName, t: TypeName[T]): MultiPort[T] =
    multiportNamed(n.value, t.value, isInput = false, width, width.toString)

  protected def inputNamed[T](name: String, typeName: String): Input[T] =
    val p = Input[T](name, this, typeName)
    add(Decl.PortDecl(p), p)
  protected def outputNamed[T](name: String, typeName: String): Output[T] =
    val p = Output[T](name, this, typeName)
    add(Decl.PortDecl(p), p)
  protected def multiportNamed[T](
      name: String,
      typeName: String,
      isInput: Boolean,
      width: Int,
      widthSource: String
  ): MultiPort[T] =
    val p = MultiPort[T](name, this, typeName, isInput, width, widthSource)
    add(Decl.PortDecl(p), p)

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

  /** Watchdog with a handler; `effects` are actions of this reactor the handler may schedule. */
  protected inline def watchdog(timeout: Duration, effects: EffectRef*)(
      inline handler: ReactionContext ?=> Unit
  )(using n: ValName): Watchdog =
    watchdogNamed(n.value, timeout, effects*)(handler)

  protected inline def watchdogNamed(name: String, timeout: Duration, effects: EffectRef*)(
      inline handler: ReactionContext ?=> Unit
  ): Watchdog =
    watchdogWith(
      name,
      timeout,
      effects.toVector,
      Body.Imperative(c => handler(using c), SourceText.of[ReactionContext ?=> Unit](handler))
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
      init: () => T,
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

  protected def child[R <: Reactor](r: R)(using n: ValName): R = childNamed(n.value, r)

  protected def childNamed[R <: Reactor](name: String, r: R): R =
    r.adopt(this, name, currentMode, None)
    add(Decl.ChildDecl(name, currentMode, Vector(r), bank = false), r)

  protected def bank[R <: Reactor](width: Int)(make: Int => R)(using n: ValName): Bank[R] =
    bankNamed(n.value, width)(make)

  protected def bankNamed[R <: Reactor](name: String, width: Int)(make: Int => R): Bank[R] =
    val ms = Vector.tabulate(width) { i =>
      val r = make(i)
      r.adopt(this, s"$name[$i]", currentMode, Some(i))
      r
    }
    add(Decl.ChildDecl(name, currentMode, ms, bank = true), Bank(name, ms))

  /** LF `@enclave c = new R()`: the child runs in its own enclave. */
  protected def enclave[R <: Reactor](r: R)(using n: ValName): R = enclaveNamed(n.value, r)

  /** LF `@enclave @maxwait(d) c = new R()`. */
  protected def enclave[R <: Reactor](r: R, maxwait: Duration)(using n: ValName): R =
    enclaveNamed(n.value, r, Some(maxwait))

  protected def enclaveNamed[R <: Reactor](
      name: String,
      r: R,
      maxwait: Option[Duration] = None
  ): R =
    r.enclaveFlag = true
    r.maxwaitOpt = maxwait
    childNamed(name, r)

  /** LF `@enclave b = new[n] R()`: every member is an enclave. */
  protected def enclaveBankNamed[R <: Reactor](
      name: String,
      width: Int,
      maxwait: Option[Duration] = None
  )(make: Int => R): Bank[R] =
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

  /** LF `from -> to`. `allow`: the warnings this connection may cause, for example
    * `Set(Warning.WidthMismatch)` (LF `@allow("width-mismatch")`); others fail assembly.
    */
  protected def connect(
      from: PortSet[?],
      to: PortSet[?],
      allow: Set[Warning] = Set.empty
  ): Connection =
    connectAll(Vector(from), Vector(to), iterated = false, None, physical = false, allow)

  /** LF `from -> to after d`. */
  protected def connect(from: PortSet[?], to: PortSet[?], after: Duration): Connection =
    connectAll(Vector(from), Vector(to), iterated = false, Some(after), physical = false)

  /** LF `@allow(...) from -> to after d`. */
  protected def connect(
      from: PortSet[?],
      to: PortSet[?],
      after: Duration,
      allow: Set[Warning]
  ): Connection =
    connectAll(Vector(from), Vector(to), iterated = false, Some(after), physical = false, allow)

  /** LF `from ~> to`: the tag comes from physical time at delivery. */
  protected def connectPhysical(
      from: PortSet[?],
      to: PortSet[?],
      allow: Set[Warning] = Set.empty
  ): Connection =
    connectAll(Vector(from), Vector(to), iterated = false, None, physical = true, allow)

  /** LF `(from)+ -> to`: repeat the left side to fill the right side. */
  protected def broadcast(
      from: PortSet[?],
      to: PortSet[?],
      allow: Set[Warning] = Set.empty
  ): Connection =
    connectAll(Vector(from), Vector(to), iterated = true, None, physical = false, allow)

  protected def connectAll(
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

  // Reactions

  protected def reaction(triggers: TriggerRef*): ReactionBuilder =
    ReactionBuilder(this, triggers.toVector, Vector.empty, Vector.empty, None)

  /** LF `mutation(triggers)`: a reaction that may create, delete, connect and disconnect. */
  protected def mutation(triggers: TriggerRef*): MutationBuilder =
    MutationBuilder(this, triggers.toVector, Vector.empty, Vector.empty, None)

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
object ShowValue:
  def apply(v: Any): String = v match
    case s: String => "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    case d: Long   => d.toString
    case other     => String.valueOf(other)
