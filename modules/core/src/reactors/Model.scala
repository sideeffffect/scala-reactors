package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import caps.unsafe.unsafeAssumePure

// Reference kinds used in reaction signatures. Elements are capabilities: a pure body may use only
// the elements in its capture set (see [[ReactionBuilder]]).

/** Can appear in the trigger list of a reaction. */
sealed trait TriggerRef extends caps.SharedCapability

/** Can appear in the `uses` (sources) list of a reaction. */
sealed trait SourceRef extends caps.SharedCapability

/** Can appear in the effects list of a reaction. */
sealed trait EffectRef extends caps.SharedCapability

/** Descriptions (reactions, connections, effects, children) name elements by identity; they do not
  * use them. They keep a pure view, which only the trusted kernel reads.
  */
private[reactors] object Untracked:
  def apply[A](a: A^): A^{} = a.unsafeAssumePure
  def all[A](as: Vector[A^]): Vector[A^{}] = as.asInstanceOf[Vector[A^{}]]
  def opt[A](a: Option[A^]): Option[A^{}] = a.asInstanceOf[Option[A^{}]]

/** Elements made from data (a timer per spec, a port per index). A vector of new capabilities does
  * not type (S2-9), so these are pure views: a body may name them, untracked by the compiler.
  */
@caps.assumeSafe
object Elements:
  def map[X, A](xs: Vector[X])(make: X => A^{caps.fresh}): Vector[A^{}] =
    xs.map(x => Untracked(make(x)))
  def tabulate[A](n: Int)(make: Int => A^{caps.fresh}): Vector[A^{}] =
    Vector.tabulate(n)(i => Untracked(make(i)))

/** A named element of a reactor definition. An element is a plain value: it has no owner and no
  * path. A reactor lists its elements in its members ([[Reactor.inputs]], [[Reactor.timers]], ...);
  * elaboration ([[Elaborate]]) maps each element to the instance that lists it. Identity is the
  * object: one element belongs to one reactor.
  */
sealed trait Element:
  def name: String

/** One or more port channels, in connection order. */
sealed trait PortSet[T] extends TriggerRef with SourceRef with EffectRef:
  def channels: Vector[Port[T]^{this}]
  def width: Int = channels.size

  /** LF `this -> to`: a connection value (list it in [[Reactor.connections]]). */
  def ~>(to: PortSet[?]^): Connection = Connection(Vector(Untracked(this)), Vector(Untracked(to)))

/** A declared port, single or multi: what [[Reactor.inputs]] and [[Reactor.outputs]] list. */
sealed trait PortDecl[T] extends PortSet[T] with Element:
  def isInput: Boolean
  def typeName: String

/** A single port channel. */
sealed abstract class Port[T](
    val name: String,
    val typeName: String,
    val multiport: Option[(MultiPort[T]^{}, Int)]
) extends PortDecl[T]:
  def channels: Vector[Port[T]^{this}] = Vector(this)

  /** Effect: the port is present with value `v` at the current tag. */
  def :=(v: T): Effects^{this} = Effects(Vector(Effect.SetPort(Untracked(this), v)))

  override def toString: String = name

final class Input[T] private[reactors] (
    name: String,
    typeName: String,
    multiport: Option[(MultiPort[T]^{}, Int)] = None
) extends Port[T](name, typeName, multiport):
  def isInput = true

@caps.assumeSafe
object Input:
  /** `val in = Input[Int]`: the name comes from the `val`. */
  def apply[T](using n: ValName, t: TypeName[T]): Input[T] = new Input[T](n.value, t.value)
  def named[T](name: String, typeName: String): Input[T] = new Input[T](name, typeName)

final class Output[T] private[reactors] (
    name: String,
    typeName: String,
    multiport: Option[(MultiPort[T]^{}, Int)] = None
) extends Port[T](name, typeName, multiport):
  def isInput = false

@caps.assumeSafe
object Output:
  /** `val out = Output[Int]`: the name comes from the `val`. */
  def apply[T](using n: ValName, t: TypeName[T]): Output[T] = new Output[T](n.value, t.value)
  def named[T](name: String, typeName: String): Output[T] = new Output[T](name, typeName)

/** A multiport: LF `input[4] in: T`. */
final class MultiPort[T] private[reactors] (
    val name: String,
    val typeName: String,
    val isInput: Boolean,
    w: Int,
    val widthSource: String
) extends PortDecl[T]:
  lazy val channels: Vector[Port[T]^{this}] = Vector.tabulate(w) { i =>
    val owner = Some(Untracked(this) -> i)
    if isInput then Untracked(new Input[T](s"$name[$i]", typeName, owner))
    else Untracked(new Output[T](s"$name[$i]", typeName, owner))
  }

  /** Channel `i`: a capability derived from this multiport. */
  def apply(i: Int): Port[T]^{this} = channels(i)
  override def toString: String = name

