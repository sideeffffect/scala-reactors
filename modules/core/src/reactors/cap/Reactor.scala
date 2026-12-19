package reactors.cap

import language.experimental.captureChecking

import caps.unsafe.unsafeAssumePure

import reactors.{Body, Duration, PhysicalHandle, Policy, ReactionContext, Strategy, TypeName, ValName, Warning}

/** The core reactor behind a capability-style [[Reactor]]: the engine, the assembly and the
  * runtimes see this one. It forwards the protected declarations of [[reactors.Reactor]].
  */
private[cap] trait ShellOps extends reactors.Reactor:
  private[cap] var clsName: String = ""
  private[cap] var tparams: Vector[String] = Vector.empty
  override def className: String = clsName
  override def typeParams: Vector[String] = tparams
  // `Program.of` consumes the reactor: nothing declares after assembly (compile-time).
  override private[reactors] def frozenStatically: Boolean = true
  def mkInput[T](n: String, t: String): reactors.Port[T] = inputNamed[T](n, t)
  def mkOutput[T](n: String, t: String): reactors.Port[T] = outputNamed[T](n, t)
  def mkMulti[T](n: String, t: String, input: Boolean, width: Int, src: String): reactors.MultiPort[T] =
    multiportNamed[T](n, t, input, width, src).asInstanceOf[reactors.MultiPort[T]]
  def mkBank(n: String, ms: Vector[ShellOps]): reactors.Bank[ShellOps] =
    bankNamed[ShellOps](n, ms.size)(ms(_))
  def mkEnclaveBank(n: String, ms: Vector[ShellOps], maxwait: Option[Duration]): reactors.Bank[ShellOps] =
    enclaveBankNamed[ShellOps](n, ms.size, maxwait)(ms(_))

  /** The port or multiport `n` of this reactor, as its channels. */
  def portSetNamed(n: String, input: Boolean): reactors.PortSet[?] =
    decls.collectFirst {
      case reactors.Decl.PortDecl(p: reactors.Port[?]) if p.name == n && p.isInput == input      => p
      case reactors.Decl.PortDecl(p: reactors.MultiPort[?]) if p.name == n && p.isInput == input => p
    }.getOrElse(throw reactors.ReactorError(s"$fqn has no ${if input then "input" else "output"} $n"))
  def portNamed(n: String, input: Boolean): reactors.Port[?] = portSetNamed(n, input) match
    case p: reactors.Port[?] => p
    case _                   => throw reactors.ReactorError(s"$fqn.$n is a multiport")
  def watchdogNamed(n: String): reactors.Watchdog =
    decls.collectFirst {
      case reactors.Decl.WatchdogDecl(w) if w.name == n => w
    }.getOrElse(throw reactors.ReactorError(s"$fqn has no watchdog $n"))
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
  def mkState[T](n: String, init: () -> T, reset: Boolean, t: String, src: String): reactors.State[T] =
    stateNamed[T](n, init, reset, t, src)
  def mkParam[T](n: String, t: String, v: T, src: String): T = paramNamed(n, t, v, src)
  def mkMode(n: String, initial: Boolean): reactors.Mode = modeNamed(n, initial)
  def mkSetMode(m: Option[reactors.Mode]): Unit = declareInMode(m)
  def mkChild(n: String, r: ShellOps): Unit =
    val _ = childNamed(n, r)
  def mkEnclave(n: String, r: ShellOps, maxwait: Option[Duration]): Unit =
    val _ = enclaveNamed(n, r, maxwait)
  def mkSupervisor(n: String, cs: Vector[ShellOps], s: Strategy): reactors.Supervisor =
    superviseNamed(n, cs, s)
  def mkConnect(
      from: Vector[reactors.PortSet[?]],
      to: Vector[reactors.PortSet[?]],
      iterated: Boolean,
      after: Option[Duration],
      physical: Boolean,
      allow: Set[Warning]
  ): reactors.Connection = connectDynamic(from, to, iterated, after, physical, allow)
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
  def mkMethod(n: String, args: Vector[(String, String)], ret: Option[String], body: String, const: Boolean): Unit =
    method(n, args, ret, body, const)
  def mkPreamble(code: String): Unit = preamble(code)

