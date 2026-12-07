package reactors.safe

import language.experimental.captureChecking

import reactors.{Duration, ReactionContext, ShowValue, SourceText, TypeName, ValName}

/** Base class of a reactor written in Safe Scala (`import language.experimental.safe`). Declare
  * elements in the constructor, as for [[reactors.Reactor]]. Run [[reactor]] with any runtime.
  */
@caps.assumeSafe
abstract class SafeReactor extends caps.Pure:
  private[safe] final val node: SafeReactor.Node = SafeReactor.Node(this)

  /** The core reactor to run, or to use as a child of a core reactor. */
  final def reactor: reactors.Reactor = node

  final def name: String = node.name
  override def toString: String = node.fqn

  final lazy val startup: Builtin = Builtin(node.startup)
  final lazy val shutdown: Builtin = Builtin(node.shutdown)

  /** Triggers when a reset transition enters the mode of this reactor (LF `reset`). */
  final lazy val reset: Builtin = Builtin(node.reset)

  // The core givens are not `@assumeSafe`; these forward to them and win over them (lexical scope).

  protected final inline given valName: ValName = ValName.given_ValName
  protected final inline given typeName[T]: TypeName[T] = TypeName.given_TypeName_T[T]

  // Helpers for reaction bodies

  /** The current tag. */
  protected final def tag(using c: Ctx): reactors.Tag = c.tag

  /** Logical time since start. */
  protected final def elapsed(using c: Ctx): Duration = c.elapsed

  /** Physical time when the reaction started; only with physical time. */
  protected final def physicalTime(using c: PhysicalCtx): Long = c.physicalTime

  /** Physical time now; only with physical time. */
  protected final def physicalNow(using c: PhysicalCtx): Long = c.physicalNow()

  /** LF `lf_sleep(d)`; only with physical time. */
  protected final def sleep(d: Duration)(using c: PhysicalCtx): Unit = c.sleep(d)

  /** LF `lf_check_deadline(self, invoke)`; only with physical time. */
  protected final def checkDeadline(invokeHandler: Boolean = true)(using c: PhysicalCtx): Boolean =
    c.checkDeadline(invokeHandler)

  /** LF `lf_update_deadline(self, d)`; only with physical time. */
  protected final def updateDeadline(d: Duration)(using c: PhysicalCtx): Unit =
    c.updateDeadline(d)

  /** Ends the program at the end of the current tag (LF `request_stop()`). */
  protected final def requestStop()(using c: Ctx): Unit = c.rc.requestStop()

  // Ports, timers, actions, state, parameters

  protected final def input[T](using n: ValName, t: TypeName[T]): Input[T] =
    Input(node.mkInput[T](n.value, t.value))
  protected final def output[T](using n: ValName, t: TypeName[T]): Output[T] =
    Output(node.mkOutput[T](n.value, t.value))

  /** LF `input[width] name: T`. */
  protected final def multiInput[T](width: Int)(using n: ValName, t: TypeName[T]): MultiPort[T] =
    MultiPort(node.mkMultiport[T](n.value, t.value, isInput = true, width))

  /** LF `output[width] name: T`. */
  protected final def multiOutput[T](width: Int)(using n: ValName, t: TypeName[T]): MultiPort[T] =
    MultiPort(node.mkMultiport[T](n.value, t.value, isInput = false, width))

  protected final def timer(offset: Duration = Duration.Zero, period: Duration = Duration.Zero)(
      using n: ValName
  ): Timer = Timer(node.mkTimer(n.value, offset, Option.when(!period.isZero)(period)))

  protected final def logicalAction[T](
      minDelay: Duration = Duration.Zero,
      minSpacing: Option[Duration] = None,
      policy: reactors.Policy = reactors.Policy.Defer
  )(using n: ValName, t: TypeName[T]): LogicalAction[T] =
    LogicalAction(node.mkAction[T](n.value, physical = false, minDelay, minSpacing, policy, t.value))

  protected final def physicalAction[T](
      minDelay: Duration = Duration.Zero,
      minSpacing: Option[Duration] = None,
      policy: reactors.Policy = reactors.Policy.Defer
  )(using n: ValName, t: TypeName[T]): PhysicalAction[T] =
    PhysicalAction(node.mkAction[T](n.value, physical = true, minDelay, minSpacing, policy, t.value))

  /** State variable. `init` is evaluated once per run (and again on a supervisor restart). */
  protected final inline def state[T](inline init: T)(using n: ValName, t: TypeName[T]): State[T] =
    stateWith(n.value, () => init, t.value, SourceText.of(init))

  protected final def stateWith[T](
      name: String,
      init: () -> T,
      typeName: String,
      initSource: String
  ): State[T] = State(node.mkState(name, init, typeName, initSource))

  /** Records a constructor parameter for LF export and returns its value. */
  protected final inline def param[T](inline value: T)(using t: TypeName[T]): T =
    node.mkParam(SourceText.of(value), t.value, value)

  // Modes

  protected final def mode(using n: ValName): Mode = Mode(node.mkMode(n.value, initial = false))
  protected final def initialMode(using n: ValName): Mode =
    Mode(node.mkMode(n.value, initial = true))

  /** Declarations inside `body` belong to mode `m`. */
  protected final def inMode(m: Mode)(body: => Unit): Unit = node.within(m.core)(body)

  // Hierarchy

  protected final def child[R <: SafeReactor](r: R)(using n: ValName): R =
    node.addChild(n.value, r.node)
    r

  /** LF `b = new[width] R()`: `make(i)` is member `i`. */
  protected final def bank[R <: SafeReactor](width: Int)(make: Int -> R)(using n: ValName): Bank[R] =
    val ms = Vector.tabulate(width)(make)
    Bank(node.mkBank(n.value, ms.map(_.node), enclave = false, None), ms)

  /** LF `@enclave c = new R()`: the child runs in its own enclave. */
  protected final def enclave[R <: SafeReactor](r: R)(using n: ValName): R =
    node.mkEnclave(n.value, r.node, None)
    r

  /** LF `@enclave @maxwait(d) c = new R()`. */
  protected final def enclave[R <: SafeReactor](r: R, maxwait: Duration)(using n: ValName): R =
    node.mkEnclave(n.value, r.node, Some(maxwait))
    r

  /** LF `@enclave b = new[width] R()`: every member is an enclave. */
  protected final def enclaveBank[R <: SafeReactor](width: Int, maxwait: Option[Duration] = None)(
      make: Int -> R
  )(using n: ValName): Bank[R] =
    val ms = Vector.tabulate(width)(make)
    Bank(node.mkBank(n.value, ms.map(_.node), enclave = true, maxwait), ms)

  protected final def connect(from: PortSet[?], to: PortSet[?]): Unit =
    node.link(from.coreSet, to.coreSet, None, iterated = false, physical = false)

  /** LF `from -> to after d`. */
  protected final def connect(from: PortSet[?], to: PortSet[?], after: Duration): Unit =
    node.link(from.coreSet, to.coreSet, Some(after), iterated = false, physical = false)

  /** LF `from ~> to`: the tag comes from physical time at delivery. */
  protected final def connectPhysical(from: PortSet[?], to: PortSet[?]): Unit =
    node.link(from.coreSet, to.coreSet, None, iterated = false, physical = true)

  /** LF `(from)+ -> to`: repeat the left side to fill the right side. */
  protected final def broadcast(from: PortSet[?], to: PortSet[?]): Unit =
    node.link(from.coreSet, to.coreSet, None, iterated = true, physical = false)

  // Supervision and watchdogs

  /** Supervises `children` (direct children of this reactor) with the default strategy. */
  protected final def supervise(children: SafeReactor*)(using n: ValName): Supervisor =
    Supervisor(node.mkSupervisor(n.value, children.map(_.node).toVector, reactors.Strategy()))

  /** Supervises `children` with `strategy` (see [[supervision]]). */
  protected final def supervise(strategy: reactors.Strategy, children: SafeReactor*)(using
      n: ValName
  ): Supervisor =
    Supervisor(node.mkSupervisor(n.value, children.map(_.node).toVector, strategy))

  /** LF `watchdog w(timeout) -> effects {= handler =}`: `watchdog(t) { ... }` or
    * `watchdog(t).effects(a) { ... }`. The handler may not read ports.
    */
  protected final def watchdog(timeout: Duration)(using n: ValName): WatchdogBuilder =
    WatchdogBuilder(node, n.value, timeout)

  // Reactions

  /** A reaction. Its body sees logical time only. */
  protected final def reaction(triggers: Trigger*): ReactionBuilder[LogicalClock] =
    ReactionBuilder(node, triggers.toVector, Vector.empty, None, physical = false)

  /** A reaction triggered by a physical action: its body may also read physical time. */
  protected final def physicalReaction(
      action: PhysicalAction[?],
      more: Trigger*
  ): ReactionBuilder[PhysicalClock] =
    ReactionBuilder(node, action +: more.toVector, Vector.empty, None, physical = true)

  /** LF `mutation(triggers)`: a reaction that may change the structure (see [[mutations]]). */
  protected final def mutation(triggers: Trigger*): MutationBuilder =
    MutationBuilder(node, triggers.toVector, Vector.empty)