@caps.assumeSafe
object MultiPort:
  /** `val in = MultiPort.input[Int](4)`. */
  def input[T](width: Int)(using n: ValName, t: TypeName[T]): MultiPort[T] =
    MultiPort[T](n.value, t.value, isInput = true, width, width.toString)

  /** `val out = MultiPort.output[Int](4)`. */
  def output[T](width: Int)(using n: ValName, t: TypeName[T]): MultiPort[T] =
    MultiPort[T](n.value, t.value, isInput = false, width, width.toString)

  /** `widthSource`: LF source of the width (a parameter reference), for LF export. */
  def named[T](
      name: String,
      typeName: String,
      isInput: Boolean,
      width: Int,
      widthSource: String
  ): MultiPort[T] = MultiPort[T](name, typeName, isInput, width, widthSource)

/** The same port selected in every member of a bank: `b.out` in LF. */
final class BankPorts[T] private[reactors] (
    val bank: Bank[?],
    val portName: String,
    val channels: Vector[Port[T]^{}]
) extends PortSet[T]:
  override def toString: String = s"${bank.name}.$portName"

/** LF `interleaved(b.out)`: port-major order of a bank port set. */
final class Interleaved[T] private[reactors] (val inner: BankPorts[T]^{}) extends PortSet[T]:
  val channels: Vector[Port[T]^{}] =
    val n = inner.bank.width
    val perMember = if n == 0 then 0 else inner.channels.size / n
    Vector.tabulate(perMember, n)((p, b) => inner.channels(b * perMember + p)).flatten

@caps.assumeSafe
object Interleaved:
  def of[T](ps: BankPorts[T]^): Interleaved[T] = Interleaved(Untracked(ps))

/** LF `timer t(offset, period)`. `lfSources`: LF source of fields that are expressions (for LF
  * export), for example `Map("period" -> "p")`.
  */
final class Timer private[reactors] (
    val name: String,
    val offset: Duration,
    val period: Option[Duration],
    val mode: Option[Mode[?]^{}],
    val lfSources: Map[String, String]
) extends Element
    with TriggerRef:
  override def toString: String = name

@caps.assumeSafe
object Timer:
  /** `val t = Timer(offset, period)`; `period` zero: fires once. */
  def apply(
      offset: Duration = Duration.Zero,
      period: Duration = Duration.Zero,
      mode: Option[Mode[?]^] = None,
      lfSources: Map[String, String] = Map.empty
  )(using n: ValName): Timer =
    new Timer(n.value, offset, Option.when(!period.isZero)(period), Untracked.opt(mode), lfSources)

  def named(
      name: String,
      offset: Duration,
      period: Option[Duration],
      mode: Option[Mode[?]^] = None,
      lfSources: Map[String, String] = Map.empty
  ): Timer = new Timer(name, offset, period, Untracked.opt(mode), lfSources)

/** Spacing policy of an action with a `min_spacing`. */
// Companion: the enum cases live here.
@caps.assumeSafe
object Policy

@caps.assumeSafe
enum Policy:
  case Defer, Drop, Replace, Update

/** A logical or physical action. A physical action may name its [[Source]]: the engine starts it
  * with the reactor and stops it at the end of the run.
  */
final class Action[T] private[reactors] (
    val name: String,
    val physical: Boolean,
    val minDelay: Duration,
    val minSpacing: Option[Duration],
    val policy: Policy,
    val typeName: String,
    val mode: Option[Mode[?]^{}],
    val source: Option[Source[T]],
    val lfSources: Map[String, String]
) extends Element
    with TriggerRef
    with EffectRef:

  /** Effect: schedules the action at `min_delay + extra` after the current tag (a physical action:
    * after the physical time of the reaction).
    */
  def scheduled(v: T, extra: Duration = Duration.Zero): Effects^{this} =
    Effects(Vector(Effect.Schedule(Untracked(this), v, extra)))
  override def toString: String = name

/** `val a = LogicalAction[Int](minDelay = 10.ms)`. */
@caps.assumeSafe
object LogicalAction:
  def apply[T](
      minDelay: Duration = Duration.Zero,
      minSpacing: Option[Duration] = None,
      policy: Policy = Policy.Defer,
      mode: Option[Mode[?]^] = None,
      lfSources: Map[String, String] = Map.empty
  )(using n: ValName, t: TypeName[T]): Action[T] =
    val m = Untracked.opt(mode)
    new Action[T](n.value, false, minDelay, minSpacing, policy, t.value, m, None, lfSources)

/** `val keys = PhysicalAction[Char](source = Some(Source.callback(...)))`. */
@caps.assumeSafe
object PhysicalAction:
  def apply[T](
      minDelay: Duration = Duration.Zero,
      minSpacing: Option[Duration] = None,
      policy: Policy = Policy.Defer,
      mode: Option[Mode[?]^] = None,
      source: Option[Source[T]] = None,
      lfSources: Map[String, String] = Map.empty
  )(using n: ValName, t: TypeName[T]): Action[T] =
    val m = Untracked.opt(mode)
    new Action[T](n.value, true, minDelay, minSpacing, policy, t.value, m, source, lfSources)

