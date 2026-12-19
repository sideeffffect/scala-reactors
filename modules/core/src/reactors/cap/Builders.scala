package reactors.cap

import language.experimental.captureChecking

import caps.unsafe.unsafeAssumePure
import scala.unsafeExceptions.canThrowAny

import reactors.{Body, BodyCheck, Duration, ReactionContext}

// The capture set `C` of a builder is what its body may use. It is an explicit argument, built
// from the dependent parameters of `reaction`, `sources`, `effects`, `reads` and `writes`: an
// inferred capture-set parameter would widen to whatever the body uses and reject nothing.
// Triggers, sources and `reads` state go in read-only (`.rd`), effects and `writes` state in
// full. The same arguments give the engine its trigger, source and effect lists, so the declared
// lists and the checked set cannot differ.

/** The declared lists of a reaction, for the engine. */
private[cap] final case class Decl(
    owner: ShellOps,
    triggers: Vector[reactors.TriggerRef],
    sources: Vector[reactors.SourceRef],
    effects: Vector[reactors.EffectRef],
    label: Option[String],
    physical: Boolean,
    throwing: Boolean,
    uses: Set[reactors.Capability.Kind],
    reads: Set[reactors.State[?]] = Set.empty,
    writes: Set[reactors.State[?]] = Set.empty
):
  def register(body: Body): reactors.Reaction = registerDynamic(body).markStatic()

  /** As [[register]], for a body that capture checking did not check: the engine checks it. */
  def registerDynamic(body: Body): reactors.Reaction =
    val r0 = owner.mkReaction(label, triggers, sources, effects, body)
    val r1 = if throwing then r0.markThrows() else r0
    val r2 = r1.markUses(uses).markState(reads, writes)
    if physical then r2.markPhysical() else r2

private[cap] object Decl:

  /** The one run-time context, seen as `P`. */
  def live[P](rc: ReactionContext): P = Live(rc).asInstanceOf[P]

  /** An engine body. The capture set of a body is checked against its declaration; the elements
    * it captures do nothing without a context, which only the engine makes, so the closure is pure
    * for the engine.
    */
  def body(run: ReactionContext => Unit, code: String): Body = Body.Imperative(run.unsafeAssumePure, code)

/** Builder returned by `reaction(triggers...)`. `C`: what the body may use; `K`: the clocks it
  * may read ([[Logical]] or [[Physical]]); `U`: the effect capabilities it declares ([[Io]],
  * [[Rng]]); `X`: the checked exceptions it may throw; `O`: the reactor (only its state may be
  * declared).
  */