@caps.assumeSafe
object SafeReactor:

  /** The core reactor behind a safe one. */
  private[safe] final class Node(outer: SafeReactor) extends reactors.Reactor:
    override def className: String = outer.getClass.getSimpleName.stripSuffix("$")

    def mkInput[T](n: String, t: String): reactors.Input[T] = inputNamed(n, t)
    def mkOutput[T](n: String, t: String): reactors.Output[T] = outputNamed(n, t)
    def mkMultiport[T](n: String, t: String, isInput: Boolean, w: Int): reactors.MultiPort[T] =
      multiportNamed(n, t, isInput, w, w.toString)
    def mkTimer(n: String, o: Duration, p: Option[Duration]): reactors.Timer = timerNamed(n, o, p)
    def mkAction[T](
        n: String,
        physical: Boolean,
        d: Duration,
        spacing: Option[Duration],
        policy: reactors.Policy,
        t: String
    ): reactors.Action[T] = actionNamed(n, physical, d, spacing, policy, t)
    def mkState[T](n: String, init: () => T, t: String, src: String): reactors.State[T] =
      stateNamed(n, init, reset = false, t, src)
    def mkParam[T](n: String, t: String, v: T): T = paramNamed(n, t, v, ShowValue(v))
    def mkMode(n: String, initial: Boolean): reactors.Mode = modeNamed(n, initial)
    def within(m: reactors.Mode)(body: => Unit): Unit = inMode(m)(body)
    def addChild(n: String, r: reactors.Reactor): Unit =
      val _ = childNamed(n, r)
    def mkBank(
        n: String,
        ms: Vector[reactors.Reactor],
        enclave: Boolean,
        maxwait: Option[Duration]
    ): reactors.Bank[reactors.Reactor] =
      if enclave then enclaveBankNamed(n, ms.size, maxwait)(ms)
      else bankNamed(n, ms.size)(ms)
    def mkEnclave(n: String, r: reactors.Reactor, maxwait: Option[Duration]): Unit =
      val _ = enclaveNamed(n, r, maxwait)
    def link(
        from: reactors.PortSet[?],
        to: reactors.PortSet[?],
        after: Option[Duration],
        iterated: Boolean,
        physical: Boolean
    ): Unit =
      val _ = connectAll(Vector(from), Vector(to), iterated, after, physical)
    def mkSupervisor(
        n: String,
        cs: Vector[reactors.Reactor],
        s: reactors.Strategy
    ): reactors.Supervisor = superviseNamed(n, cs, s)
    def mkWatchdog(
        n: String,
        timeout: Duration,
        effects: Vector[reactors.EffectRef],
        handler: reactors.Body
    ): reactors.Watchdog = watchdogWith(n, timeout, effects, handler)
    def add(
        label: Option[String],
        triggers: Vector[reactors.TriggerRef],
        sources: Vector[reactors.SourceRef],
        effects: Vector[reactors.EffectRef],
        body: reactors.Body
    ): reactors.Reaction = addReaction(label, triggers, sources, effects, body)

