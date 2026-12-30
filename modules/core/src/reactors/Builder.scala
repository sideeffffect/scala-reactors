package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import scala.annotation.experimental
import scala.quoted.*

/** The state fields a reaction body may read (`val x` of its footprint type) and write (`def withX`),
  * recorded by [[ReactionBuilder.state]] for the engine.
  */
final case class Footprint(reads: Set[String], writes: Set[String]):
  /** The body may see field `n` (a field it only writes holds no other reaction's write). */
  private[reactors] def sees(n: String): Boolean = reads(n) || writes(n)

/** The state as a body with a footprint `F` sees it: some record type `T <: F[T]`, and no more. So
  * the body reads only the fields of `F`, its updaters return `T` again (a chained `withX` stays
  * inside `F`), and the only new states it can return are updates of the one it got.
  */
type Focused[F[_]] = Focused.focus.Of[F]

@caps.assumeSafe
object Focused:
  sealed trait Focus:
    type Of[F[_]] <: F[Of[F]]

  // The implementation is never seen: `Of` stays abstract through the type of the `val`.
  val focus: Focus = new Focus:
    type Of[F[_]] = Nothing

@caps.assumeSafe
object Footprint:
  /** The fields of a structural record type `F` (see [[Rec]]), a supertype of the state `S`. */
  inline def of[F, S]: Footprint = ${ ofImpl[F, S] }

  private def ofImpl[F: Type, S: Type](using Quotes): Expr[Footprint] =
    import quotes.reflect.*
    given CanEqual[Symbol, Symbol] = CanEqual.derived
    given CanEqual[TypeRepr, TypeRepr] = CanEqual.derived
    val rec = TypeRepr.of[Rec].typeSymbol
    def walk(t: TypeRepr): (Set[String], Set[String]) = t match
      case Refinement(parent, n, info) =>
        val (r, w) = walk(parent)
        info match
          case _: MethodType | _: PolyType =>
            if n.startsWith("with") && n.length > 4 then (r, w + n.substring(4)) else (r, w)
          case _ => (r + n, w)
      case AndType(a, b) =>
        val (r1, w1) = walk(a)
        val (r2, w2) = walk(b)
        (r1 ++ r2, w1 ++ w2)
      case tr: TypeRef if tr.typeSymbol == rec => (Set.empty, Set.empty)
      case tr: TypeRef                         =>
        val d = tr.dealias
        if d != tr then walk(d)
        else
          tr.qualifier.memberType(tr.typeSymbol) match
            case tb: TypeBounds => walk(tb.hi)
            case _              => report.errorAndAbort("state: cannot read the fields of the footprint")
      case tb: TypeBounds => walk(tb.hi)
      case other          =>
        val d = other.dealias.simplified
        if d != other then walk(d)
        else report.errorAndAbort("state: the footprint must be a structural Rec type")
    val (reads, updaters) = walk(TypeRepr.of[F])
    // `withX` updates field `x`, or `X` if the state has no `x` (as `Rec.applyDynamic`).
    val fields = walk(TypeRepr.of[S])._1
    val writes = updaters.map { u =>
      val lower = Character.toLowerCase(u.charAt(0)).toString + u.substring(1)
      if fields(lower) then lower
      else if fields(u) then u
      else report.errorAndAbort(s"state: with$u updates no field of the state")
    }
    '{ Footprint(${ Expr(reads) }, ${ Expr(writes) }) }

/** Immutable builder of a typed reaction: `Reaction[S].on(t).uses(u).effects(e) { (s, v) => ... }`.
  *
  * Each `on`, `uses` and `effects` (1 to 4 elements) returns a builder whose capture set `C` grows by
  * exactly its arguments; `effects` also grows `E`. The body is a pure function with capture set `C`
  * that returns `Effects^{E}`: an undeclared element in the body, or an effect on an element that
  * is not among the effects, does not compile. Arguments must be paths (fields of the reactor,
  * `m.reset`, `sup.faults`), so that the capture set names them.
  *
  * `F`: the state as the body sees it, `S` or [[Focused]] (see [[state]]). Checked exceptions: [[throws]]. Deadline and tardy
  * handlers see the whole state `S`. The builder registers nothing.
  */