private[cap] final class Shell extends reactors.Reactor, ShellOps

private[cap] final class FedShell(c: reactors.Coordination, h: reactors.Host)
    extends reactors.Federation(c, h),
      ShellOps:
  def mkFederate(n: String, r: ShellOps, spec: reactors.FederateSpec): Unit =
    r.markFederate(spec)
    val _ = childNamed(n, r)

/** Base class of a reactor in the capability DSL. Every element (port, action, timer, state,
  * mode, watchdog) is a capability of its own, fresh per reactor, and a reaction body may use only
  * the elements its builder declares: an undeclared read or write, and any use of another
  * reactor's state, is a capture-checking error.
  *
  * A body cannot call a method of its reactor (it would capture the whole reactor): put helpers
  * in the companion object or in a pure function `val`.
  *
  * The `...Named` declarations take explicit names and LF metadata, for generated code (LF).
  */
@caps.assumeSafe
abstract class Reactor(mkCore: () -> ShellOps = Reactor.plain) extends caps.Mutable:
  private[cap] val core: ShellOps =
    val c = mkCore()
    c.clsName = getClass.getSimpleName.stripSuffix("$")
    c.tparams = typeParams
    c

  /** Sets the LF class name of this reactor (default: the Scala class name), for programs built
    * from data that share one Scala class.
    */
  protected update def lfClassName(n: String): Unit = core.clsName = n

  /** LF type parameters, for export (generated code overrides it with constants). */
  def typeParams: Vector[String] = Vector.empty

  val startup: Builtin^ = Builtin(core.startup)
  val shutdown: Builtin^ = Builtin(core.shutdown)

  /** LF `reset`: triggers when the enclosing mode is entered with a reset transition. */
  val reset: Builtin^ = Builtin(core.reset)

  def name: String = core.fqn

  /** The index of this reactor in its bank (LF `bank_index`), for tools and tests. A body takes
    * the index as a constructor parameter instead (`bank(n)(i => R(i))`), as generated code does.
    */
  def bankIndex: Option[Int] = core.bankIndex

  // Elements

  protected def input[T](using n: ValName, t: TypeName[T]): Input[T]^ = inputNamed[T](n.value, t.value)
  protected def output[T](using n: ValName, t: TypeName[T]): Output[T]^ = outputNamed[T](n.value, t.value)
  protected def inputNamed[T](name: String, typeName: String): Input[T]^ = Input(core.mkInput[T](name, typeName))
  protected def outputNamed[T](name: String, typeName: String): Output[T]^ =
    Output(core.mkOutput[T](name, typeName))
  protected def timer(offset: Duration = Duration.Zero, period: Duration = Duration.Zero)(using
      n: ValName
  ): Timer^ = timerNamed(n.value, offset, Option.when(!period.isZero)(period))
  protected def timerNamed(name: String, offset: Duration, period: Option[Duration]): Timer^ =
    Timer(core.mkTimer(name, offset, period))
  protected def logicalAction[T](
      minDelay: Duration = Duration.Zero,
      minSpacing: Option[Duration] = None,
      policy: Policy = Policy.Defer
  )(using n: ValName, t: TypeName[T]): LogicalAction[T]^ =
    logicalActionNamed[T](n.value, minDelay, minSpacing, policy, t.value)
  protected def physicalAction[T](
      minDelay: Duration = Duration.Zero,
      minSpacing: Option[Duration] = None,
      policy: Policy = Policy.Defer
  )(using n: ValName, t: TypeName[T]): PhysicalAction[T]^ =
    physicalActionNamed[T](n.value, minDelay, minSpacing, policy, t.value)
  protected def logicalActionNamed[T](
      name: String,
      minDelay: Duration,
      minSpacing: Option[Duration],
      policy: Policy,
      typeName: String
  ): LogicalAction[T]^ =
    LogicalAction(core.mkAction[T](name, false, minDelay, minSpacing, policy, typeName))
  protected def physicalActionNamed[T](
      name: String,
      minDelay: Duration,
      minSpacing: Option[Duration],
      policy: Policy,
      typeName: String
  ): PhysicalAction[T]^ =
    PhysicalAction(core.mkAction[T](name, true, minDelay, minSpacing, policy, typeName))

  /** State with initial value `init` (evaluated once; `reset`: again on a reset transition into
    * its mode). A body declares it with `reads` or `writes`.
    */
  protected def state[T](init: T, reset: Boolean = false)(using n: ValName, t: TypeName[T]): State.Of[T, this.type]^ =
    val v = init.unsafeAssumePure
    stateNamed[T](n.value, () => v, reset, t.value, String.valueOf(v))

  /** State with an initializer evaluated at every start (and reset): for generated code. */
  protected def stateNamed[T](
      name: String,
      init: () -> T,
      reset: Boolean,
      typeName: String,
      initSource: String
  ): State.Of[T, this.type]^ =
    new State[T](core.mkState[T](name, init, reset, typeName, initSource)) { type Owner = Reactor.this.type }

  /** Records a constructor parameter for LF export and returns its value. */
  protected def paramNamed[T](name: String, typeName: String, value: T, defaultSource: String): T =
    core.mkParam(name, typeName, value.unsafeAssumePure, defaultSource)
    value

  protected def mode(using n: ValName): Mode^ = modeNamed(n.value, initial = false)
  protected def initialMode(using n: ValName): Mode^ = modeNamed(n.value, initial = true)
  protected def modeNamed(name: String, initial: Boolean): Mode^ = Mode(core.mkMode(name, initial))

  /** Declarations from here on belong to mode `m`, until the next `inMode` or [[noMode]]. A
    * statement, not a block: declarations in a closure would see their elements read-only.
    */
  protected def inMode(m: Mode^): Unit = core.mkSetMode(Some(m.core))

  /** Declarations from here on belong to no mode. */
  protected def noMode(): Unit = core.mkSetMode(None)

  /** LF `watchdog w(timeout)`: declare the handler's effects and state, then the handler. */
  protected def watchdog(timeout: Duration)(using n: ValName): WatchdogBuilder[{}, Reactor.this.type] =
    watchdogNamed(n.value, timeout)
  protected def watchdogNamed(name: String, timeout: Duration): WatchdogBuilder[{}, Reactor.this.type] =
    WatchdogBuilder(core, name, timeout, Vector.empty)

  // Hierarchy

  protected def child[R <: Reactor](r: R^)(using n: ValName): R^{r} = childNamed(n.value, r)
  protected def childNamed[R <: Reactor](name: String, r: R^): R^{r} =
    core.mkChild(name, r.core)
    r

  /** LF `@enclave c = new R()`: the child runs in its own enclave. */
  protected def enclave[R <: Reactor](r: R^)(using n: ValName): R^{r} = enclaveNamed(n.value, r)

  /** LF `@enclave @maxwait(d) c = new R()`. */
  protected def enclave[R <: Reactor](r: R^, maxwait: Duration)(using n: ValName): R^{r} =
    enclaveNamed(n.value, r, Some(maxwait))
  protected def enclaveNamed[R <: Reactor](name: String, r: R^, maxwait: Option[Duration] = None): R^{r} =
    core.mkEnclave(name, r.core, maxwait)
    r

  /** Supervises children of this reactor (see [[reactors.Strategy]]). */
  protected def supervise(strategy: Strategy, c1: Reactor^)(using n: ValName): Supervisor^ =
    Supervisor(core.mkSupervisor(n.value, Vector(c1.core), strategy))
  protected def supervise(strategy: Strategy, c1: Reactor^, c2: Reactor^)(using n: ValName): Supervisor^ =
    Supervisor(core.mkSupervisor(n.value, Vector(c1.core, c2.core), strategy))
  protected def supervise(strategy: Strategy, c1: Reactor^, c2: Reactor^, c3: Reactor^)(using
      n: ValName
  ): Supervisor^ = Supervisor(core.mkSupervisor(n.value, Vector(c1.core, c2.core, c3.core), strategy))

  /** Supervises `children` (LF `@supervise`: `Vector(a) ++ b.members`). */
  protected def superviseNamed(name: String, children: Vector[Reactor], strategy: Strategy): Supervisor^ =
    Supervisor(core.mkSupervisor(name, children.asInstanceOf[Vector[Reactor^{}]].map(_.core), strategy))


  /** LF `from -> to`. Ports, multiports and bank ports; the value types match. The assembly checks
    * direction, hierarchy and width. `allow`: the warnings this connection may cause (LF `@allow`).
    */
  protected def connect[T](from: Ports[? <: T]^, to: Ports[T]^): reactors.Connection =
    conn(Vector(from.portSet), Vector(to.portSet), false, None, false, Set.empty)
  protected def connect[T](from: Ports[? <: T]^, to: Ports[T]^, allow: Set[Warning]): reactors.Connection =
    conn(Vector(from.portSet), Vector(to.portSet), false, None, false, allow)
  protected def connect[T](from: Ports[? <: T]^, to: Ports[T]^, after: Duration): reactors.Connection =
    conn(Vector(from.portSet), Vector(to.portSet), false, Some(after), false, Set.empty)
  protected def connect[T](
      from: Ports[? <: T]^,
      to: Ports[T]^,
      after: Duration,
      allow: Set[Warning]
  ): reactors.Connection =
    conn(Vector(from.portSet), Vector(to.portSet), false, Some(after), false, allow)

  /** LF `from ~> to`: the tag comes from physical time at delivery. */
  protected def connectPhysical[T](
      from: Ports[? <: T]^,
      to: Ports[T]^,
      allow: Set[Warning] = Set.empty
  ): reactors.Connection =
    conn(Vector(from.portSet), Vector(to.portSet), false, None, true, allow)

  /** LF `(from)+ -> to`: repeat the left side to fill the right side. */
  protected def broadcast[T](
      from: Ports[? <: T]^,
      to: Ports[T]^,
      allow: Set[Warning] = Set.empty
  ): reactors.Connection =
    conn(Vector(from.portSet), Vector(to.portSet), true, None, false, allow)

  /** LF `a, b -> c, d` (and its `+`, `after` and `~>` forms): lists of ports, paired channel by
    * channel. Types are checked by the assembly.
    */
  protected def connectAll(
      from: Vector[Ports[?]],
      to: Vector[Ports[?]],
      iterated: Boolean,
      after: Option[Duration],
      physical: Boolean,
      allow: Set[Warning] = Set.empty
  ): reactors.Connection = conn(from.asInstanceOf[Vector[Ports[?]^{}]].map(_.portSet), to.asInstanceOf[Vector[Ports[?]^{}]].map(_.portSet), iterated, after, physical, allow)

  private def conn(
      from: Vector[reactors.PortSet[?]],
      to: Vector[reactors.PortSet[?]],
      iterated: Boolean,
      after: Option[Duration],
      physical: Boolean,
      allow: Set[Warning]
  ): reactors.Connection = core.mkConnect(from, to, iterated, after, physical, allow)

  // Multiports and banks

  /** LF `input[width] name: T`. [[Multiport.split2]] gives one capability per channel. */
  protected def multiInput[T](width: Int)(using n: ValName, t: TypeName[T]): MultiInput[T]^ =
    multiInputNamed[T](n.value, t.value, width, width.toString)

  /** LF `output[width] name: T`. */
  protected def multiOutput[T](width: Int)(using n: ValName, t: TypeName[T]): MultiOutput[T]^ =
    multiOutputNamed[T](n.value, t.value, width, width.toString)
  protected def multiInputNamed[T](name: String, typeName: String, width: Int, widthSource: String): MultiInput[T]^ =
    MultiInput(core.mkMulti[T](name, typeName, input = true, width, widthSource), Vector.empty)
  protected def multiOutputNamed[T](name: String, typeName: String, width: Int, widthSource: String): MultiOutput[T]^ =
    MultiOutput(core.mkMulti[T](name, typeName, input = false, width, widthSource), Vector.empty)

  /** LF `name = new[width] R()`: `make(i)` builds member `i` (its `bank_index`). The bank's ports
    * are [[Bank.inputs]] and [[Bank.outputs]]; split them for one capability per member.
    */
  protected def bank[R <: Reactor](width: Int)(make: Int => R^)(using n: ValName): Bank^ =
    bankNamed(n.value, width)(make)
  protected def bankNamed[R <: Reactor](name: String, width: Int)(make: Int => R^): Bank^ =
    val ms = Vector.tabulate(width)(i => make(i).unsafeAssumePure)
    Bank(core.mkBank(name, ms.map(_.core)), ms.asInstanceOf[Vector[Reactor^{}]])

  /** LF `@enclave @maxwait(d) b = new[n] R()`: every member is an enclave. */
  protected def enclaveBankNamed[R <: Reactor](name: String, width: Int, maxwait: Option[Duration] = None)(
      make: Int => R^
  ): Bank^ =
    val ms = Vector.tabulate(width)(i => make(i).unsafeAssumePure)
    Bank(core.mkEnclaveBank(name, ms.map(_.core), maxwait), ms.asInstanceOf[Vector[Reactor^{}]])

  // Parallel reactions

  // A group is named by the index of its first reaction (unique in the reactor).
  private def markPar(rs: reactors.Reaction*): Unit = rs.foreach(_.markPar(rs.head.index))

  /** These reactions may run in parallel: their footprints (what each declares) must be separate.
    * With `separationChecking`, an overlap is a compile error (System Capybara `par`); without
    * it, the assembly reports it. Separate reactions of one reactor share a level, so the engine
    * runs them at once (`RunConfig.workers`).
    */
  protected def par(r1: Reaction[?, ?]^, r2: Reaction[?, ?]^): Unit = markPar(r1.core, r2.core)
  protected def par(r1: Reaction[?, ?]^, r2: Reaction[?, ?]^, r3: Reaction[?, ?]^): Unit =
    markPar(r1.core, r2.core, r3.core)
  protected def par(r1: Reaction[?, ?]^, r2: Reaction[?, ?]^, r3: Reaction[?, ?]^, r4: Reaction[?, ?]^): Unit =
    markPar(r1.core, r2.core, r3.core, r4.core)

  // Reactions

  private def decl(ts: reactors.TriggerRef*): Decl =
    Decl(core, ts.toVector, Vector.empty, Vector.empty, None, false, false, Set.empty)

  /** A reaction without triggers (LF allows it; it never runs). */
  protected def reaction(): ReactionBuilder[{}, Logical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl())
  protected def reaction(t1: Trigger^): ReactionBuilder[{t1.rd}, Logical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl(t1.triggerRef))
  protected def reaction(t1: Trigger^, t2: Trigger^): ReactionBuilder[{t1.rd, t2.rd}, Logical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl(t1.triggerRef, t2.triggerRef))
  protected def reaction(t1: Trigger^, t2: Trigger^, t3: Trigger^): ReactionBuilder[{t1.rd, t2.rd, t3.rd}, Logical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl(t1.triggerRef, t2.triggerRef, t3.triggerRef))
  protected def reaction(t1: Trigger^, t2: Trigger^, t3: Trigger^, t4: Trigger^): ReactionBuilder[{t1.rd, t2.rd, t3.rd, t4.rd}, Logical, Any, Nothing, Reactor.this.type] =
    ReactionBuilder(decl(t1.triggerRef, t2.triggerRef, t3.triggerRef, t4.triggerRef))

  /** A reaction whose triggers are known only at run time (programs built from data): see
    * [[DynamicBuilder]]. The engine checks its accesses at run time.
    */
  protected def dynamicReaction(triggers: Vector[Trigger]): DynamicBuilder[Logical, Reactor.this.type] =
    DynamicBuilder(decl(triggers.asInstanceOf[Vector[Trigger^{}]].map(_.triggerRef)*))

  /** A dynamic reaction without triggers yet: add them with `trigger(t)`. */
  protected def dynamicReaction(): DynamicBuilder[Logical, Reactor.this.type] = DynamicBuilder(decl())

  /** A mutation (reactor-cpp style): a reaction that may create, delete and connect children
    * (see [[Mut]]). Declare what it may change with `changes`.
    */
  protected def mutation(t1: Trigger^): MutationBuilder[{t1.rd}, Any, Nothing, Reactor.this.type] =
    MutationBuilder(decl(t1.triggerRef))
  protected def mutation(t1: Trigger^, t2: Trigger^): MutationBuilder[{t1.rd, t2.rd}, Any, Nothing, Reactor.this.type] =
    MutationBuilder(decl(t1.triggerRef, t2.triggerRef))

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
  protected def physicalSource[T](a: PhysicalAction[T])(start: PhysicalHandle[T] -> Unit): Unit =
    val ac = a.core
    val run: ReactionContext -> Unit = c =>
      val h = c.physicalHandle(ac)
      val t = Thread(() => start(h), s"${ac.fqn}-source")
      t.setDaemon(true)
      t.start()
    val _ = core.mkReaction(None, Vector(core.startup), Vector.empty, Vector(ac), Body.Imperative(run, ""))

  // Target code kept only for LF export.

  /** Records an LF method; the generator puts its code in the companion object. */
  protected def method(
      name: String,
      args: Vector[(String, String)],
      returnType: Option[String],
      body: String,
      const: Boolean = false
  ): Unit = core.mkMethod(name, args, returnType, body, const)

  /** Records an LF preamble; the generator puts its code in the companion object. */
  protected def preamble(code: String): Unit = core.mkPreamble(code)

  /** Records the LF source of one field of a declared element, a child, a bank or a connection
    * (for example the period of a timer that is a parameter reference), for LF export.
    */
  protected def lfSource(element: Any^, field: String, source: String): Unit =
    val key: AnyRef = element.unsafeAssumePure match
      case e: Port[?]         => e.core
      case e: Multiport[?]    => e.core
      case e: Timer           => e.core
      case e: Action[?]       => e.core
      case e: Watchdog        => e.core
      case e: Supervisor      => e.core
      case e: State[?]        => e.core
      case e: Reaction[?, ?]  => e.core
      case b: Bank            => b.core.members.asInstanceOf[AnyRef]
      case f: Federate[?]     => f.core
      case r: Reactor         => r.core
      case c: reactors.Connection => c
      case other              => throw reactors.ReactorError(s"lfSource: unknown element $other")
    core.recordSource(key, field, source)