@caps.assumeSafe
final class ReactionBuilder[C^, K, U, X <: Exception, O] private[cap] (d: Decl):
  private def add(
      s: Vector[reactors.SourceRef] = Vector.empty,
      e: Vector[reactors.EffectRef] = Vector.empty
  ): Decl = d.copy(sources = d.sources ++ s, effects = d.effects ++ e)

  /** More triggers (a reaction with more than four triggers). Read-only in the body. */
  def triggers(t1: Trigger^): ReactionBuilder[{C, t1.rd}, K, U, X, O] =
    ReactionBuilder(d.copy(triggers = d.triggers :+ t1.triggerRef))
  def triggers(t1: Trigger^, t2: Trigger^): ReactionBuilder[{C, t1.rd, t2.rd}, K, U, X, O] =
    ReactionBuilder(d.copy(triggers = d.triggers ++ Vector(t1.triggerRef, t2.triggerRef)))
  def triggers(t1: Trigger^, t2: Trigger^, t3: Trigger^): ReactionBuilder[{C, t1.rd, t2.rd, t3.rd}, K, U, X, O] =
    ReactionBuilder(d.copy(triggers = d.triggers ++ Vector(t1.triggerRef, t2.triggerRef, t3.triggerRef)))
  def triggers(t1: Trigger^, t2: Trigger^, t3: Trigger^, t4: Trigger^): ReactionBuilder[{C, t1.rd, t2.rd, t3.rd, t4.rd}, K, U, X, O] =
    ReactionBuilder(d.copy(triggers = d.triggers ++ Vector(t1.triggerRef, t2.triggerRef, t3.triggerRef, t4.triggerRef)))

  /** Sources: read, but do not trigger. Read-only in the body. */
  def sources(s1: Source^): ReactionBuilder[{C, s1.rd}, K, U, X, O] =
    ReactionBuilder(add(s = Vector(s1.sourceRef)))
  def sources(s1: Source^, s2: Source^): ReactionBuilder[{C, s1.rd, s2.rd}, K, U, X, O] =
    ReactionBuilder(add(s = Vector(s1.sourceRef, s2.sourceRef)))
  def sources(s1: Source^, s2: Source^, s3: Source^): ReactionBuilder[{C, s1.rd, s2.rd, s3.rd}, K, U, X, O] =
    ReactionBuilder(add(s = Vector(s1.sourceRef, s2.sourceRef, s3.sourceRef)))
  def sources(s1: Source^, s2: Source^, s3: Source^, s4: Source^): ReactionBuilder[{C, s1.rd, s2.rd, s3.rd, s4.rd}, K, U, X, O] =
    ReactionBuilder(add(s = Vector(s1.sourceRef, s2.sourceRef, s3.sourceRef, s4.sourceRef)))

  /** Effects: ports, actions, watchdogs, mode transitions the body may write. */
  def effects(e1: Effect^): ReactionBuilder[{C, e1}, K, U, X, O] =
    ReactionBuilder(add(e = Vector(e1.effectRef)))
  def effects(e1: Effect^, e2: Effect^): ReactionBuilder[{C, e1, e2}, K, U, X, O] =
    ReactionBuilder(add(e = Vector(e1.effectRef, e2.effectRef)))
  def effects(e1: Effect^, e2: Effect^, e3: Effect^): ReactionBuilder[{C, e1, e2, e3}, K, U, X, O] =
    ReactionBuilder(add(e = Vector(e1.effectRef, e2.effectRef, e3.effectRef)))
  def effects(e1: Effect^, e2: Effect^, e3: Effect^, e4: Effect^): ReactionBuilder[{C, e1, e2, e3, e4}, K, U, X, O] =
    ReactionBuilder(add(e = Vector(e1.effectRef, e2.effectRef, e3.effectRef, e4.effectRef)))

  // State is declared per reaction (deviation from LF, where every reaction of a reactor may use
  // all its state): the compiler then knows which reactions only read a state variable.

  /** State the body reads. */
  def reads(s1: State[?] { type Owner = O }^): ReactionBuilder[{C, s1.rd}, K, U, X, O] = ReactionBuilder(d.copy(reads = d.reads ++ Set[reactors.State[?]](s1.core)))
  def reads(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^): ReactionBuilder[{C, s1.rd, s2.rd}, K, U, X, O] = ReactionBuilder(d.copy(reads = d.reads ++ Set[reactors.State[?]](s1.core, s2.core)))
  def reads(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^, s3: State[?] { type Owner = O }^): ReactionBuilder[{C, s1.rd, s2.rd, s3.rd}, K, U, X, O] =
    ReactionBuilder(d.copy(reads = d.reads ++ Set[reactors.State[?]](s1.core, s2.core, s3.core)))
  def reads(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^, s3: State[?] { type Owner = O }^, s4: State[?] { type Owner = O }^): ReactionBuilder[{C, s1.rd, s2.rd, s3.rd, s4.rd}, K, U, X, O] =
    ReactionBuilder(d.copy(reads = d.reads ++ Set[reactors.State[?]](s1.core, s2.core, s3.core, s4.core)))

  /** State the body reads and writes. */
  def writes(s1: State[?] { type Owner = O }^): ReactionBuilder[{C, s1}, K, U, X, O] = ReactionBuilder(d.copy(writes = d.writes ++ Set[reactors.State[?]](s1.core)))
  def writes(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^): ReactionBuilder[{C, s1, s2}, K, U, X, O] = ReactionBuilder(d.copy(writes = d.writes ++ Set[reactors.State[?]](s1.core, s2.core)))
  def writes(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^, s3: State[?] { type Owner = O }^): ReactionBuilder[{C, s1, s2, s3}, K, U, X, O] =
    ReactionBuilder(d.copy(writes = d.writes ++ Set[reactors.State[?]](s1.core, s2.core, s3.core)))
  def writes(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^, s3: State[?] { type Owner = O }^, s4: State[?] { type Owner = O }^): ReactionBuilder[{C, s1, s2, s3, s4}, K, U, X, O] =
    ReactionBuilder(d.copy(writes = d.writes ++ Set[reactors.State[?]](s1.core, s2.core, s3.core, s4.core)))

  def named(n: String): ReactionBuilder[C, K, U, X, O] = ReactionBuilder(d.copy(label = Some(n)))

  /** The body may throw the checked exception `X2` (it gets `CanThrow[X2]`). A throw is a fault:
    * the reactor needs a supervisor (checked at assembly).
    */
  def throws[X2 <: Exception]: ReactionBuilder[C, K, U, X | X2, O] =
    ReactionBuilder(d.copy(throwing = true))

  /** The body may use effect capability `V` ([[Io]] or [[Rng]]): it gets `Uses[U & V]`. */
  def uses[V](using k: Uses.Kind[V]): ReactionBuilder[C, K, U & V, X, O] =
    ReactionBuilder(d.copy(uses = d.uses + k.kind))

  /** The body may also read physical time and check its deadline. */
  def withPhysicalTime: ReactionBuilder[C, Physical, U, X, O] = ReactionBuilder(d.copy(physical = true))

  /** The body. The capture checker checks it against `C`; [[reactors.BodyCheck]] checks what
    * safe mode allows but is not deterministic (`scala.util.Random`, `java.time.*.now`). By value
    * on purpose (see [[reactors.BodyCheck.inspect]]).
    */
  inline def apply(body: (Context[K], Uses[U], CanThrow[X]) ?->{C} Unit): Reaction[C, U]^{C} =
    make(body, BodyCheck.inspectStatic[(Context[K], Uses[U], CanThrow[X]) ?->{C} Unit](body))

  private[cap] def make(body: (Context[K], Uses[U], CanThrow[X]) ?->{C} Unit, code: String): Reaction[C, U]^{C} =
    // A throw is a fault for the engine; the compiler checked `X` in the body.
    Reaction[C, U](d.register(Decl.body(rc => body(using Decl.live[Context[K]](rc), Decl.live[Uses[U]](rc)), code)))

  /** A pure reaction: the body reads (with its context) and returns the [[Effects]] to apply,
    * built with `p := v`, `a.scheduled(v)`, `s := v`, `w.started()`, `t.switched`.
    */
  inline def pure(body: Context[K] ?->{C} Effects): Reaction[C, U]^{C} =
    makePure(body, BodyCheck.inspectStatic[Context[K] ?->{C} Effects](body))

  private[cap] def makePure(body: Context[K] ?->{C} Effects, code: String): Reaction[C, U]^{C} =
    val run: reactors.View => reactors.Effects[Any] = v =>
      body(using Decl.live[Context[K]](v.asInstanceOf[ReactionContext])).core
    Reaction[C, U](d.register(Body.Pure(run.unsafeAssumePure, code)))

  /** A reaction declaration without a body (LF). */
  def declared: Reaction[C, U]^{C} = Reaction[C, U](d.register(Body.Empty))