@caps.assumeSafe
object Action:
  def named[T](
      name: String,
      physical: Boolean,
      minDelay: Duration,
      minSpacing: Option[Duration],
      policy: Policy,
      typeName: String,
      mode: Option[Mode[?]^] = None,
      source: Option[Source[T]] = None,
      lfSources: Map[String, String] = Map.empty
  ): Action[T] =
    val m = Untracked.opt(mode)
    new Action[T](name, physical, minDelay, minSpacing, policy, typeName, m, source, lfSources)

/** LF `watchdog w(timeout) -> effects {= handler =}`: expires `timeout` after the logical time of
  * its start (effect [[started]]) unless restarted or stopped. On expiry the handler runs and `w`
  * triggers reactions. The handler is pure: from the reactor's state and a [[View]] to a new state
  * and effects; it may schedule the actions in `effects` and request a stop. In real-time mode
  * expiry is physical time passing the expiration (the handler runs on its own thread, mutually
  * exclusive with the owner's reactions); in fast mode expiry is the logical time reaching it.
  */
final class Watchdog private[reactors] (
    val name: String,
    val timeout: Duration,
    val effects: Vector[EffectRef^{}],
    val mode: Option[Mode[?]^{}],
    private[reactors] val expiryHandler: Option[Body[Any]]
) extends Element
    with TriggerRef
    with EffectRef:

  /** Effect: arms the watchdog; expiration = current logical time + timeout + extra. */
  def started(extra: Duration = Duration.Zero): Effects^{this} =
    Effects(Vector(Effect.WatchdogStart(Untracked(this), extra)))

  /** Effect: disarms the watchdog. */
  def stopped: Effects^{this} = Effects(Vector(Effect.WatchdogStop(Untracked(this))))

  /** A copy with this expiry handler. Old API, not capture-checked; removed when all modules use
    * [[handler]].
    */
  inline def onExpiry[S](inline h: (S, View) -> (S, Effects)): Watchdog =
    withHandler(Body.Pure[S](h, SourceText.of(h)))

  /** Typed handler: `Watchdog(5.ms).handler[S].effects(a) { (s, v) => (s, a.scheduled(1)) }` gives
    * a copy whose handler may use only `uses` and `effects` and return only `effects`.
    */
  def handler[S]: WatchdogHandler[S, {}, {}] =
    WatchdogHandler(Untracked(this), Vector.empty, Vector.empty)

  def withHandler[S](b: Body[S]): Watchdog =
    new Watchdog(name, timeout, effects, mode, Some(b.asInstanceOf[Body[Any]]))

  private[reactors] def withHandler[S](b: Body[S], effects: Vector[EffectRef^{}]): Watchdog =
    new Watchdog(name, timeout, effects, mode, Some(b.asInstanceOf[Body[Any]]))

  /** Source of the handler, for LF export. */
  def handlerSource: Option[String] = expiryHandler.map(_.source)
  override def toString: String = name

@caps.assumeSafe
object Watchdog:
  /** `val wd = Watchdog(25.ms)`; add a handler with [[Watchdog.onExpiry]]. */
  def apply(
      timeout: Duration,
      effects: Vector[EffectRef^{}] = Vector.empty[EffectRef^{}],
      mode: Option[Mode[?]^] = None
  )(using n: ValName): Watchdog =
    new Watchdog(n.value, timeout, effects, Untracked.opt(mode), None)

  def named(
      name: String,
      timeout: Duration,
      effects: Vector[EffectRef^{}] = Vector.empty[EffectRef^{}],
      mode: Option[Mode[?]^] = None
  ): Watchdog = new Watchdog(name, timeout, effects, Untracked.opt(mode), None)

/** A supervisor of some children of its reactor (Erlang/OTP style, but deterministic). Faults of
  * the children (and their descendants) are logical events: `faults` is a logical action, present
  * one microstep after the fault's tag with all faults of that tag in a fixed order. The strategy's
  * directive (restart, stop, ...) applies at defined tags. See [[Strategy]].
  */
final class Supervisor private[reactors] (
    val name: String,
    val children: Vector[Reactor^{}],
    val strategy: Strategy,
    val mode: Option[Mode[?]^{}]
) extends Element
    with caps.SharedCapability:
  val faults: Action[Vector[Fault]] =
    new Action[Vector[Fault]](
      name,
      false,
      Duration.Zero,
      None,
      Policy.Defer,
      "Vector[Fault]",
      mode,
      None,
      Map.empty
    )
  override def toString: String = name

