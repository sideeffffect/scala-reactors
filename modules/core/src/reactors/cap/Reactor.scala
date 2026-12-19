package reactors.cap

import language.experimental.captureChecking

import caps.unsafe.unsafeAssumePure

import reactors.{Body, Duration, PhysicalHandle, Policy, ReactionContext, Strategy, TypeName, ValName}

/** The core reactor behind a capability-style [[Reactor]]: the engine, the assembly and the
  * runtimes see this one. It forwards the protected declarations of [[reactors.Reactor]].
  */
private[cap] final class Shell(cls: String) extends reactors.Reactor:
  override def className: String = cls
  def mkInput[T](n: String, t: String): reactors.Port[T] = inputNamed[T](n, t)
  def mkOutput[T](n: String, t: String): reactors.Port[T] = outputNamed[T](n, t)
  def mkTimer(n: String, offset: Duration, period: Option[Duration]): reactors.Timer =
    timerNamed(n, offset, period)
  def mkAction[T](
      n: String,
      physical: Boolean,
      minDelay: Duration,
      minSpacing: Option[Duration],
      policy: Policy,
      t: String
  ): reactors.Action[T] = actionNamed[T](n, physical, minDelay, minSpacing, policy, t)
  def mkState[T](n: String, init: () -> T, reset: Boolean, t: String): reactors.State[T] =
    stateNamed[T](n, init, reset, t, "")
  def mkMode(n: String, initial: Boolean): reactors.Mode = modeNamed(n, initial)
  def mkSetMode(m: Option[reactors.Mode]): Unit = declareInMode(m)
  def mkChild(n: String, r: Shell): Unit =
    val _ = childNamed(n, r)
  def mkEnclave(n: String, r: Shell, maxwait: Option[Duration]): Unit =
    val _ = enclaveNamed(n, r, maxwait)
  def mkSupervisor(n: String, cs: Vector[Shell], s: Strategy): reactors.Supervisor =
    superviseNamed(n, cs, s)
  def mkConnect(
      from: reactors.Port[?],
      to: reactors.Port[?],
      after: Option[Duration],
      physical: Boolean
  ): Unit =
    val _ = connectDynamic(Vector(from), Vector(to), iterated = false, after, physical)
  def mkWatchdog(
      n: String,
      timeout: Duration,
      effects: Vector[reactors.EffectRef],
      handler: Body
  ): reactors.Watchdog = watchdogWith(n, timeout, effects, handler)
  def mkReaction(
      label: Option[String],
      t: Vector[reactors.TriggerRef],
      s: Vector[reactors.SourceRef],
      e: Vector[reactors.EffectRef],
      b: Body
  ): reactors.Reaction = addReaction(label, t, s, e, b)

/** Base class of a reactor in the capability DSL. Every element (port, action, timer, state,
  * mode, watchdog) is a capability of its own, fresh per reactor, and a reaction body may use only
  * the elements its builder declares: an undeclared read or write, and any use of another
  * reactor's state, is a capture-checking error.
  *
  * A body cannot call a method of its reactor (it would capture the whole reactor): put helpers
  * in the companion object or in a pure function `val`.
  */