/** A declared reaction. Its deadline and tardy handlers may use what the body may (`C`, `U`) and
  * read physical time. A reaction value captures its footprint `C`, so `par` can check that
  * reactions are separate.
  */
@caps.assumeSafe
final class Reaction[C^, U] private[cap] (private[cap] val core: reactors.Reaction):

  /** LF `deadline(d) {= handler =}`: the handler runs instead of the body when it is late. */
  inline def deadline(d: Duration)(handler: (PhysicalCtx, Uses[U]) ?->{C} Unit): Reaction[C, U]^{C} =
    setDeadline(d, handler, BodyCheck.inspectStatic[(PhysicalCtx, Uses[U]) ?->{C} Unit](handler))

  private[cap] def setDeadline(
      d: Duration,
      handler: (PhysicalCtx, Uses[U]) ?->{C} Unit,
      code: String
  ): Reaction[C, U]^{C} =
    val b = Decl.body(rc => handler(using Decl.live[PhysicalCtx](rc), Decl.live[Uses[U]](rc)), code)
    val _ = core.setDeadline(reactors.Deadline(d, Some(b)))
    Reaction[C, U](core)

  /** LF `tardy {= handler =}`: runs instead of the body when an input carries a tardy message. */
  inline def tardy(handler: (PhysicalCtx, Uses[U]) ?->{C} Unit): Reaction[C, U]^{C} =
    setTardy(handler, BodyCheck.inspectStatic[(PhysicalCtx, Uses[U]) ?->{C} Unit](handler))

  private[cap] def setTardy(handler: (PhysicalCtx, Uses[U]) ?->{C} Unit, code: String): Reaction[C, U]^{C} =
    val _ = core.setTardy(Decl.body(rc => handler(using Decl.live[PhysicalCtx](rc), Decl.live[Uses[U]](rc)), code))
    Reaction[C, U](core)

  /** LF `deadline(d)` whose violation is a fault for the supervisor (the body does not run). */
  def deadlineFault(d: Duration): Reaction[C, U]^{C} =
    val _ = core.deadlineFault(d)
    Reaction[C, U](core)

  /** LF `deadline(d)` without a handler: a scheduling hint only. */
  def deadlineHint(d: Duration): Reaction[C, U]^{C} =
    val _ = core.deadlineHint(d)
    Reaction[C, U](core)

  /** Records the LF source of a field (the deadline), for LF export. */
  def withLfSource(field: String, source: String): Reaction[C, U]^{C} =
    val _ = core.withLfSource(field, source)
    Reaction[C, U](core)

  def name: String = core.fqn