@caps.assumeSafe
object Supervisor:
  /** `val sup = Supervisor(strategy, a, b)`: supervises children `a` and `b` (all members of a
    * bank) of the same reactor.
    */
  def apply(strategy: Strategy, children: Child[?]*)(using n: ValName): Supervisor =
    new Supervisor(n.value, children.toVector.flatMap(Child.membersOf), strategy, None)

  /** With the default strategy. */
  def apply(children: Child[?]*)(using n: ValName): Supervisor =
    new Supervisor(n.value, children.toVector.flatMap(Child.membersOf), Strategy(), None)

  def named(
      name: String,
      children: Vector[Reactor],
      strategy: Strategy,
      mode: Option[Mode[?]^] = None
  ): Supervisor = new Supervisor(name, Untracked.all(children), strategy, Untracked.opt(mode))

/** A mode of a modal reactor. `onReset`: the state change of a reset entry (LF `reset state` of the
  * mode); history entries keep the state.
  */
final class Mode[S] private[reactors] (
    val name: String,
    val initial: Boolean,
    val onReset: S -> S
) extends Element
    with caps.SharedCapability:

  /** Effect reference and transition: reset entry (LF `reset(M)`, the default). */
  val reset: ModeTransition = ModeTransition(this, history = false)

  /** Effect reference and transition: history entry (LF `history(M)`). */
  val history: ModeTransition = ModeTransition(this, history = true)

  override def toString: String = name

@caps.assumeSafe
object Mode:
  /** `val on = Mode[S](initial = true, onReset = _.withCount(0))`. */
  def apply[S](initial: Boolean = false, onReset: S -> S = (s: S) => s)(using
      n: ValName
  ): Mode[S] = new Mode[S](n.value, initial, onReset)

  def named[S](name: String, initial: Boolean, onReset: S -> S = (s: S) => s): Mode[S] =
    new Mode[S](name, initial, onReset)

/** A mode transition: declare it among a reaction's effects, return [[effect]] from the body. */
final case class ModeTransition(mode: Mode[?], history: Boolean) extends EffectRef:
  def effect: Effects^{this} = Effects.mode(this)

// Companion: the enum cases live here.
@caps.assumeSafe
object BuiltinKind

@caps.assumeSafe
enum BuiltinKind:
  case Startup, Shutdown, Reset

/** `startup`, `shutdown` or `reset` of one reactor definition ([[Reactor.startup]], ...). */
final class Builtin private[reactors] (val kind: BuiltinKind) extends TriggerRef:
  override def toString: String = kind.toString.toLowerCase

/** A reaction body: pure functions of the reactor's state and a read-only [[View]]. */
// Companion: the enum cases live here.
@caps.assumeSafe
object Body

@caps.assumeSafe
enum Body[S]:
  /** Returns the new state and the effects. */
  case Pure(run: (S, View) -> (S, Effects), code: String)

  /** Declared without a body (LF reaction declaration). Does nothing. */
  case Empty()

  /** Body of a mutation: returns the new state and a [[reactors.Mutation]]. */
  case Mutate(run: (S, View) -> (S, reactors.Mutation[Any]), code: String)

  def source: String = this match
    case Pure(_, s)   => s
    case Empty()      => ""
    case Mutate(_, s) => s

/** LF `deadline(delay)`. `handler`: runs instead of the body when the deadline is missed; `fault`:
  * a miss is a [[Fault.DeadlineMissed]] for the supervisor (the body does not run).
  */
final case class Deadline[S](delay: Duration, handler: Option[Body[S]], fault: Boolean = false)

/** A reaction: triggers, sources, effects and a pure body. Priority among the reactions of a
  * reactor is the order of [[Reactor.reactions]]. The methods that set options return a new value.
  */