@caps.assumeSafe
abstract class Reactor extends caps.Mutable:
  private[cap] val core: Shell = Shell(getClass.getSimpleName.stripSuffix("$"))

  val startup: Builtin^ = Builtin(core.startup)
  val shutdown: Builtin^ = Builtin(core.shutdown)

  def name: String = core.fqn

  // Elements

  protected def input[T](using n: ValName, t: TypeName[T]): Input[T]^ =
    Input(core.mkInput[T](n.value, t.value))
  protected def output[T](using n: ValName, t: TypeName[T]): Output[T]^ =
    Output(core.mkOutput[T](n.value, t.value))
  protected def timer(offset: Duration = Duration.Zero, period: Duration = Duration.Zero)(using
      n: ValName
  ): Timer^ = Timer(core.mkTimer(n.value, offset, Option.when(!period.isZero)(period)))
  protected def logicalAction[T](
      minDelay: Duration = Duration.Zero,
      minSpacing: Option[Duration] = None,
      policy: Policy = Policy.Defer
  )(using n: ValName, t: TypeName[T]): LogicalAction[T]^ =
    LogicalAction(core.mkAction[T](n.value, false, minDelay, minSpacing, policy, t.value))
  protected def physicalAction[T](
      minDelay: Duration = Duration.Zero,
      minSpacing: Option[Duration] = None,
      policy: Policy = Policy.Defer
  )(using n: ValName, t: TypeName[T]): PhysicalAction[T]^ =
    PhysicalAction(core.mkAction[T](n.value, true, minDelay, minSpacing, policy, t.value))

  /** State with initial value `init` (evaluated once; `reset`: again on a reset transition into
    * its mode). A body declares it with `reads` or `writes`.
    */
  protected def state[T](init: T, reset: Boolean = false)(using n: ValName, t: TypeName[T]): State.Of[T, this.type]^ =
    val v = init.unsafeAssumePure
    new State[T](core.mkState[T](n.value, () => v, reset, t.value)) { type Owner = Reactor.this.type }

  protected def mode(using n: ValName): Mode^ = Mode(core.mkMode(n.value, initial = false))
  protected def initialMode(using n: ValName): Mode^ = Mode(core.mkMode(n.value, initial = true))

  /** Declarations from here on belong to mode `m`, until the next `inMode` or [[noMode]]. A
    * statement, not a block: declarations in a closure would see their elements read-only.
    */
  protected def inMode(m: Mode^): Unit = core.mkSetMode(Some(m.core))

  /** Declarations from here on belong to no mode. */
  protected def noMode(): Unit = core.mkSetMode(None)

  /** LF `watchdog w(timeout)`: declare the handler's effects and state, then the handler. */
  protected def watchdog(timeout: Duration)(using n: ValName): WatchdogBuilder[{}, Reactor.this.type] =
    WatchdogBuilder(core, n.value, timeout, Vector.empty)

  // Hierarchy

  protected def child[R <: Reactor](r: R^)(using n: ValName): R^{r} =
    core.mkChild(n.value, r.core)
    r

  /** LF `@enclave c = new R()`: the child runs in its own enclave. */
  protected def enclave[R <: Reactor](r: R^)(using n: ValName): R^{r} =
    core.mkEnclave(n.value, r.core, None)
    r

  /** LF `@enclave @maxwait(d) c = new R()`. */
  protected def enclave[R <: Reactor](r: R^, maxwait: Duration)(using n: ValName): R^{r} =
    core.mkEnclave(n.value, r.core, Some(maxwait))
    r

  /** Supervises children of this reactor (see [[reactors.Strategy]]). */
  protected def supervise(strategy: Strategy, c1: Reactor^)(using n: ValName): Supervisor^ =
    Supervisor(core.mkSupervisor(n.value, Vector(c1.core), strategy))
  protected def supervise(strategy: Strategy, c1: Reactor^, c2: Reactor^)(using n: ValName): Supervisor^ =
    Supervisor(core.mkSupervisor(n.value, Vector(c1.core, c2.core), strategy))
  protected def supervise(strategy: Strategy, c1: Reactor^, c2: Reactor^, c3: Reactor^)(using
      n: ValName
  ): Supervisor^ = Supervisor(core.mkSupervisor(n.value, Vector(c1.core, c2.core, c3.core), strategy))

  protected def connect[T](from: Port[? <: T]^, to: Port[T]^): Unit =
    core.mkConnect(from.core, to.core, None, physical = false)
  protected def connect[T](from: Port[? <: T]^, to: Port[T]^, after: Duration): Unit =
    core.mkConnect(from.core, to.core, Some(after), physical = false)
  protected def connectPhysical[T](from: Port[? <: T]^, to: Port[T]^): Unit =
    core.mkConnect(from.core, to.core, None, physical = true)

  // Reactions

  private def decl(ts: reactors.TriggerRef*): Decl =
    Decl(core, ts.toVector, Vector.empty, Vector.empty, None, false, false, Set.empty)

  protected def reaction(t1: Trigger^): ReactionBuilder[{t1.rd}, Logical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl(t1.triggerRef))
  protected def reaction(t1: Trigger^, t2: Trigger^): ReactionBuilder[{t1.rd, t2.rd}, Logical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl(t1.triggerRef, t2.triggerRef))
  protected def reaction(t1: Trigger^, t2: Trigger^, t3: Trigger^): ReactionBuilder[{t1.rd, t2.rd, t3.rd}, Logical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl(t1.triggerRef, t2.triggerRef, t3.triggerRef))
  protected def reaction(t1: Trigger^, t2: Trigger^, t3: Trigger^, t4: Trigger^): ReactionBuilder[{t1.rd, t2.rd, t3.rd, t4.rd}, Logical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl(t1.triggerRef, t2.triggerRef, t3.triggerRef, t4.triggerRef))

  /** A reaction whose body may also read physical time (typically triggered by a physical
    * action).
    */
  protected def physicalReaction(t1: Trigger^): ReactionBuilder[{t1.rd}, Physical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl(t1.triggerRef).copy(physical = true))
  protected def physicalReaction(t1: Trigger^, t2: Trigger^): ReactionBuilder[{t1.rd, t2.rd}, Physical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl(t1.triggerRef, t2.triggerRef).copy(physical = true))

  /** An outside source of events for physical action `a`: at startup, `start` runs once on its
    * own daemon thread, outside every reaction, and schedules `a` through the handle.
    */
  protected def physicalSource[T](a: PhysicalAction[T]^{})(start: PhysicalHandle[T] -> Unit): Unit =
    val ac = a.core
    val run: ReactionContext -> Unit = c =>
      val h = c.physicalHandle(ac)
      val t = Thread(() => start(h), s"${ac.fqn}-source")
      t.setDaemon(true)
      t.start()
    val _ = core.mkReaction(None, Vector(core.startup), Vector.empty, Vector(ac), Body.Imperative(run, ""))

@caps.assumeSafe
object Reactor:

  /** The core reactor of `r`, for [[reactors.Assembly]] and the runtimes. */
  def toCore(r: Reactor^): reactors.Reactor = r.core