/** Builder returned by `watchdog(timeout)`. The handler may schedule the declared actions and use
  * the declared state, and read the physical clock ([[ClockCtx]]); it cannot write ports, switch
  * modes or start watchdogs (those are not actions).
  */
@caps.assumeSafe
final class WatchdogBuilder[C^, O] private[cap] (
    owner: ShellOps,
    name: String,
    timeout: Duration,
    effects: Vector[reactors.EffectRef]
):
  def effects(a1: Action[?]^): WatchdogBuilder[{C, a1}, O] =
    WatchdogBuilder(owner, name, timeout, effects :+ a1.effectRef)
  def effects(a1: Action[?]^, a2: Action[?]^): WatchdogBuilder[{C, a1, a2}, O] =
    WatchdogBuilder(owner, name, timeout, effects ++ Vector(a1.effectRef, a2.effectRef))
  def effects(a1: Action[?]^, a2: Action[?]^, a3: Action[?]^): WatchdogBuilder[{C, a1, a2, a3}, O] =
    WatchdogBuilder(owner, name, timeout, effects ++ Vector(a1.effectRef, a2.effectRef, a3.effectRef))
  def effects(a1: Action[?]^, a2: Action[?]^, a3: Action[?]^, a4: Action[?]^): WatchdogBuilder[{C, a1, a2, a3, a4}, O] =
    WatchdogBuilder(owner, name, timeout, effects ++ Vector(a1.effectRef, a2.effectRef, a3.effectRef, a4.effectRef))
  def reads(s1: State[?] { type Owner = O }^): WatchdogBuilder[{C, s1.rd}, O] = WatchdogBuilder(owner, name, timeout, effects)
  def reads(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^): WatchdogBuilder[{C, s1.rd, s2.rd}, O] =
    WatchdogBuilder(owner, name, timeout, effects)
  def reads(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^, s3: State[?] { type Owner = O }^): WatchdogBuilder[{C, s1.rd, s2.rd, s3.rd}, O] =
    WatchdogBuilder(owner, name, timeout, effects)
  def reads(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^, s3: State[?] { type Owner = O }^, s4: State[?] { type Owner = O }^): WatchdogBuilder[{C, s1.rd, s2.rd, s3.rd, s4.rd}, O] =
    WatchdogBuilder(owner, name, timeout, effects)
  def writes(s1: State[?] { type Owner = O }^): WatchdogBuilder[{C, s1}, O] = WatchdogBuilder(owner, name, timeout, effects)
  def writes(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^): WatchdogBuilder[{C, s1, s2}, O] =
    WatchdogBuilder(owner, name, timeout, effects)
  def writes(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^, s3: State[?] { type Owner = O }^): WatchdogBuilder[{C, s1, s2, s3}, O] =
    WatchdogBuilder(owner, name, timeout, effects)
  def writes(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^, s3: State[?] { type Owner = O }^, s4: State[?] { type Owner = O }^): WatchdogBuilder[{C, s1, s2, s3, s4}, O] =
    WatchdogBuilder(owner, name, timeout, effects)

  /** The expiry handler. */
  inline def apply(handler: ClockCtx ?->{C} Unit): Watchdog^ =
    make(handler, BodyCheck.inspectStatic[ClockCtx ?->{C} Unit](handler))

  private[cap] def make(handler: ClockCtx ?->{C} Unit, code: String): Watchdog^ =
    Watchdog(owner.mkWatchdog(name, timeout, effects, Decl.body(rc => handler(using Decl.live(rc)), code)))

/** Builder returned by `mutation(triggers...)`: a reaction that may change the program's
  * structure. Like [[ReactionBuilder]] (`C` is checked against the body), plus [[changes]]: the
  * children and ports the body may delete, connect or disconnect. The body gets a [[Mut]]
  * context; reactors it creates are fresh, and `Mut.delete` consumes a reactor, so using it after
  * the delete is a compile error (with `separationChecking`).
  */
