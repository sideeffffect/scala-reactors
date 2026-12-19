package reactors.capports

import language.experimental.captureChecking

import caps.unsafe.unsafeAssumePure

import reactors.{
  Action as CoreAction,
  Body,
  Duration,
  EffectRef,
  Policy,
  ReactionContext,
  Reactor,
  SourceRef,
  State as CoreState,
  Tag,
  TriggerRef,
  TypeName,
  ValName
}

// Research prototype: ports as capabilities. A reaction body is a closure whose capture set is
// its declared effect set; an undeclared access is a capture-checking error. See
// `wiki/scala/ports-as-capabilities.md`.

/** Run-time access of one body invocation. Without it, an element cannot be read or written (so
  * not in a constructor); it cannot outlive the body (a `?->` parameter).
  */
@caps.assumeSafe
final class Ctx private[capports] (private[capports] val rc: ReactionContext)
    extends caps.SharedCapability:
  def tag: Tag = rc.tag

  /** Logical time since start. */
  def elapsed: Duration = rc.elapsed

  def requestStop(): Unit = rc.requestStop()

/** The private scope of one reactor: its state. Every body of the reactor may use it. */
@caps.assumeSafe
final class Local private[capports] () extends caps.Mutable

/** A declared element of a reactor. Reading needs the read-only capability (`e.rd`), writing the
  * full one (`update` methods).
  */
@caps.assumeSafe
sealed trait Element extends caps.Mutable:
  private[capports] def trigger: TriggerRef

/** A port: an input or output of this reactor, or a port of a child. Its owner decides the
  * direction; in the reactor that writes it, it is an effect.
  */
@caps.assumeSafe
final class Port[T] private[capports] (private[capports] val core: reactors.Port[T]) extends Element:
  private[capports] def trigger: TriggerRef = core
  def name: String = core.fqn
  def isPresent(using c: Ctx): Boolean = c.rc.read(core).isDefined
  def get(using c: Ctx): T =
    c.rc.read(core).getOrElse(throw reactors.ReactorError(s"$name is absent"))
  update def set(v: T)(using c: Ctx): Unit = c.rc.write(core, v)

/** A logical action. */
@caps.assumeSafe
final class LogicalAction[T] private[capports] (private[capports] val core: CoreAction[T])
    extends Element:
  private[capports] def trigger: TriggerRef = core
  def isPresent(using c: Ctx): Boolean = c.rc.readAction(core).isDefined
  def get(using c: Ctx): T =
    c.rc.readAction(core).getOrElse(throw reactors.ReactorError(s"${core.fqn} is absent"))
  update def schedule(v: T, extra: Duration = Duration.Zero)(using c: Ctx): Unit =
    c.rc.schedule(core, v, extra)

/** A trigger without a value: a timer or `startup`. */
@caps.assumeSafe
final class Trigger private[capports] (private[capports] val trigger: TriggerRef) extends Element

/** Reactor state. Not a capability of its own: it is captured by the reactor's [[Local]], which
  * every body of the reactor may use (LF state is private to its reactor and needs no declaration).
  */
@caps.assumeSafe
final class State[T] private[capports] (private[capports] val core: CoreState[T], val scope: Local^):
  def get(using c: Ctx): T = c.rc.stateGet(core)
  def set(v: T)(using c: Ctx): Unit = c.rc.stateSet(core, v)

/** The core reactor behind a [[CapReactor]]: forwards the declarations the adapter needs. */
private[capports] final class Shell extends Reactor:
  def mkInput[T](n: String, t: String): reactors.Port[T] = inputNamed[T](n, t)
  def mkOutput[T](n: String, t: String): reactors.Port[T] = outputNamed[T](n, t)
  def mkTimer(n: String, offset: Duration, period: Option[Duration]): TriggerRef =
    timerNamed(n, offset, period)
  def mkAction[T](n: String, minDelay: Duration, t: String): CoreAction[T] =
    actionNamed[T](n, false, minDelay, None, Policy.Defer, t)
  def mkState[T](n: String, init: () -> T, t: String): CoreState[T] =
    stateNamed[T](n, init, false, t, "")
  def mkChild(n: String, r: Shell): Unit =
    val _ = childNamed(n, r)
  def mkConnect(from: reactors.Port[?], to: reactors.Port[?], after: Option[Duration]): Unit =
    val _ = connectDynamic(Vector(from), Vector(to), iterated = false, after, physical = false)
  def mkReaction(t: Vector[TriggerRef], s: Vector[SourceRef], e: Vector[EffectRef], b: Body): Unit =
    val _ = addReaction(None, t, s, e, b)