final class Reaction[S] private[reactors] (
    val triggers: Vector[TriggerRef^{}],
    val sources: Vector[SourceRef^{}],
    val effects: Vector[EffectRef^{}],
    val label: Option[String],
    val mode: Option[Mode[?]^{}],
    val body: Body[S],
    val deadline: Option[Deadline[S]],
    val tardyHandler: Option[Body[S]],
    val lfSources: Map[String, String],
    val footprint: Option[Footprint] = None,
    val throws: Vector[String] = Vector.empty
):
  private def copy(
      deadline: Option[Deadline[S]] = deadline,
      tardyHandler: Option[Body[S]] = tardyHandler,
      lfSources: Map[String, String] = lfSources,
      label: Option[String] = label
  ): Reaction[S] =
    new Reaction(
      triggers,
      sources,
      effects,
      label,
      mode,
      body,
      deadline,
      tardyHandler,
      lfSources,
      footprint,
      throws
    )

  /** LF `deadline(d) {= handler =}`. */
  inline def deadline(d: Duration)(inline handler: (S, View) -> (S, Effects)): Reaction[S] =
    withDeadline(Deadline(d, Some(Body.Pure[S](handler, SourceText.of(handler)))))

  /** LF `deadline(d)` without a handler: a scheduling hint only. */
  def deadlineHint(d: Duration): Reaction[S] = withDeadline(Deadline(d, None))

  /** LF `deadline(d)` whose violation is a [[Fault.DeadlineMissed]] for the supervisor of this
    * reactor: the body does not run and the reaction has no effects.
    */
  def deadlineFault(d: Duration): Reaction[S] = withDeadline(Deadline(d, None, fault = true))

  def withDeadline(d: Deadline[S]): Reaction[S] = copy(deadline = Some(d))

  /** True if a deadline violation is reported to the supervisor (see [[deadlineFault]]). */
  def deadlineIsFault: Boolean = deadline.exists(_.fault)

  /** LF `tardy {= handler =}`: runs instead of the body when a triggering or used input carries a
    * tardy message (it came after its federate passed its tag). An empty handler only silences the
    * error. `View.intendedTag(port)` gives the original tag.
    */
  inline def tardy(inline handler: (S, View) -> (S, Effects)): Reaction[S] =
    withTardy(Body.Pure[S](handler, SourceText.of(handler)))

  def withTardy(b: Body[S]): Reaction[S] = copy(tardyHandler = Some(b))

  /** A copy with label `n` (LF reaction name). */
  def named(n: String): Reaction[S] = copy(label = Some(n))

  /** Records the LF source of a field, for LF export. */
  def withLfSource(field: String, source: String): Reaction[S] =
    copy(lfSources = lfSources + (field -> source))

  /** True for a mutation: it may change the structure and runs before the other reactions of its
    * reactor and before all reactions of the reactors it contains.
    */
  def isMutation: Boolean = body match
    case Body.Mutate(_, _) => true
    case _                 => false

  override def toString: String = label.getOrElse("reaction")

@caps.assumeSafe
object Reaction:
  /** Typed builder: `Reaction[S].on(in).effects(out) { (s, v) => (s, out := v.get(in)) }`. The body
    * may use only the declared elements and return effects only on the declared effects; see
    * [[ReactionBuilder]].
    */
  def apply[S]: ReactionBuilder[S, S, {}, {}] = ReactionBuilder.start[S]

  // Old API below (`apply` with arguments, `mutation`): bodies are not capture-checked. Removed when
  // all modules use the builder.

  /** `Reaction(on = Vector(in), effects = Vector(out)) { (s, v) => (s, out := v.get(in)) }`. */
  inline def apply[S](
      on: Vector[TriggerRef] = Vector.empty,
      uses: Vector[SourceRef] = Vector.empty,
      effects: Vector[EffectRef] = Vector.empty,
      label: Option[String] = None,
      mode: Option[Mode[?]^] = None
  )(inline body: (S, View) -> (S, Effects)): Reaction[S] =
    of(on, uses, effects, label, mode, Body.Pure[S](body, SourceText.of(body)))

  /** LF `mutation(triggers)`: a reaction that may create, delete, connect and disconnect. */
  inline def mutation[S](
      on: Vector[TriggerRef] = Vector.empty,
      uses: Vector[SourceRef] = Vector.empty,
      effects: Vector[EffectRef] = Vector.empty,
      label: Option[String] = None,
      mode: Option[Mode[?]^] = None
  )(inline body: (S, View) -> (S, Mutation[Any])): Reaction[S] =
    of(on, uses, effects, label, mode, Body.Mutate[S](body, SourceText.of(body)))

  /** A reaction declaration without a body (LF). */
  def declared[S](
      on: Vector[TriggerRef] = Vector.empty,
      uses: Vector[SourceRef] = Vector.empty,
      effects: Vector[EffectRef] = Vector.empty,
      label: Option[String] = None,
      mode: Option[Mode[?]^] = None
  ): Reaction[S] = of(on, uses, effects, label, mode, Body.Empty())

  /** From all parts (generated code and tools). */
  def of[S](
      on: Vector[TriggerRef],
      uses: Vector[SourceRef],
      effects: Vector[EffectRef],
      label: Option[String],
      mode: Option[Mode[?]^],
      body: Body[S]
  ): Reaction[S] = new Reaction[S](
    Untracked.all(on),
    Untracked.all(uses),
    Untracked.all(effects),
    label,
    Untracked.opt(mode),
    body,
    None,
    None,
    Map.empty
  )

/** A child declaration of a reactor: one instance ([[Child.One]], `val x = Child(X())`), a bank
  * ([[Bank]]) or a federate ([[Federate]]). List it in [[Reactor.children]].
  */
sealed trait Child[+R <: Reactor]:
  def name: String
  def members: Vector[R^{}]
  def mode: Option[Mode[?]^{}]
  def enclave: Boolean
  def maxwait: Option[Duration]

  /** Instance name of member `i`. */
  def memberName(i: Int): String

  /** Bank index of member `i`, for a bank. */
  def bankIndex(i: Int): Option[Int]

  /** Placement of a federate. */
  def federateSpec: Option[FederateSpec] = None