@caps.assumeSafe
final class MutationBuilder[C^, U, X <: Exception, O] private[cap] (d: Decl):
  def named(n: String): MutationBuilder[C, U, X, O] = MutationBuilder(d.copy(label = Some(n)))
  def effects(e1: Effect^): MutationBuilder[{C, e1}, U, X, O] =
    MutationBuilder(d.copy(effects = d.effects :+ e1.effectRef))
  def effects(e1: Effect^, e2: Effect^): MutationBuilder[{C, e1, e2}, U, X, O] =
    MutationBuilder(d.copy(effects = d.effects ++ Vector(e1.effectRef, e2.effectRef)))
  def reads(s1: State[?] { type Owner = O }^): MutationBuilder[{C, s1.rd}, U, X, O] =
    MutationBuilder(d.copy(reads = d.reads + s1.core))
  def writes(s1: State[?] { type Owner = O }^): MutationBuilder[{C, s1}, U, X, O] =
    MutationBuilder(d.copy(writes = d.writes + s1.core))
  def writes(s1: State[?] { type Owner = O }^, s2: State[?] { type Owner = O }^): MutationBuilder[{C, s1, s2}, U, X, O] =
    MutationBuilder(d.copy(writes = d.writes ++ Set[reactors.State[?]](s1.core, s2.core)))

  /** The body may throw the checked exception `X2` (as [[ReactionBuilder.throws]]). */
  def throws[X2 <: Exception]: MutationBuilder[C, U, X | X2, O] = MutationBuilder(d.copy(throwing = true))

  /** The body may use effect capability `V` (as [[ReactionBuilder.uses]]). */
  def uses[V](using k: Uses.Kind[V]): MutationBuilder[C, U & V, X, O] =
    MutationBuilder(d.copy(uses = d.uses + k.kind))

  /** Children or ports the body may delete, connect or disconnect (not engine effects). */
  def changes(x1: caps.Mutable^): MutationBuilder[{C, x1}, U, X, O] = MutationBuilder(d)
  def changes(x1: caps.Mutable^, x2: caps.Mutable^): MutationBuilder[{C, x1, x2}, U, X, O] = MutationBuilder(d)
  def changes(x1: caps.Mutable^, x2: caps.Mutable^, x3: caps.Mutable^): MutationBuilder[{C, x1, x2, x3}, U, X, O] =
    MutationBuilder(d)

  inline def apply(body: (Ctx, Mut, Uses[U], CanThrow[X]) ?->{C} Unit): Reaction[C, U]^{C} =
    make(body, BodyCheck.inspectStatic[(Ctx, Mut, Uses[U], CanThrow[X]) ?->{C} Unit](body))

  private[cap] def make(body: (Ctx, Mut, Uses[U], CanThrow[X]) ?->{C} Unit, code: String): Reaction[C, U]^{C} =
    val run: ReactionContext => Unit =
      rc => body(using Decl.live[Ctx](rc), Decl.live[Mut](rc), Decl.live[Uses[U]](rc))
    Reaction[C, U](d.register(Body.Mutate(run.unsafeAssumePure, code)))

/** Builder returned by `dynamicReaction(triggers)`: for programs built from data (random
  * networks, interpreters), whose elements are not known at compile time. The body may use any
  * element; the engine checks each access against the declared lists at run time (the only
  * reactions it still checks).
  */