@caps.assumeSafe
final class ReactionBuilder[S, F, C^, E^] private[reactors] (
    on: Vector[TriggerRef^{}],
    uses: Vector[SourceRef^{}],
    effs: Vector[EffectRef^{}],
    label: Option[String],
    mode: Option[Mode[?]^{}],
    footprint: Option[Footprint],
    deadline: Option[Deadline[S]],
    tardy: Option[Body[S]]
):
  /** Triggers: the body may use them. */
  def on(t1: TriggerRef^): ReactionBuilder[S, F, {C, t1}, E] =
    ReactionBuilder(on ++ Vector(Untracked(t1)), uses, effs, label, mode, footprint, deadline, tardy)
  def on(t1: TriggerRef^, t2: TriggerRef^): ReactionBuilder[S, F, {C, t1, t2}, E] =
    ReactionBuilder(on ++ Vector(Untracked(t1), Untracked(t2)), uses, effs, label, mode, footprint, deadline, tardy)
  def on(t1: TriggerRef^, t2: TriggerRef^, t3: TriggerRef^): ReactionBuilder[S, F, {C, t1, t2, t3}, E] =
    ReactionBuilder(on ++ Vector(Untracked(t1), Untracked(t2), Untracked(t3)), uses, effs, label, mode, footprint, deadline, tardy)
  def on(t1: TriggerRef^, t2: TriggerRef^, t3: TriggerRef^, t4: TriggerRef^): ReactionBuilder[S, F, {C, t1, t2, t3, t4}, E] =
    ReactionBuilder(on ++ Vector(Untracked(t1), Untracked(t2), Untracked(t3), Untracked(t4)), uses, effs, label, mode, footprint, deadline, tardy)
  /** The port `f` of every member of the static bank `b` (LF `b.p`): the body may use `b(i).p`. Its
    * capture set gets the whole bank; which ports of the bank it uses is checked at run time.
    */
  def on[R <: Reactor, T](b: Bank[R]^)(f: (r: R^) -> PortSet[T]^{r}): ReactionBuilder[S, F, {C, b}, E] =
    ReactionBuilder(on ++ Vector(Untracked(b.ports(f))), uses, effs, label, mode, footprint, deadline, tardy)
  /** Sources: the body may read them. */
  def uses(s1: SourceRef^): ReactionBuilder[S, F, {C, s1}, E] =
    ReactionBuilder(on, uses ++ Vector(Untracked(s1)), effs, label, mode, footprint, deadline, tardy)
  def uses(s1: SourceRef^, s2: SourceRef^): ReactionBuilder[S, F, {C, s1, s2}, E] =
    ReactionBuilder(on, uses ++ Vector(Untracked(s1), Untracked(s2)), effs, label, mode, footprint, deadline, tardy)
  def uses(s1: SourceRef^, s2: SourceRef^, s3: SourceRef^): ReactionBuilder[S, F, {C, s1, s2, s3}, E] =
    ReactionBuilder(on, uses ++ Vector(Untracked(s1), Untracked(s2), Untracked(s3)), effs, label, mode, footprint, deadline, tardy)
  def uses(s1: SourceRef^, s2: SourceRef^, s3: SourceRef^, s4: SourceRef^): ReactionBuilder[S, F, {C, s1, s2, s3, s4}, E] =
    ReactionBuilder(on, uses ++ Vector(Untracked(s1), Untracked(s2), Untracked(s3), Untracked(s4)), effs, label, mode, footprint, deadline, tardy)
  /** As `on(b)(f)`, for sources. */
  def uses[R <: Reactor, T](b: Bank[R]^)(f: (r: R^) -> PortSet[T]^{r}): ReactionBuilder[S, F, {C, b}, E] =
    ReactionBuilder(on, uses ++ Vector(Untracked(b.ports(f))), effs, label, mode, footprint, deadline, tardy)
  /** Effects: the body may use them and return effects on them. */
  def effects(e1: EffectRef^): ReactionBuilder[S, F, {C, e1}, {E, e1}] =
    ReactionBuilder(on, uses, effs ++ Vector(Untracked(e1)), label, mode, footprint, deadline, tardy)
  def effects(e1: EffectRef^, e2: EffectRef^): ReactionBuilder[S, F, {C, e1, e2}, {E, e1, e2}] =
    ReactionBuilder(on, uses, effs ++ Vector(Untracked(e1), Untracked(e2)), label, mode, footprint, deadline, tardy)
  def effects(e1: EffectRef^, e2: EffectRef^, e3: EffectRef^): ReactionBuilder[S, F, {C, e1, e2, e3}, {E, e1, e2, e3}] =
    ReactionBuilder(on, uses, effs ++ Vector(Untracked(e1), Untracked(e2), Untracked(e3)), label, mode, footprint, deadline, tardy)
  def effects(e1: EffectRef^, e2: EffectRef^, e3: EffectRef^, e4: EffectRef^): ReactionBuilder[S, F, {C, e1, e2, e3, e4}, {E, e1, e2, e3, e4}] =
    ReactionBuilder(on, uses, effs ++ Vector(Untracked(e1), Untracked(e2), Untracked(e3), Untracked(e4)), label, mode, footprint, deadline, tardy)

  /** As `on(b)(f)`, for effects. */
  def effects[R <: Reactor, T](b: Bank[R]^)(f: (r: R^) -> PortSet[T]^{r}): ReactionBuilder[S, F, {C, b}, {E, b}] =
    ReactionBuilder(on, uses, effs ++ Vector(Untracked(b.ports(f))), label, mode, footprint, deadline, tardy)

  /** A supervisor that a mutation body passes to `Mutation.supervise`: the body may use it. It adds
    * no dependency (a structural change, like a child port in `Mutation.connect`).
    */
  def supervises(s1: Supervisor^): ReactionBuilder[S, F, {C, s1}, E] =
    ReactionBuilder(on, uses, effs, label, mode, footprint, deadline, tardy)

  /** A static child (or a bank, or the child's reactor) that a mutation body deletes: the body may use it. It adds no
    * dependency, as [[supervises]].
    */
  def deletes(c1: Child[?]^): ReactionBuilder[S, F, {C, c1}, E] =
    ReactionBuilder(on, uses, effs, label, mode, footprint, deadline, tardy)
  def deletes(r1: Reactor^): ReactionBuilder[S, F, {C, r1}, E] =
    ReactionBuilder(on, uses, effs, label, mode, footprint, deadline, tardy)

  /** LF reaction name. */
  def named(n: String): ReactionBuilder[S, F, C, E] =
    ReactionBuilder(on, uses, effs, Some(n), mode, footprint, deadline, tardy)

  /** The reaction belongs to mode `m` of its reactor. */
  def inMode(m: Mode[?]^): ReactionBuilder[S, F, C, E] =
    ReactionBuilder(on, uses, effs, label, Some(Untracked(m)), footprint, deadline, tardy)

  /** Footprint: `state[X.Count]` for `type Count[S] = Rec { val count: Int; def withCount(c: Int): S
    * }`. The body sees the state as a [[Focused]] `T <: Count[T]` and returns a `T`: it reads only the
    * `val`s of `Count` and writes only the fields with a `withX`. A footprint without updaters is
    * read-only. The field names are recorded on the reaction.
    */
  inline def state[G[_]](using ev: S <:< G[S]): ReactionBuilder[S, Focused[G], C, E] =
    withFootprint[Focused[G]](Footprint.of[G[S], S])

  private[reactors] def withFootprint[F2](fp: Footprint): ReactionBuilder[S, F2, C, E] =
    ReactionBuilder(on, uses, effs, label, mode, Some(fp), deadline, tardy)

  /** The body may throw `X` (`saferExceptions`): it gets a `CanThrow[X]`. A throw is a fault, as
    * any exception. Experimental (as `CanThrow`); call it last, before the body.
    */
  @experimental
  def throws[X <: Exception](using t: TypeName[X]): ThrowingBuilder[S, F, C, E, X] =
    ThrowingBuilder(this, Vector(t.value))

  /** LF `deadline(d) {= handler =}`: the handler runs instead of the body when the deadline is
    * missed.
    */
  inline def deadline(d: Duration)(
      inline handler: (S, View) ->{C} (S, Effects^{E})
  ): ReactionBuilder[S, F, C, E] =
    withDeadline(Deadline(d, Some(handlerBody(handler, SourceText.of(handler)))))

  /** LF `deadline(d)` without a handler: a scheduling hint only. */
  def deadlineHint(d: Duration): ReactionBuilder[S, F, C, E] = withDeadline(Deadline(d, None))

  /** LF `deadline(d)` whose violation is a [[Fault.DeadlineMissed]] for the supervisor. */
  def deadlineFault(d: Duration): ReactionBuilder[S, F, C, E] =
    withDeadline(Deadline(d, None, fault = true))

  private[reactors] def withDeadline(d: Deadline[S]): ReactionBuilder[S, F, C, E] =
    ReactionBuilder(on, uses, effs, label, mode, footprint, Some(d), tardy)

  /** LF `tardy {= handler =}`: runs instead of the body for a tardy input. */
  inline def tardy(inline handler: (S, View) ->{C} (S, Effects^{E})): ReactionBuilder[S, F, C, E] =
    withTardy(handlerBody(handler, SourceText.of(handler)))

  private[reactors] def handlerBody(h: (S, View) ->{C} (S, Effects^{E}), code: String): Body[S] =
    // Checked at the call site (capture set and effects).
    Body.Pure[S](h.asInstanceOf[(S, View^) -> (S, Effects)], code)

  private[reactors] def withTardy(b: Body[S]): ReactionBuilder[S, F, C, E] =
    ReactionBuilder(on, uses, effs, label, mode, footprint, deadline, Some(b))

  /** The reaction with this body. */
  inline def apply(inline body: (F, View) ->{C} (F, Effects^{E})): Reaction[S] =
    pure(body, SourceText.of(body))

  /** A mutation with this body (LF `mutation`): it may also create, delete, connect and disconnect.
    * Its [[Mutation.effects]] must be on the declared effects.
    */
  inline def mutation(inline body: (F, View) ->{C} (F, Mutation[Any]^{E})): Reaction[S] =
    mutate(body, SourceText.of(body))

  // Bodies with their source text given, for generated code (LF `{= ... =}` as written): the
  // inline forms above record the text of the Scala lambda instead.

  /** As [[apply]]; `code`: the source text of the body. */
  def withCode(code: String)(body: (F, View) ->{C} (F, Effects^{E})): Reaction[S] =
    pure(body, code)

  /** As [[mutation]]; `code`: the source text of the body. */
  def mutationWithCode(code: String)(body: (F, View) ->{C} (F, Mutation[Any]^{E})): Reaction[S] =
    mutate(body, code)

  /** As [[deadline]]; `code`: the source text of the handler. */
  def deadlineWithCode(d: Duration, code: String)(
      handler: (S, View) ->{C} (S, Effects^{E})
  ): ReactionBuilder[S, F, C, E] =
    withDeadline(Deadline(d, Some(handlerBody(handler, code))))

  /** As [[tardy]]; `code`: the source text of the handler. */
  def tardyWithCode(code: String)(
      handler: (S, View) ->{C} (S, Effects^{E})
  ): ReactionBuilder[S, F, C, E] =
    withTardy(handlerBody(handler, code))

  /** Mutation only: ports of static children that the mutation may connect and disconnect. They join
    * the capture set of the body but are not triggers, sources or effects: feature 012 needs no
    * declaration for them (only an own output as a destination is a declared effect).
    */
  def connects(p1: PortSet[?]^): ReactionBuilder.Connecting[S, F, {C, p1}, E] =
    ReactionBuilder.Connecting(widen)
  def connects(p1: PortSet[?]^, p2: PortSet[?]^): ReactionBuilder.Connecting[S, F, {C, p1, p2}, E] =
    ReactionBuilder.Connecting(widen)
  def connects(p1: PortSet[?]^, p2: PortSet[?]^, p3: PortSet[?]^): ReactionBuilder.Connecting[S, F, {C, p1, p2, p3}, E] =
    ReactionBuilder.Connecting(widen)
  def connects(p1: PortSet[?]^, p2: PortSet[?]^, p3: PortSet[?]^, p4: PortSet[?]^): ReactionBuilder.Connecting[S, F, {C, p1, p2, p3, p4}, E] =
    ReactionBuilder.Connecting(widen)

  // This builder without its capture sets (phantom parameters), for `Connecting`.
  private def widen: ReactionBuilder[S, F, {}, {}] = this.asInstanceOf[ReactionBuilder[S, F, {}, {}]]

  /** LF reaction declaration without a body: it does nothing. */
  def declared: Reaction[S] = reaction(Vector.empty, Body.Empty[S]())

  private[reactors] def pure(body: (F, View) ->{C} (F, Effects^{E}), code: String): Reaction[S] =
    // Checked at the call site: the capture set and the effects. The kernel runs the body as a
    // plain function of the whole state (`S <: F`).
    reaction(Vector.empty, Body.Pure[S](body.asInstanceOf[(S, View^) -> (S, Effects)], code))

  private[reactors] def mutate(body: (F, View) ->{C} (F, Mutation[Any]^{E}), code: String): Reaction[S] =
    reaction(Vector.empty, Body.Mutate[S](body.asInstanceOf[(S, View^) -> (S, Mutation[Any])], code))

  private[reactors] def reaction(xs: Vector[String], b: Body[S]): Reaction[S] =
    new Reaction[S](on, uses, effs, label, mode, b, deadline, tardy, Map.empty, footprint, xs)