/** Something that takes a body with effects: a reaction, a watchdog handler. `K`: the clock of
  * its context ([[CtxOf]]); `R`: what registering gives.
  */
@caps.assumeSafe
sealed trait BodyTarget[K <: Clock, R]:
  private[safe] def physical: Boolean
  private[safe] def register(effects: Vector[reactors.EffectRef], body: reactors.Body): R

  /** Declares effects; the body gets a [[Handle]] of each, so it may use them. */
  def effects[E1 <: Effect & Singleton](e1: E1): Effects1[K, R, E1] = Effects1(this, e1)

  def effects[E1 <: Effect & Singleton, E2 <: Effect & Singleton](
      e1: E1,
      e2: E2
  ): Effects2[K, R, E1, E2] = Effects2(this, e1, e2)

  def effects[E1 <: Effect & Singleton, E2 <: Effect & Singleton, E3 <: Effect & Singleton](
      e1: E1,
      e2: E2,
      e3: E3
  ): Effects3[K, R, E1, E2, E3] = Effects3(this, e1, e2, e3)

  def effects[
      E1 <: Effect & Singleton,
      E2 <: Effect & Singleton,
      E3 <: Effect & Singleton,
      E4 <: Effect & Singleton
  ](e1: E1, e2: E2, e3: E3, e4: E4): Effects4[K, R, E1, E2, E3, E4] =
    Effects4(this, e1, e2, e3, e4)

  private[safe] def registerPlain(body: CtxOf[K]^ ?=> Unit, code: String): R =
    register(Vector.empty, Bodies.imperative[K](physical, body, code))