@caps.assumeSafe
final class DynamicBuilder[K, O] private[cap] (d: Decl):
  // One element each: generated code chains them (a `Vector` of fields fails the separation
  // checker, see the phase 3 notes).
  def trigger(t: Trigger^): DynamicBuilder[K, O] = DynamicBuilder(d.copy(triggers = d.triggers :+ t.triggerRef))
  def source(x: Source^): DynamicBuilder[K, O] = DynamicBuilder(d.copy(sources = d.sources :+ x.sourceRef))
  def effect(x: Effect^): DynamicBuilder[K, O] = DynamicBuilder(d.copy(effects = d.effects :+ x.effectRef))
  def read(s: State[?] { type Owner = O }^): DynamicBuilder[K, O] = DynamicBuilder(d.copy(reads = d.reads + s.core))
  def write(s: State[?] { type Owner = O }^): DynamicBuilder[K, O] = DynamicBuilder(d.copy(writes = d.writes + s.core))
  def sources(ss: Vector[Source]): DynamicBuilder[K, O] =
    DynamicBuilder(d.copy(sources = d.sources ++ ss.asInstanceOf[Vector[Source^{}]].map(_.sourceRef)))
  def effects(es: Vector[Effect]): DynamicBuilder[K, O] =
    DynamicBuilder(d.copy(effects = d.effects ++ es.asInstanceOf[Vector[Effect^{}]].map(_.effectRef)))
  def reads(ss: Vector[State[?] { type Owner = O }]): DynamicBuilder[K, O] =
    DynamicBuilder(d.copy(reads = d.reads ++ ss.asInstanceOf[Vector[State[?]^{}]].map(_.core)))
  def writes(ss: Vector[State[?] { type Owner = O }]): DynamicBuilder[K, O] =
    DynamicBuilder(d.copy(writes = d.writes ++ ss.asInstanceOf[Vector[State[?]^{}]].map(_.core)))
  def named(n: String): DynamicBuilder[K, O] = DynamicBuilder(d.copy(label = Some(n)))
  def uses[V](using k: Uses.Kind[V]): DynamicBuilder[K, O] = DynamicBuilder(d.copy(uses = d.uses + k.kind))
  def throwing: DynamicBuilder[K, O] = DynamicBuilder(d.copy(throwing = true))
  def withPhysicalTime: DynamicBuilder[Physical, O] = DynamicBuilder(d.copy(physical = true))

  /** The body; it may also use `Io` and `Rng` (checked at run time). */
  inline def apply(body: (Context[K], Uses[Io & Rng]) ?=> Unit): DynamicReaction =
    make(body, BodyCheck.inspect[(Context[K], Uses[Io & Rng]) ?=> Unit](body))

  private[cap] def make(body: (Context[K], Uses[Io & Rng]) ?=> Unit, code: String): DynamicReaction =
    val run: ReactionContext => Unit = rc => body(using Decl.live[Context[K]](rc), Decl.live[Uses[Io & Rng]](rc))
    DynamicReaction(d.registerDynamic(Body.Imperative(run.unsafeAssumePure, code)))

  /** A pure body (see [[ReactionBuilder.pure]]). */
  inline def pure(body: Context[K] ?=> Effects): DynamicReaction =
    makePure(body, BodyCheck.inspect[Context[K] ?=> Effects](body))

  private[cap] def makePure(body: Context[K] ?=> Effects, code: String): DynamicReaction =
    val run: reactors.View => reactors.Effects[Any] = v =>
      body(using Decl.live[Context[K]](v.asInstanceOf[ReactionContext])).core
    DynamicReaction(d.registerDynamic(Body.Pure(run.unsafeAssumePure, code)))

  /** A mutation body (see [[MutationBuilder]]), checked at run time. */
  inline def mutation(body: (Ctx, Mut) ?=> Unit): DynamicReaction =
    makeMutation(body, BodyCheck.inspect[(Ctx, Mut) ?=> Unit](body))

  private[cap] def makeMutation(body: (Ctx, Mut) ?=> Unit, code: String): DynamicReaction =
    val run: ReactionContext => Unit = rc => body(using Decl.live[Ctx](rc), Decl.live[Mut](rc))
    DynamicReaction(d.registerDynamic(Body.Mutate(run.unsafeAssumePure, code)))

  def declared: DynamicReaction = DynamicReaction(d.registerDynamic(Body.Empty))

/** A reaction of a [[DynamicBuilder]]. */
@caps.assumeSafe
final class DynamicReaction private[cap] (private[cap] val core: reactors.Reaction):
  inline def deadline(d: Duration)(handler: (PhysicalCtx, Uses[Io & Rng]) ?=> Unit): DynamicReaction =
    setDeadline(d, handler, BodyCheck.inspect[(PhysicalCtx, Uses[Io & Rng]) ?=> Unit](handler))
  private[cap] def setDeadline(d: Duration, handler: (PhysicalCtx, Uses[Io & Rng]) ?=> Unit, code: String): DynamicReaction =
    val run: ReactionContext => Unit = rc => handler(using Decl.live[PhysicalCtx](rc), Decl.live[Uses[Io & Rng]](rc))
    val _ = core.setDeadline(reactors.Deadline(d, Some(Body.Imperative(run.unsafeAssumePure, code))))
    this
  def deadlineHint(d: Duration): DynamicReaction =
    val _ = core.deadlineHint(d)
    this
  def deadlineFault(d: Duration): DynamicReaction =
    val _ = core.deadlineFault(d)
    this
  def withLfSource(field: String, source: String): DynamicReaction =
    val _ = core.withLfSource(field, source)
    this
  def name: String = core.fqn