@caps.assumeSafe
object Child:
  // Pure views; the bound `R` of `Child[?]` has its own root.
  private[reactors] def membersOf(c: Child[?]): Vector[Reactor^{}] =
    c.members.asInstanceOf[Vector[Reactor^{}]]

  /** `val x = Child(X())`. `enclave`: LF `@enclave`; `maxwait`: LF `@maxwait(d)` of an enclave. */
  def apply[R <: Reactor](
      reactor: R^,
      enclave: Boolean = false,
      maxwait: Option[Duration] = None,
      mode: Option[Mode[?]^] = None
  )(using n: ValName): One[R] = named(n.value, reactor, enclave, maxwait, mode)

  def named[R <: Reactor](
      name: String,
      reactor: R^,
      enclave: Boolean = false,
      maxwait: Option[Duration] = None,
      mode: Option[Mode[?]^] = None
  ): One[R] = One(name, reactor.asInstanceOf[Reactor^{}], enclave, maxwait, Untracked.opt(mode))

  /** One child instance. `x(_.in)` selects a port (or any member) of the child. A typed body that
    * uses a port of a child names it through a field that holds the child reactor (`w.out` for
    * `val w: W = W()` and `Child.named("w", w)`): a selected port is not a capability path.
    */
  final class One[+R <: Reactor] private[reactors] (
      val name: String,
      r: Reactor^{},
      val enclave: Boolean,
      val maxwait: Option[Duration],
      val mode: Option[Mode[?]^{}]
  ) extends Child[R]:
    // Not a field of type `R`: it would refine `One[R]` and break `Vector(child)` under capture
    // checking ("boxed" capture sets of the type argument).
    def reactor: R^{} = r.asInstanceOf[R^{}]
    def members: Vector[R^{}] = Vector(reactor)
    def apply[P](select: R => P): P = select(reactor)
    def memberName(i: Int): String = name
    def bankIndex(i: Int): Option[Int] = None
    override def toString: String = name

/** A bank of reactors: LF `b = new[n] R()`. */
final class Bank[+R <: Reactor] private[reactors] (
    val name: String,
    val members: Vector[R^{}],
    val enclave: Boolean,
    val maxwait: Option[Duration],
    val mode: Option[Mode[?]^{}]
) extends Child[R]:
  def width: Int = members.size
  def apply(i: Int): R^{} = members(i)
  def memberName(i: Int): String = s"$name[$i]"
  def bankIndex(i: Int): Option[Int] = Some(i)

  override def toString: String = name

@caps.assumeSafe
object Bank:
  // Extensions, not members: with a member, the selector of a field of type `Bank[R]` does not
  // type-check in capture-checked code (`R` there carries the field's own root capability).
  extension [R <: Reactor](b: Bank[R])
    /** The same port of every member, bank-major: LF `b.out`. The selector returns a port of its
      * argument.
      */
    def ports[T](f: (r: R^) -> PortSet[T]^{r}): BankPorts[T] =
      // Members are pure views (`R^{}`); the selector takes `R^`.
      val sets = Untracked.all(b.members.asInstanceOf[Vector[R^]]).map(m => Untracked(f(m)))
      val portName = sets.headOption match
        case Some(p: Port[T] @unchecked)      => p.name
        case Some(m: MultiPort[T] @unchecked) => m.name
        case _                                => "?"
      BankPorts(b, portName, sets.flatMap(s => Untracked.all(s.channels)))

    /** The members as pure views. In capture-checked code, `members` of a field of type `Bank[R]`
      * has the field's root capability in `R`; this extension does not.
      */
    def views: Vector[R^{}] = Untracked.all(b.members.asInstanceOf[Vector[R^]])

  /** `val b = Bank(4)(i => Worker(i))`. `enclave`: every member is an enclave. */
  def apply[R <: Reactor](
      width: Int,
      enclave: Boolean = false,
      maxwait: Option[Duration] = None,
      mode: Option[Mode[?]^] = None
  )(make: Int => R^{caps.fresh})(using n: ValName): Bank[R] =
    named(n.value, width, enclave, maxwait, mode)(make)

  def named[R <: Reactor](
      name: String,
      width: Int,
      enclave: Boolean = false,
      maxwait: Option[Duration] = None,
      mode: Option[Mode[?]^] = None
  )(make: Int => R^{caps.fresh}): Bank[R] =
    val ms = Vector.tabulate(width)(i => Untracked(make(i)))
    new Bank(name, ms, enclave, maxwait, Untracked.opt(mode))

/** A federate: a child of a [[Federation]] that runs in its own program at its host. Its ports are
  * reachable only through [[out]] and [[in]], which [[Federation.link]] requires.
  */