@caps.assumeSafe
object Reactor:
  private[cap] val plain: () -> ShellOps = () => Shell()

  /** The core reactor of `r`. */
  private[cap] def toCore(r: Reactor^): reactors.Reactor = r.core

/** A program ready to run: [[of]] consumes its main reactor, so (with `separationChecking`) no code
  * can use or change the reactor afterwards: the program is frozen at compile time.
  */
@caps.assumeSafe
final class Program private (private[cap] val main: ShellOps):

  /** The core reactor, for [[reactors.Assembly]] and the runtimes (`reactors.typelevel.Runtime`,
    * `reactors.zio.Runtime`).
    */
  def root: reactors.Reactor = main

@caps.assumeSafe
object Program:
  def of(consume main: Reactor^): Program = Program(main.core)

  /** The core reactor of a main reactor, for runtimes and tools that take one. */
  def root(consume main: Reactor^): reactors.Reactor = main.core

  /** The engine reactor of `x`: a reactor of this DSL or of the engine (reflection: tools and
    * tests that load a generated `program()`).
    */
  def coreOf(x: Any): reactors.Reactor = x match
    case r: reactors.Reactor => r
    case r                   => r.asInstanceOf[Reactor^{}].core

  /** The engine action of a physical action, for a driver outside the program (`Running.schedule`
    * of a runtime). Read-only: the driver schedules it from outside; reactions still need it as an
    * effect.
    */
  def actionOf[T](a: PhysicalAction[T]): reactors.Action[T] = a.core

  /** The engine action of a logical action: for tests that check that the engine refuses a
    * schedule from outside the program.
    */
  def logicalActionOf[T](a: LogicalAction[T]): reactors.Action[T] = a.core