/** Builder returned by `reaction(triggers*)`. `K` says which context the body gets: [[CtxOf]]. */
@caps.assumeSafe
final class ReactionBuilder[K <: Clock] private[safe] (
    node: SafeReactor.Node,
    triggers: Vector[Trigger],
    sources: Vector[Source],
    label: Option[String],
    private[safe] val physical: Boolean
) extends BodyTarget[K, Reaction]:
  def uses(s: Source*): ReactionBuilder[K] =
    ReactionBuilder(node, triggers, sources ++ s, label, physical)

  /** A label: LF `reaction(...) named {= ... =}` (shown in traces as `owner.label`). */
  def named(n: String): ReactionBuilder[K] = ReactionBuilder(node, triggers, sources, Some(n), physical)

  /** The body may also read physical time (`physicalNow`, `sleep`, `checkDeadline`). */
  def withPhysicalTime: ReactionBuilder[PhysicalClock] =
    ReactionBuilder(node, triggers, sources, label, physical = true)

  /** Body without effects. Checked at compile time: see [[BodyCheck]]. */
  inline def apply(body: CtxOf[K]^ ?=> Unit): Reaction =
    registerPlain(body, BodyCheck.inspect[CtxOf[K]^ ?=> Unit](body, this))

  private[safe] def register(effects: Vector[reactors.EffectRef], body: reactors.Body): Reaction =
    Reaction(
      node.add(label, triggers.map(_.triggerRef), sources.map(_.sourceRef), effects, body),
      physical
    )

/** Builder returned by `watchdog(timeout)`. */
@caps.assumeSafe
final class WatchdogBuilder private[safe] (node: SafeReactor.Node, name: String, timeout: Duration)
    extends BodyTarget[LogicalClock, Watchdog]:
  private[safe] def physical: Boolean = false

  /** Handler without effects. */
  inline def apply(handler: Ctx^ ?=> Unit): Watchdog =
    registerPlain(handler, BodyCheck.inspect[Ctx^ ?=> Unit](handler, this))

  private[safe] def register(effects: Vector[reactors.EffectRef], body: reactors.Body): Watchdog =
    Watchdog(node.mkWatchdog(name, timeout, effects, body))

/** Builder returned by `mutation(triggers*)`. The body reads like a reaction and returns the
  * changes as a [[mutations.Mutation]].
  */
@caps.assumeSafe
final class MutationBuilder private[safe] (
    node: SafeReactor.Node,
    triggers: Vector[Trigger],
    sources: Vector[Source]
):
  def uses(s: Source*): MutationBuilder = MutationBuilder(node, triggers, sources ++ s)

  inline def apply(body: Ctx^ ?=> reactors.Mutation[Any]): Reaction =
    register(body, BodyCheck.inspect[Ctx^ ?=> reactors.Mutation[Any]](body, this))

  private[safe] def register(body: Ctx^ ?=> reactors.Mutation[Any], code: String): Reaction =
    val run: reactors.View => reactors.Mutation[Any] = {
      case rc: ReactionContext => body(using Ctx(rc))
      case v                   => throw reactors.ReactorError(s"mutation view $v is not a context")
    }
    Reaction(
      node.add(
        None,
        triggers.map(_.triggerRef),
        sources.map(_.sourceRef),
        Vector.empty,
        reactors.Body.Mutate(run, code)
      ),
      physical = false
    )