final class Federate[+R <: Reactor] private[reactors] (
    val name: String,
    r: Reactor^{},
    val spec: FederateSpec
) extends Child[R]:
  // Not a field of type `R`: see `Child.One`.
  def reactor: R^{} = r.asInstanceOf[R^{}]
  def members: Vector[R^{}] = Vector(reactor)
  def mode: Option[Mode[?]^{}] = None
  def enclave: Boolean = true
  def maxwait: Option[Duration] = None
  def memberName(i: Int): String = name
  def bankIndex(i: Int): Option[Int] = None
  override def federateSpec: Option[FederateSpec] = Some(spec)
  /** Capture-checked code: a port of the federate's reactor, named through a field that holds the
    * reactor (`src.port(source.out)` for `val source: Src = Src()` and `Federate(source)`).
    */
  def port[T](p: Output[T]^): Federate.Out[T] = Federate.Out(Untracked(p))
  def port[T](p: Input[T]^): Federate.In[T] = Federate.In(Untracked(p))
  override def toString: String = s"federate $name at ${spec.host}"

@caps.assumeSafe
object Federate:
  // Extensions, as `Bank.ports`.
  extension [R <: Reactor](f: Federate[R])
    def out[T](select: (r: R^) -> Output[T]^{r}): Federate.Out[T] =
      Federate.Out(Untracked(select(f.reactor)))
    def in[T](select: (r: R^) -> Input[T]^{r}): Federate.In[T] =
      Federate.In(Untracked(select(f.reactor)))

  /** LF `@maxwait(d) name = new R() at host`. No maxwait: wait forever (reactor-c PR #583).
    * `onUnhandledFault`: see [[OnUnhandledFault]] (LF: `@on_unhandled_fault("fail_federate")`).
    */
  def apply[R <: Reactor](
      reactor: R^,
      at: Host = Host.local,
      maxwait: Option[Duration] = None,
      onUnhandledFault: OnUnhandledFault = OnUnhandledFault.StopFederation
  )(using n: ValName): Federate[R] = named(n.value, reactor, at, maxwait, onUnhandledFault)

  def named[R <: Reactor](
      name: String,
      reactor: R^,
      at: Host,
      maxwait: Option[Duration],
      onUnhandledFault: OnUnhandledFault = OnUnhandledFault.StopFederation
  ): Federate[R] =
    new Federate(name, reactor.asInstanceOf[Reactor^{}], FederateSpec(at, maxwait, onUnhandledFault))

  /** An output port of a federate, as seen from the federation. */
  final class Out[T] private[reactors] (val port: Output[T]^{})

  /** An input port of a federate, as seen from the federation. */
  final class In[T] private[reactors] (val port: Input[T]^{})

@caps.assumeSafe
object Connection:
  /** LF `a, b -> c, d`: several port sets on each side (`a ~> c` for one on each side). */
  def of[C^](left: (PortSet[?]^{C})*)(right: (PortSet[?]^{C})*): Connection =
    // Pure views, as `~>`.
    Connection(
      left.toVector.asInstanceOf[Vector[PortSet[?]^{}]],
      right.toVector.asInstanceOf[Vector[PortSet[?]^{}]]
    )

/** A connection statement: LF `left -> right`. Channels are paired at assembly. `delay`: LF `after
  * d`; `physical`: LF `~>`; `iterated`: LF `(left)+ -> right`; `allow`: warnings this statement may
  * cause (see [[Assembly.of]]); `link`: a connection between federates. The methods return copies.
  */
final case class Connection(
    left: Vector[PortSet[?]^{}],
    right: Vector[PortSet[?]^{}],
    delay: Option[Duration] = None,
    physical: Boolean = false,
    iterated: Boolean = false,
    allow: Set[Warning] = Set.empty,
    mode: Option[Mode[?]^{}] = None,
    link: Option[LinkSpec] = None,
    lfSources: Map[String, String] = Map.empty
):
  /** LF `-> ... after d`. */
  def after(d: Duration): Connection = copy(delay = Some(d))

  /** LF `~>`: the tag comes from physical time at delivery. */
  def asPhysical: Connection = copy(physical = true)

  /** LF `(left)+ -> right`: repeat the left side to fill the right side. */
  def asBroadcast: Connection = copy(iterated = true)

  /** LF `@allow(...)`: these warnings do not fail assembly. */
  def allowing(ws: Warning*): Connection = copy(allow = allow ++ ws)

  /** The connection belongs to mode `m` of its reactor. */
  def within(m: Mode[?]^): Connection = copy(mode = Some(Untracked(m)))

  /** Records the LF source of a field (for example `delay`), for LF export. */
  def withLfSource(field: String, source: String): Connection =
    copy(lfSources = lfSources + (field -> source))

