package reactors.safe

import language.experimental.captureChecking

import reactors.{Duration, SourceText, TypeName, ValName}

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

  // The core givens are not `@assumeSafe`; these forward to them and win over them (lexical scope).

  protected final inline given valName: ValName = ValName.given_ValName
  protected final inline given typeName[T]: TypeName[T] = TypeName.given_TypeName_T[T]

  // Helpers for reaction bodies

  /** The current tag. */
  protected final def tag(using c: Ctx): reactors.Tag = c.tag

  /** Logical time since start. */
  protected final def elapsed(using c: Ctx): Duration = c.elapsed

  /** Physical time when the reaction started; only in a [[physicalReaction]]. */
  protected final def physicalTime(using c: PhysicalCtx): Long = c.physicalTime

  /** Physical time now; only in a [[physicalReaction]]. */
  protected final def physicalNow(using c: PhysicalCtx): Long = c.physicalNow()

  /** Ends the program at the end of the current tag (LF `request_stop()`). */
  protected final def requestStop()(using c: Ctx): Unit = c.rc.requestStop()

  // Ports, timers, actions, state

  protected final def input[T](using n: ValName, t: TypeName[T]): Input[T] =
    Input(node.mkInput[T](n.value, t.value))
  protected final def output[T](using n: ValName, t: TypeName[T]): Output[T] =
    Output(node.mkOutput[T](n.value, t.value))

  protected final def timer(offset: Duration = Duration.Zero, period: Duration = Duration.Zero)(
      using n: ValName
  ): Timer = Timer(node.mkTimer(n.value, offset, Option.when(!period.isZero)(period)))

  protected final def logicalAction[T](minDelay: Duration = Duration.Zero)(using
      n: ValName,
      t: TypeName[T]
  ): LogicalAction[T] =
    LogicalAction(node.mkAction[T](n.value, physical = false, minDelay, t.value))

  protected final def physicalAction[T](minDelay: Duration = Duration.Zero)(using
      n: ValName,
      t: TypeName[T]
  ): PhysicalAction[T] =
    PhysicalAction(node.mkAction[T](n.value, physical = true, minDelay, t.value))

  /** State variable. `init` is evaluated once per run (and again on a supervisor restart). */
  protected final inline def state[T](inline init: T)(using n: ValName, t: TypeName[T]): State[T] =
    stateWith(n.value, () => init, t.value, SourceText.of(init))

  protected final def stateWith[T](
      name: String,
      init: () -> T,
      typeName: String,
      initSource: String
  ): State[T] = State(node.mkState(name, init, typeName, initSource))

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

  protected final def connect(from: Port[?], to: Port[?]): Unit =
    node.link(from.core, to.core, None)

  /** LF `from -> to after d`. */
  protected final def connect(from: Port[?], to: Port[?], after: Duration): Unit =
    node.link(from.core, to.core, Some(after))

  // Reactions

  /** A reaction. Its body sees logical time only. */
  protected final def reaction(triggers: Trigger*): ReactionBuilder[LogicalClock] =
    ReactionBuilder(node, triggers.toVector, Vector.empty, physical = false)

  /** A reaction triggered by a physical action: its body may also read physical time. */
  protected final def physicalReaction(
      action: PhysicalAction[?],
      more: Trigger*
  ): ReactionBuilder[PhysicalClock] =
    ReactionBuilder(node, action +: more.toVector, Vector.empty, physical = true)

@caps.assumeSafe
object SafeReactor:

  /** The core reactor behind a safe one. */
  private[safe] final class Node(outer: SafeReactor) extends reactors.Reactor:
    override def className: String = outer.getClass.getSimpleName.stripSuffix("$")

    def mkInput[T](n: String, t: String): reactors.Input[T] = inputNamed(n, t)
    def mkOutput[T](n: String, t: String): reactors.Output[T] = outputNamed(n, t)
    def mkTimer(n: String, o: Duration, p: Option[Duration]): reactors.Timer = timerNamed(n, o, p)
    def mkAction[T](n: String, physical: Boolean, d: Duration, t: String): reactors.Action[T] =
      actionNamed(n, physical, d, None, reactors.Policy.Defer, t)
    def mkState[T](n: String, init: () => T, t: String, src: String): reactors.State[T] =
      stateNamed(n, init, reset = false, t, src)
    def mkMode(n: String, initial: Boolean): reactors.Mode = modeNamed(n, initial)
    def within(m: reactors.Mode)(body: => Unit): Unit = inMode(m)(body)
    def addChild(n: String, r: reactors.Reactor): Unit =
      val _ = childNamed(n, r)
    def link(from: reactors.Port[?], to: reactors.Port[?], after: Option[Duration]): Unit =
      val _ = connectAll(Vector(from), Vector(to), iterated = false, after, physical = false)
    def add(
        triggers: Vector[reactors.TriggerRef],
        sources: Vector[reactors.SourceRef],
        effects: Vector[reactors.EffectRef],
        body: reactors.Body
    ): reactors.Reaction = addReaction(None, triggers, sources, effects, body)