@caps.assumeSafe
object ReactionBuilder:
  private[reactors] def start[S]: ReactionBuilder[S, S, {}, {}] =
    ReactionBuilder(Vector.empty, Vector.empty, Vector.empty, None, None, None, None, None)

  /** A mutation builder after [[ReactionBuilder.connects]]: more ports, then the body. `C` and `E`
    * are phantom: the body is checked at the call site, then stored as a plain function.
    */
  final class Connecting[S, F, C^, E^] private[reactors] (b: ReactionBuilder[S, F, {}, {}]):
    def connects(p1: PortSet[?]^): Connecting[S, F, {C, p1}, E] = Connecting(b)
    def connects(p1: PortSet[?]^, p2: PortSet[?]^): Connecting[S, F, {C, p1, p2}, E] = Connecting(b)
    def connects(p1: PortSet[?]^, p2: PortSet[?]^, p3: PortSet[?]^): Connecting[S, F, {C, p1, p2, p3}, E] =
      Connecting(b)
    def connects(p1: PortSet[?]^, p2: PortSet[?]^, p3: PortSet[?]^, p4: PortSet[?]^): Connecting[S, F, {C, p1, p2, p3, p4}, E] =
      Connecting(b)

    /** The mutation with this body (see [[ReactionBuilder.mutation]]). */
    inline def mutation(inline body: (F, View) ->{C} (F, Mutation[Any]^{E})): Reaction[S] =
      mutationWithCode(SourceText.of(body))(body)

    /** As [[mutation]]; `code`: the source text of the body. */
    def mutationWithCode(code: String)(body: (F, View) ->{C} (F, Mutation[Any]^{E})): Reaction[S] =
      // Checked at the call site (capture set).
      b.mutate(body.asInstanceOf[(F, View^) -> (F, Mutation[Any])], code)