/** Builder returned by `reaction(triggers)`. `C` is the capture set its body may use: the
  * triggers and sources read-only, the effects in full, and the reactor's state scope. It is fixed
  * by the declarations before the body is checked (an inferred capture-set variable would widen to
  * what the body uses).
  */
@caps.assumeSafe
final class ReactionBuilder[C^] private[capports] (
    owner: Shell,
    triggers: Vector[TriggerRef],
    sources: Vector[SourceRef],
    effectRefs: Vector[EffectRef]
):
  /** Sources: read, but do not trigger. */
  def uses(s1: Port[?]^): ReactionBuilder[{C, s1.rd}] =
    ReactionBuilder(owner, triggers, sources :+ s1.core, effectRefs)
  def uses(s1: Port[?]^, s2: Port[?]^): ReactionBuilder[{C, s1.rd, s2.rd}] =
    ReactionBuilder(owner, triggers, sources ++ Vector(s1.core, s2.core), effectRefs)

  def effects(e1: Port[?]^): ReactionBuilder[{C, e1}] =
    ReactionBuilder(owner, triggers, sources, effectRefs :+ e1.core)
  def effects(e1: LogicalAction[?]^): ReactionBuilder[{C, e1}] =
    ReactionBuilder(owner, triggers, sources, effectRefs :+ e1.core)
  def effects(e1: Port[?]^, e2: Port[?]^): ReactionBuilder[{C, e1, e2}] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ Vector(e1.core, e2.core))
  def effects(e1: Port[?]^, e2: LogicalAction[?]^): ReactionBuilder[{C, e1, e2}] =
    ReactionBuilder(owner, triggers, sources, effectRefs ++ Vector(e1.core, e2.core))

  /** The body. Its capture set is checked against `C`; the engine gets the declared lists. */
  def apply(body: Ctx ?->{C} Unit): Unit =
    // A port capability does nothing without a `Ctx`, which only the engine makes: the closure is
    // pure for the engine.
    val run: ReactionContext -> Unit = ((rc: ReactionContext) => body(using Ctx(rc))).unsafeAssumePure
    owner.mkReaction(triggers, sources, effectRefs, Body.Imperative(run, ""))

/** Base class of a reactor in the capability style. */
@caps.assumeSafe
abstract class CapReactor extends caps.Mutable:
  private[capports] val core: Shell = Shell()

  /** The scope of this reactor's state. */
  val local: Local^ = Local()

  val startup: Trigger^ = Trigger(core.startup)

  protected def input[T](using n: ValName, t: TypeName[T]): Port[T]^ =
    Port(core.mkInput[T](n.value, t.value))
  protected def output[T](using n: ValName, t: TypeName[T]): Port[T]^ =
    Port(core.mkOutput[T](n.value, t.value))
  protected def timer(offset: Duration, period: Duration)(using n: ValName): Trigger^ =
    Trigger(core.mkTimer(n.value, offset, Option.when(!period.isZero)(period)))
  protected def logicalAction[T](minDelay: Duration = Duration.Zero)(using
      n: ValName,
      t: TypeName[T]
  ): LogicalAction[T]^ = LogicalAction(core.mkAction[T](n.value, minDelay, t.value))
  protected update def state[T](init: T)(using n: ValName, t: TypeName[T]): State[T]^{local} =
    val v = init.unsafeAssumePure
    State(core.mkState[T](n.value, () => v, t.value), local)

  protected def child[R <: CapReactor](r: R^)(using n: ValName): R^{r} =
    core.mkChild(n.value, r.core)
    r

  protected def connect[T](from: Port[T]^, to: Port[T]^): Unit = core.mkConnect(from.core, to.core, None)
  protected def connect[T](from: Port[T]^, to: Port[T]^, after: Duration): Unit =
    core.mkConnect(from.core, to.core, Some(after))

  protected update def reaction(t1: Element^): ReactionBuilder[{t1.rd, local}] =
    ReactionBuilder(core, Vector(t1.trigger), Vector.empty, Vector.empty)
  protected update def reaction(t1: Element^, t2: Element^): ReactionBuilder[{t1.rd, t2.rd, local}] =
    ReactionBuilder(core, Vector(t1.trigger, t2.trigger), Vector.empty, Vector.empty)
  protected update def reaction(
      t1: Element^,
      t2: Element^,
      t3: Element^
  ): ReactionBuilder[{t1.rd, t2.rd, t3.rd, local}] =
    ReactionBuilder(core, Vector(t1.trigger, t2.trigger, t3.trigger), Vector.empty, Vector.empty)

/** Companion, for safe code. */
@caps.assumeSafe
object CapReactor:

  /** The core reactor of `r`, for [[reactors.Assembly]] and the runtimes. */
  def toReactor(r: CapReactor): Reactor = r.core