/** Target code and parameters kept only for LF export. */
// Companion: the enum cases live here.
@caps.assumeSafe
object LfExtra:
  // Factories for capture-checked code (generated LF): they keep pure views of the elements.

  /** [[Source]] of an element (a child, a bank, a watchdog). */
  def source(element: AnyRef^, field: String, source: String): LfExtra =
    Source(Untracked(element), field, source)

  /** [[Method]] in `mode`, if any. */
  def method(
      mode: Option[Mode[?]^],
      name: String,
      args: Vector[(String, String)],
      returnType: Option[String],
      body: String,
      const: Boolean
  ): LfExtra = Method(Untracked.opt(mode), name, args, returnType, body, const)

  /** [[State]] in `mode`, if any. */
  def state(
      mode: Option[Mode[?]^],
      name: String,
      typeName: String,
      initSource: String,
      reset: Boolean
  ): LfExtra = State(Untracked.opt(mode), name, typeName, initSource, reset)

@caps.assumeSafe
enum LfExtra:
  /** `defaultSource`: LF source of the class default (or of the value, if unknown). */
  case Param(name: String, typeName: String, defaultSource: String, value: Any)
  case Method(
      mode: Option[Mode[?]^{}],
      name: String,
      args: Vector[(String, String)],
      returnType: Option[String],
      body: String,
      const: Boolean
  )
  case Preamble(code: String)

  /** LF `[reset] state name: typeName = initSource` (in `mode`, if any). */
  case State(
      mode: Option[Mode[?]^{}],
      name: String,
      typeName: String,
      initSource: String,
      reset: Boolean
  )

  /** LF source of a field of an element of this reactor that has no field for it: the argument
    * `arg:p` of a child (a [[Child]] value), the `width` of a bank, the `timeout` of a watchdog.
    */
  case Source(element: AnyRef, field: String, source: String)

final case class ReactorError(msg: String) extends RuntimeException(msg)

@caps.assumeSafe
object ReactorError

/** A reactor definition: an immutable value whose members list its elements. Override the members
  * it has; the defaults are empty. Elaboration ([[Elaborate]]) reads each member once. The order of
  * [[reactions]] is their priority.
  *
  * State: one immutable record per instance, of type `S`, an abstract type member bounded by the
  * structural shape of its fields (see [[Rec]]):
  * {{{
  * object Counter:
  *   type Shape[S] = Rec { val count: Int; def withCount(c: Int): S }
  * final class Counter extends Reactor:
  *   type S <: Counter.Shape[S]
  *   def initial: S = Rec.of[S](count = 0)
  *   val tick = Timer(Duration.Zero, 1.sec)
  *   val out = Output[Int]
  *   override def timers = Vector(tick)
  *   override def outputs = Vector(out)
  *   override def reactions = Vector(
  *     Reaction(on = Vector(tick), effects = Vector(out)) { (s, _) =>
  *       (s.withCount(s.count + 1), out := s.count + 1)
  *     }
  *   )
  * }}}
  * A definition object is a position in one program: using it at two places is an elaboration
  * error. Equality is identity, also for case classes.
  */
trait Reactor extends caps.SharedCapability:
  /** The state record type. Keep it abstract (bounded) in a class that a subclass may extend. */
  type S <: Rec

  /** The state at startup and after a restart. */
  def initial: S

  /** Reset of the state when an enclosing mode is entered by a reset transition (LF `reset state`
    * outside modes of this reactor). The modes of this reactor reset their own part
    * ([[Mode.onReset]]).
    */
  def onReset: S -> S = (s: S) => s

  def inputs: Vector[PortDecl[?]] = Vector.empty
  def outputs: Vector[PortDecl[?]] = Vector.empty
  def timers: Vector[Timer] = Vector.empty
  def actions: Vector[Action[?]] = Vector.empty
  def watchdogs: Vector[Watchdog] = Vector.empty

  /** Modes of this reactor: their `onReset` changes this reactor's state `S`. */
  def modes: Vector[Mode[S]] = Vector.empty
  def children: Vector[Child[?]] = Vector.empty
  def connections: Vector[Connection] = Vector.empty
  def reactions: Vector[Reaction[S]] = Vector.empty
  def supervisors: Vector[Supervisor] = Vector.empty

  /** Parameters, methods and preambles, for LF export only. */
  def lfExtras: Vector[LfExtra] = Vector.empty

  /** LF class name; defaults to the Scala class name. */
  def className: String = getClass.getSimpleName.stripSuffix("$")

  /** Optional LF type parameters, for export. */
  def typeParams: Vector[String] = Vector.empty

  final val startup: Builtin = Builtin(BuiltinKind.Startup)
  final val shutdown: Builtin = Builtin(BuiltinKind.Shutdown)
  final val reset: Builtin = Builtin(BuiltinKind.Reset)

  final override def equals(o: Any): Boolean = o match
    case r: AnyRef => this eq r
    case _         => false
  final override def hashCode: Int = System.identityHashCode(this)
  override def toString: String = className

/** A reactor without state. */
trait Stateless extends Reactor:
  type S = Rec
  def initial: Rec = Rec.empty

/** Literal form of a parameter value, for LF export. */
@caps.assumeSafe
object ShowValue:
  def apply(v: Any): String = v match
    case s: String => "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    case d: Long   => d.toString
    case other     => String.valueOf(other)