@caps.assumeSafe
final class Effects1[K <: Clock, R, E1 <: Effect] private[safe] (b: BodyTarget[K, R], e1: E1):
  inline def apply(body: (CtxOf[K]^, Handle[E1]^) ?=> Unit): R =
    register(body, BodyCheck.inspect[(CtxOf[K]^, Handle[E1]^) ?=> Unit](body, this))

  private[safe] def register(body: (CtxOf[K]^, Handle[E1]^) ?=> Unit, code: String): R =
    b.register(
      Vector(e1.effectRef),
      Bodies.imperative[K](b.physical, c ?=> body(using c, Handle(c.rc)), code)
    )

@caps.assumeSafe
final class Effects2[K <: Clock, R, E1 <: Effect, E2 <: Effect] private[safe] (
    b: BodyTarget[K, R],
    e1: E1,
    e2: E2
):
  inline def apply(body: (CtxOf[K]^, Handle[E1]^, Handle[E2]^) ?=> Unit): R =
    register(body, BodyCheck.inspect[(CtxOf[K]^, Handle[E1]^, Handle[E2]^) ?=> Unit](body, this))

  private[safe] def register(
      body: (CtxOf[K]^, Handle[E1]^, Handle[E2]^) ?=> Unit,
      code: String
  ): R =
    b.register(
      Vector(e1.effectRef, e2.effectRef),
      Bodies.imperative[K](b.physical, c ?=> body(using c, Handle(c.rc), Handle(c.rc)), code)
    )

@caps.assumeSafe
final class Effects3[K <: Clock, R, E1 <: Effect, E2 <: Effect, E3 <: Effect] private[safe] (
    b: BodyTarget[K, R],
    e1: E1,
    e2: E2,
    e3: E3
):
  inline def apply(body: (CtxOf[K]^, Handle[E1]^, Handle[E2]^, Handle[E3]^) ?=> Unit): R =
    register(
      body,
      BodyCheck.inspect[(CtxOf[K]^, Handle[E1]^, Handle[E2]^, Handle[E3]^) ?=> Unit](body, this)
    )

  private[safe] def register(
      body: (CtxOf[K]^, Handle[E1]^, Handle[E2]^, Handle[E3]^) ?=> Unit,
      code: String
  ): R =
    b.register(
      Vector(e1.effectRef, e2.effectRef, e3.effectRef),
      Bodies.imperative[K](
        b.physical,
        c ?=> body(using c, Handle(c.rc), Handle(c.rc), Handle(c.rc)),
        code
      )
    )

@caps.assumeSafe
final class Effects4[K <: Clock, R, E1 <: Effect, E2 <: Effect, E3 <: Effect, E4 <: Effect] private[
  safe
] (b: BodyTarget[K, R], e1: E1, e2: E2, e3: E3, e4: E4):
  inline def apply(
      body: (CtxOf[K]^, Handle[E1]^, Handle[E2]^, Handle[E3]^, Handle[E4]^) ?=> Unit
  ): R =
    register(
      body,
      BodyCheck.inspect[(CtxOf[K]^, Handle[E1]^, Handle[E2]^, Handle[E3]^, Handle[E4]^) ?=> Unit](
        body,
        this
      )
    )

  private[safe] def register(
      body: (CtxOf[K]^, Handle[E1]^, Handle[E2]^, Handle[E3]^, Handle[E4]^) ?=> Unit,
      code: String
  ): R =
    b.register(
      Vector(e1.effectRef, e2.effectRef, e3.effectRef, e4.effectRef),
      Bodies.imperative[K](
        b.physical,
        c ?=> body(using c, Handle(c.rc), Handle(c.rc), Handle(c.rc), Handle(c.rc)),
        code
      )
    )