/** Immutable builder of a typed watchdog handler: `Watchdog(5.ms).handler[S].effects(a) { ... }`.
  * As [[ReactionBuilder]]: the handler may use only `uses` and `effects` and return effects only on
  * `effects`. The result is a copy of the watchdog with the handler and these effects.
  */
@caps.assumeSafe
final class WatchdogHandler[S, C^, E^] private[reactors] (
    watchdog: Watchdog^{},
    uses: Vector[SourceRef^{}],
    effs: Vector[EffectRef^{}]
):
  /** Sources: the handler may read them. */
  def uses(s1: SourceRef^): WatchdogHandler[S, {C, s1}, E] =
    WatchdogHandler(watchdog, uses ++ Vector(Untracked(s1)), effs)
  def uses(s1: SourceRef^, s2: SourceRef^): WatchdogHandler[S, {C, s1, s2}, E] =
    WatchdogHandler(watchdog, uses ++ Vector(Untracked(s1), Untracked(s2)), effs)
  def uses(s1: SourceRef^, s2: SourceRef^, s3: SourceRef^): WatchdogHandler[S, {C, s1, s2, s3}, E] =
    WatchdogHandler(watchdog, uses ++ Vector(Untracked(s1), Untracked(s2), Untracked(s3)), effs)
  def uses(s1: SourceRef^, s2: SourceRef^, s3: SourceRef^, s4: SourceRef^): WatchdogHandler[S, {C, s1, s2, s3, s4}, E] =
    WatchdogHandler(watchdog, uses ++ Vector(Untracked(s1), Untracked(s2), Untracked(s3), Untracked(s4)), effs)
  /** Effects: the handler may use them and return effects on them. */
  def effects(e1: EffectRef^): WatchdogHandler[S, {C, e1}, {E, e1}] =
    WatchdogHandler(watchdog, uses, effs ++ Vector(Untracked(e1)))
  def effects(e1: EffectRef^, e2: EffectRef^): WatchdogHandler[S, {C, e1, e2}, {E, e1, e2}] =
    WatchdogHandler(watchdog, uses, effs ++ Vector(Untracked(e1), Untracked(e2)))
  def effects(e1: EffectRef^, e2: EffectRef^, e3: EffectRef^): WatchdogHandler[S, {C, e1, e2, e3}, {E, e1, e2, e3}] =
    WatchdogHandler(watchdog, uses, effs ++ Vector(Untracked(e1), Untracked(e2), Untracked(e3)))
  def effects(e1: EffectRef^, e2: EffectRef^, e3: EffectRef^, e4: EffectRef^): WatchdogHandler[S, {C, e1, e2, e3, e4}, {E, e1, e2, e3, e4}] =
    WatchdogHandler(watchdog, uses, effs ++ Vector(Untracked(e1), Untracked(e2), Untracked(e3), Untracked(e4)))

  /** The watchdog with this handler. */
  inline def apply(inline handler: (S, View) ->{C} (S, Effects^{E})): Watchdog =
    build(handler, SourceText.of(handler))

  /** As [[apply]]; `code`: the source text of the handler (generated code). */
  def withCode(code: String)(handler: (S, View) ->{C} (S, Effects^{E})): Watchdog =
    build(handler, code)

  private[reactors] def build(h: (S, View) ->{C} (S, Effects^{E}), code: String): Watchdog =
    // Checked at the call site (capture set and effects).
    watchdog.withHandler(Body.Pure[S](h.asInstanceOf[(S, View^) -> (S, Effects)], code), effs)