/** Builder returned by `reaction(triggers*)`. `K` says which context the body gets: [[CtxOf]]. */
@caps.assumeSafe
final class ReactionBuilder[K <: Clock] private[safe] (
    node: SafeReactor.Node,
    triggers: Vector[Trigger],
    sources: Vector[Source],
    private[safe] val physical: Boolean
):
  def uses(s: Source*): ReactionBuilder[K] =
    ReactionBuilder(node, triggers, sources ++ s, physical)

  /** Declares effects; the body gets a [[Handle]] of each, so it may use them. */
  def effects[E1 <: Effect & Singleton](e1: E1): Effects1[K, E1] = Effects1(this, e1)

  def effects[E1 <: Effect & Singleton, E2 <: Effect & Singleton](
      e1: E1,
      e2: E2
  ): Effects2[K, E1, E2] = Effects2(this, e1, e2)

  def effects[E1 <: Effect & Singleton, E2 <: Effect & Singleton, E3 <: Effect & Singleton](
      e1: E1,
      e2: E2,
      e3: E3
  ): Effects3[K, E1, E2, E3] = Effects3(this, e1, e2, e3)

  /** Body without effects. Checked for nondeterminism at compile time. */
  inline def apply(body: CtxOf[K]^ ?=> Unit): Reaction =
    register0(body, Determinism.inspect[CtxOf[K]^ ?=> Unit](body))

  private[safe] def register0(body: CtxOf[K]^ ?=> Unit, code: String): Reaction =
    register(Vector.empty, Bodies.imperative[K](physical, body, code))

  private[safe] def register(effects: Vector[reactors.EffectRef], body: reactors.Body): Reaction =
    Reaction(
      node.add(triggers.map(_.triggerRef), sources.map(_.sourceRef), effects, body),
      physical
    )

@caps.assumeSafe
final class Effects1[K <: Clock, E1 <: Effect] private[safe] (b: ReactionBuilder[K], e1: E1):
  inline def apply(body: (CtxOf[K]^, Handle[E1]^) ?=> Unit): Reaction =
    register(body, Determinism.inspect[(CtxOf[K]^, Handle[E1]^) ?=> Unit](body))

  private[safe] def register(body: (CtxOf[K]^, Handle[E1]^) ?=> Unit, code: String): Reaction =
    b.register(
      Vector(e1.effectRef),
      Bodies.imperative[K](b.physical, c ?=> body(using c, Handle(c.rc)), code)
    )

@caps.assumeSafe
final class Effects2[K <: Clock, E1 <: Effect, E2 <: Effect] private[safe] (
    b: ReactionBuilder[K],
    e1: E1,
    e2: E2
):
  inline def apply(body: (CtxOf[K]^, Handle[E1]^, Handle[E2]^) ?=> Unit): Reaction =
    register(body, Determinism.inspect[(CtxOf[K]^, Handle[E1]^, Handle[E2]^) ?=> Unit](body))

  private[safe] def register(
      body: (CtxOf[K]^, Handle[E1]^, Handle[E2]^) ?=> Unit,
      code: String
  ): Reaction =
    b.register(
      Vector(e1.effectRef, e2.effectRef),
      Bodies.imperative[K](b.physical, c ?=> body(using c, Handle(c.rc), Handle(c.rc)), code)
    )

@caps.assumeSafe
final class Effects3[K <: Clock, E1 <: Effect, E2 <: Effect, E3 <: Effect] private[safe] (
    b: ReactionBuilder[K],
    e1: E1,
    e2: E2,
    e3: E3
):
  inline def apply(body: (CtxOf[K]^, Handle[E1]^, Handle[E2]^, Handle[E3]^) ?=> Unit): Reaction =
    register(
      body,
      Determinism.inspect[(CtxOf[K]^, Handle[E1]^, Handle[E2]^, Handle[E3]^) ?=> Unit](body)
    )

  private[safe] def register(
      body: (CtxOf[K]^, Handle[E1]^, Handle[E2]^, Handle[E3]^) ?=> Unit,
      code: String
  ): Reaction =
    b.register(
      Vector(e1.effectRef, e2.effectRef, e3.effectRef),
      Bodies.imperative[K](
        b.physical,
        c ?=> body(using c, Handle(c.rc), Handle(c.rc), Handle(c.rc)),
        code
      )
    )
