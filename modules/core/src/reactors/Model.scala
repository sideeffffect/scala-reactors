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
    * ([[reactors.cap.Mut.supervise]], OTP `start_child`), in that order. Deleted children stay here; the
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

  protected def inputNamed[T](name: String, typeName: String): In[T] =
    val p = Input[T](name, this, typeName)
    add(Decl.PortDecl(p), p.asInstanceOf[In[T]])
  protected def outputNamed[T](name: String, typeName: String): Out[T] =
    val p = Output[T](name, this, typeName)
    add(Decl.PortDecl(p), p.asInstanceOf[Out[T]])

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

  protected def timerNamed(name: String, offset: Duration, period: Option[Duration]): Timer =
    val t = Timer(name, this, currentMode, offset, period)
    add(Decl.TimerDecl(t), t)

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

  protected def watchdogWith(
      name: String,
      timeout: Duration,
      effects: Vector[EffectRef],
      handler: Body
  ): Watchdog =
    val w = Watchdog(name, this, currentMode, timeout, effects, handler)
    add(Decl.WatchdogDecl(w), w)

  // Supervision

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

  protected def stateNamed[T](
      name: String,
      init: () -> T,
      reset: Boolean,
      typeName: String,
      initSource: String
  ): State[T] =
    val s = State[T](name, this, currentMode, init, reset, typeName, initSource)
    add(Decl.StateDecl(s), s)

  protected def paramNamed[T](name: String, typeName: String, value: T, defaultSource: String): T =
    add(Decl.ParamDecl(name, typeName, defaultSource, value), value)

  // Hierarchy

  protected def childNamed[R <: Reactor](name: String, r: R): R { type Enclosing = Reactor.this.type } =
    r.adopt(this, name, currentMode, None)
    add(Decl.ChildDecl(name, currentMode, Vector(r), bank = false), r)
      .asInstanceOf[R { type Enclosing = Reactor.this.type }]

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
