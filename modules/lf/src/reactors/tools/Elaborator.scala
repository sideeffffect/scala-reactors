package reactors.tools

import reactors.*
import reactors.lf as ast

import scala.collection.immutable.VectorMap

/** Values of LF parameters during elaboration. */
enum Value:
  case IntV(v: BigInt)
  case TimeV(d: Duration)
  case StrV(raw: String)
  case BoolV(v: Boolean)
  case FloatV(raw: String)

  /** Target code: opaque to LF. */
  case CodeV(code: String)
  case ListV(items: Vector[Value])

/** The elements of a [[DynReactor]] by LF name, in declaration order. Elaboration builds it in
  * steps (modes, children, ports, ...); each step returns a new value.
  */
final case class DynParts(
    ports: VectorMap[String, PortDecl[Any]] = VectorMap.empty,
    timers: VectorMap[String, Timer] = VectorMap.empty,
    actions: VectorMap[String, Action[Any]] = VectorMap.empty,
    watchdogs: VectorMap[String, Watchdog] = VectorMap.empty,
    supervisors: VectorMap[String, Supervisor] = VectorMap.empty,
    modes: VectorMap[String, Mode[Rec]] = VectorMap.empty,
    children: VectorMap[String, Child[DynReactor]] = VectorMap.empty,
    connections: Vector[Connection] = Vector.empty,
    reactions: Vector[Reaction[Rec]] = Vector.empty
):
  /** An action or the faults action of a supervisor, by name. */
  def action(n: String): Option[Action[?]] = actions.get(n).orElse(supervisors.get(n).map(_.faults))
  def hasAction(n: String): Boolean = actions.contains(n) || supervisors.contains(n)

/** A reactor built from an LF class at run time. Reaction bodies do nothing: the result has the
  * structure of the program (ports, connections, reactions, modes) for analysis and diagrams.
  * `mkReactions` gets this reactor: reactions refer to its `startup`, `shutdown` and `reset`.
  */
final class DynReactor(
    cls: ClassRef,
    val params: Map[String, Value],
    base: DynParts,
    mkReactions: DynReactor => Vector[Reaction[Rec]]
) extends Stateless:
  override def className: String = cls.name
  lazy val parts: DynParts = base.copy(reactions = mkReactions(this))
  override def inputs: Vector[PortDecl[?]] = parts.ports.values.filter(_.isInput).toVector
  override def outputs: Vector[PortDecl[?]] = parts.ports.values.filterNot(_.isInput).toVector
  override def timers: Vector[Timer] = parts.timers.values.toVector
  override def actions: Vector[Action[?]] = parts.actions.values.toVector
  override def watchdogs: Vector[Watchdog] = parts.watchdogs.values.toVector
  override def modes: Vector[Mode[Rec]] = parts.modes.values.toVector
  override def children: Vector[Child[Reactor]] = parts.children.values.toVector
  override def connections: Vector[Connection] = parts.connections
  override def reactions: Vector[Reaction[Rec]] = parts.reactions
  override def supervisors: Vector[Supervisor] = parts.supervisors.values.toVector

  /** A port of this reactor by LF name. */
  def port(n: String): Option[PortDecl[Any]] = base.ports.get(n)

object DynReactor:
  def builtin(r: Reactor, k: ast.Trigger): Builtin = k match
    case ast.Trigger.Shutdown => r.shutdown
    case ast.Trigger.Reset    => r.reset
    case _                    => r.startup

/** Builds runtime structure from LF classes. Collects diagnostics instead of failing early. The
  * diagnostics builder and the connection sites are local to one elaboration (a tool, not the
  * model): the reactors it returns are immutable. Private to `tools`: others use the pure functions
  * of the companion ([[Elaborator.linearize]], [[Elaborator.instantiate]],
  * [[Elaborator.assemble]]), which return the result with its diagnostics.
  */
private[tools] final class Elaborator(prog: LfProgram):
  private val diags = Vector.newBuilder[Diagnostic]
  private val sites = java.util.IdentityHashMap[Connection, (String, ast.Pos)]()

  def diagnostics: Vector[Diagnostic] = diags.result()

  /** File and position of the LF statement that made a connection. */
  def siteOf(c: Connection): Option[(String, ast.Pos)] = Option(sites.get(c))

  /** An assembly warning as a diagnostic at its LF statement (else at `file`, `pos`). */
  def diagnosticOf(w: AssemblyWarning, file: String, pos: ast.Pos): Diagnostic =
    val (f, p) = siteOf(w.connection).getOrElse(file -> pos)
    Diagnostic.warning(w.kind, w.message, f, p)

  private def err(msg: String, file: String, pos: ast.Pos): Unit =
    diags += Diagnostic(Severity.Error, msg, file, pos)
  private def warn(kind: Warning, msg: String, file: String, pos: ast.Pos): Unit =
    diags += Diagnostic.warning(kind, msg, file, pos)

  // Expressions

  def eval(e: ast.Expr, env: Map[String, Value]): Value = e match
    case ast.Expr.Lit(ast.Literal.Int(v))   => Value.IntV(v)
    case ast.Expr.Lit(ast.Literal.Str(s))   => Value.StrV(s)
    case ast.Expr.Lit(ast.Literal.Char(s))  => Value.StrV(s)
    case ast.Expr.Lit(ast.Literal.Float(s)) => Value.FloatV(s)
    case ast.Expr.Lit(b: ast.Literal.Bool)  => Value.BoolV(b.raw.equalsIgnoreCase("true"))
    case ast.Expr.TimeExpr(t) => timeOf(t).fold(Value.CodeV(t.toString))(Value.TimeV(_))
    case ast.Expr.ParamRef(n) => env.getOrElse(n, Value.CodeV(n))
    case ast.Expr.CodeExpr(c) => Value.CodeV(c.raw.trim)
    case ast.Expr.Braced(xs)  => Value.ListV(xs.map(eval(_, env)).toVector)
    case ast.Expr.Bracket(xs) => Value.ListV(xs.map(eval(_, env)).toVector)
    case ast.Expr.Paren(xs)   => Value.ListV(xs.map(eval(_, env)).toVector)

  def timeOf(t: ast.Time): Option[Duration] = t match
    case ast.Time.Interval(v, u) => Duration.of(v, u)
    case ast.Time.Forever        => Some(Duration.Forever)
    case ast.Time.Never          => Some(Duration.Never)

  private def time(e: ast.Expr, env: Map[String, Value], file: String, pos: ast.Pos): Duration =
    eval(e, env) match
      case Value.TimeV(d)          => d
      case Value.IntV(v) if v == 0 => Duration.Zero
      case Value.CodeV(c)          =>
        err(s"cannot evaluate `$c` as a time", file, pos)
        Duration.Zero
      case other =>
        err(s"expected a time value, got $other", file, pos)
        Duration.Zero

  private def initValue(i: ast.Initializer, env: Map[String, Value]): Value = i match
    case ast.Initializer.Assign(e)  => eval(e, env)
    case ast.Initializer.Braced(xs) => Value.ListV(xs.map(eval(_, env)).toVector)
    case ast.Initializer.Paren(xs)  => Value.ListV(xs.map(eval(_, env)).toVector)

  // Classes

  /** Base classes first, then the class itself. A repeated base (diamond) appears once. */
  def linearize(c: ClassRef, file: String): Vector[ClassRef] =
    linearizeAll(c, file, Set.empty).distinctBy(k => (k.file, k.name))

  private def linearizeAll(c: ClassRef, file: String, seen: Set[String]): Vector[ClassRef] =
    if seen.contains(c.name) then
      err(s"cyclic inheritance through ${c.name}", file, c.cls.pos)
      Vector.empty
    else
      val visible = prog.classesOf(c.file)
      c.cls.superClasses.toVector.flatMap { s =>
        visible.get(s) match
          case Some(b) => linearizeAll(b, c.file, seen + c.name)
          case None    =>
            err(s"unknown base class $s", c.file, c.cls.pos)
            Vector.empty
      } :+ c

  /** Instantiates a class with argument values; `depth` is its nesting depth (0 at the top). */
  def instantiate(
      c: ClassRef,
      args: Map[String, Value],
      bankIndex: Option[Int],
      depth: Int = 0
  ): DynReactor =
    if depth >= 64 then
      throw AssemblyError(Vector(s"instantiation too deep at ${c.name}: recursive reactor?"))
    build(c, args, bankIndex, depth)

  private def build(
      c: ClassRef,
      args: Map[String, Value],
      bankIndex: Option[Int],
      depth: Int
  ): DynReactor =
    val chain = linearize(c, c.file)
    val params = chain.flatMap(_.cls.params)
    val defaults = params.foldLeft(Map.empty[String, Value]) { (env, p) =>
      p.init.fold(env)(i => env + (p.name -> initValue(i, env)))
    }
    args.keys.filterNot(k => params.exists(_.name == k)).foreach { k =>
      err(s"${c.name} has no parameter $k", c.file, c.cls.pos)
    }
    val env0 = defaults ++ args
    val env = bankIndex.fold(env0)(i => env0 + ("bank_index" -> Value.IntV(i)))
    // Members with their mode, in source order, bases first.
    val members: Vector[(ClassRef, Option[String], ast.Member)] = chain.flatMap { k =>
      k.cls.members.toVector.flatMap {
        case m: ast.Mode =>
          m.members.toVector.map(x => (k, Some(m.name.getOrElse("")), x)) :+ (k, None, m)
        case x => Vector((k, None, x))
      }
    }
    val p0 = DynParts(modes = VectorMap.from(members.collect { case (_, _, m: ast.Mode) =>
      val n = m.name.getOrElse("")
      n -> Mode.named[Rec](n, m.initial)
    }))
    def modeOf(p: DynParts, n: Option[String]): Option[Mode[?]] = n.flatMap(p.modes.get)
    val p1 = members.foldLeft(p0) {
      case (p, (k, mn, i: ast.Instantiation)) =>
        instance(p, k, i, env, modeOf(p, mn), depth).fold(p)(ch =>
          p.copy(children = p.children + (i.name -> ch))
        )
      case (p, _) => p
    }
    def port(
        p: DynParts,
        name: String,
        t: Option[ast.Type],
        isInput: Boolean,
        w: Option[ast.WidthSpec],
        f: String,
        pos: ast.Pos
    ): DynParts =
      val tn = typeName(t)
      val decl: PortDecl[Any] = w.map(width(_, p, env, f, pos)) match
        case Some(n) => MultiPort.named[Any](name, tn, isInput, n, n.toString)
        case None    => if isInput then Input.named[Any](name, tn) else Output.named[Any](name, tn)
      p.copy(ports = p.ports + (name -> decl))
    val p2 = members.foldLeft(p1) {
      case (p, (k, _, x: ast.Input))  => port(p, x.name, x.tpe, true, x.width, k.file, x.pos)
      case (p, (k, _, x: ast.Output)) => port(p, x.name, x.tpe, false, x.width, k.file, x.pos)
      case (p, _)                     => p
    }
    val p3 = members.foldLeft(p2) {
      case (p, (k, mn, t: ast.Timer)) =>
        val tm = Timer.named(
          t.name,
          t.offset.fold(Duration.Zero)(time(_, env, k.file, t.pos)),
          t.period.map(time(_, env, k.file, t.pos)).filterNot(_.isZero),
          modeOf(p, mn)
        )
        p.copy(timers = p.timers + (t.name -> tm))
      case (p, (k, mn, a: ast.Action)) if !a.attributes.exists(_.name == SupervisionLf.name) =>
        val policy = a.policy.map(_.stripPrefix("\"").stripSuffix("\"")) match
          case None | Some("defer") => Policy.Defer
          case Some("drop")         => Policy.Drop
          case Some("replace")      => Policy.Replace
          case Some("update")       => Policy.Update
          case Some(o)              =>
            err(s"unknown spacing policy \"$o\"", k.file, a.pos)
            Policy.Defer
        val act = Action.named[Any](
          a.name,
          a.origin.contains(ast.ActionOrigin.Physical),
          a.minDelay.fold(Duration.Zero)(time(_, env, k.file, a.pos)),
          a.minSpacing.map(time(_, env, k.file, a.pos)),
          policy,
          typeName(a.tpe),
          modeOf(p, mn)
        )
        p.copy(actions = p.actions + (a.name -> act))
      case (p, _) => p
    }
    // Watchdogs after actions: a handler's effects are actions.
    val p4 = members.foldLeft(p3) {
      case (p, (k, mn, w: ast.Watchdog)) =>
        val effs: Vector[EffectRef] = w.effects.toVector.flatMap {
          case ast.Effect.Ref(ref) if ref.container.isEmpty && p.actions.contains(ref.variable) =>
            p.actions.get(ref.variable)
          case e =>
            err(s"watchdog ${w.name}: effect $e must be an action", k.file, w.pos)
            None
        }
        val wd = Watchdog
          .named(w.name, time(w.timeout, env, k.file, w.pos), effs, modeOf(p, mn))
          .withHandler(reactors.Body.Pure[Rec]((s, _) => (s, Effects.none), w.code.raw))
        p.copy(watchdogs = p.watchdogs + (w.name -> wd))
      case (p, _) => p
    }
    // Supervisors after children and watchdogs.
    val p5 = members.foldLeft(p4) {
      case (p, (k, mn, a: ast.Action)) =>
        a.attributes.find(_.name == SupervisionLf.name).flatMap(supervisor(p, k, a, _)) match
          case Some((children, st)) =>
            val sv = Supervisor.named(a.name, children, st, modeOf(p, mn))
            p.copy(supervisors = p.supervisors + (a.name -> sv))
          case None => p
      case (p, _) => p
    }
    val p6 = members.foldLeft(p5) {
      case (p, (k, mn, cn: ast.Connection)) =>
        connection(p, k, cn, env, modeOf(p, mn)).fold(p)(x =>
          p.copy(connections = p.connections :+ x)
        )
      case (p, _) => p
    }
    val r = DynReactor(
      c,
      env,
      p6,
      self =>
        members.collect { case (k, mn, rx: ast.Reaction) =>
          reaction(self, p6, k, rx, env, modeOf(p6, mn))
        }
    )
    val _ = r.parts // elaborate the reactions now: their diagnostics belong to this pass
    r

  private def typeName(t: Option[ast.Type]): String = t.fold("")(TypeText.of)

  private def width(
      w: ast.WidthSpec,
      p: DynParts,
      env: Map[String, Value],
      file: String,
      pos: ast.Pos
  ): Int =
    w match
      case ast.WidthSpec.Variable =>
        err("inferred widths `[]` are not supported", file, pos)
        1
      case ast.WidthSpec.Terms(ts) =>
        ts.map {
          case ast.WidthTerm.Width(n) => n
          case ast.WidthTerm.Param(x) =>
            env.get(x) match
              case Some(Value.IntV(v)) => v.toInt
              case other               =>
                err(s"width parameter $x is not an integer: $other", file, pos)
                1
          case ast.WidthTerm.WidthOf(ref) =>
            portSet(p, ref, file).map(_.width).getOrElse(1)
          case ast.WidthTerm.CodeTerm(c) =>
            c.raw.trim.toIntOption.getOrElse {
              err(s"cannot evaluate width `${c.raw.trim}`", file, pos)
              1
            }
        }.sum

  private def instance(
      p: DynParts,
      k: ClassRef,
      i: ast.Instantiation,
      env: Map[String, Value],
      mode: Option[Mode[?]],
      depth: Int
  ): Option[Child[DynReactor]] =
    prog.classesOf(k.file).get(i.reactorClass) match
      case None =>
        err(s"unknown reactor class ${i.reactorClass}", k.file, i.pos)
        None
      case Some(cls) =>
        val args = i.args.map(a => a.param -> initValue(a.init, env)).toMap
        val enclave = i.attributes.exists(_.name == "enclave")
        val federate = k.cls.kind == ast.ReactorKind.Federated
        val maxwait = Elaborator.maxwaitOf(i, federate).flatMap {
          // A federate elaborates as a plain child: its maxwait guards links, not enclaves.
          case Right(_) if federate => None
          case Right(d)             => Some(d)
          case Left(e)              =>
            err(e, k.file, i.pos)
            None
        }
        // A federate's policy acts only in a federated run; here it is only checked.
        Elaborator.onUnhandledFaultOf(i, federate).foreach(_.left.foreach(err(_, k.file, i.pos)))
        i.width match
          case None =>
            Some(
              Child.named(i.name, instantiate(cls, args, None, depth + 1), enclave, maxwait, mode)
            )
          case Some(w) =>
            val n = width(w, p, env, k.file, i.pos)
            Some(
              Bank.named(i.name, n, enclave, maxwait, mode)(j =>
                instantiate(cls, args, Some(j), depth + 1)
              )
            )

  /** Resolves a port reference. */
  def portSet(
      p: DynParts,
      ref: ast.VarRef,
      file: String,
      stmt: ast.Pos = ast.Pos.none
  ): Option[PortSet[?]] =
    val found: Option[PortSet[?]] = ref.container match
      case None    => p.ports.get(ref.variable)
      case Some(c) =>
        p.children.get(c) match
          case Some(b: Bank[DynReactor] @unchecked) =>
            if b.members.forall(_.port(ref.variable).isDefined) then
              Some(b.ports[Any](m => m.port(ref.variable).get))
            else None
          case Some(child) => child.members.headOption.flatMap(_.port(ref.variable))
          case None        => None
    val result = found.map { ps =>
      if ref.interleaved then
        ps match
          case b: BankPorts[?] => interleaved(b)
          case other           =>
            warn(
              Warning.InterleavedNotBank,
              s"interleaved(${show(ref)}) has no effect: not a bank port",
              file,
              if stmt == ast.Pos.none then ref.pos else stmt
            )
            other
      else ps
    }
    if result.isEmpty then err(s"unknown port ${show(ref)}", file, ref.pos)
    result

  def show(ref: ast.VarRef): String = ref.container.fold(ref.variable)(c => s"$c.${ref.variable}")

  private def connection(
      p: DynParts,
      k: ClassRef,
      c: ast.Connection,
      env: Map[String, Value],
      mode: Option[Mode[?]]
  ): Option[Connection] =
    val l = c.left.flatMap(portSet(p, _, k.file, c.pos)).toVector
    val rt = c.right.flatMap(portSet(p, _, k.file, c.pos)).toVector
    Option.when(l.size == c.left.size && rt.size == c.right.size) {
      val cn = Connection(
        l,
        rt,
        c.delay.map(time(_, env, k.file, c.pos)),
        c.physical,
        c.iterated,
        mode = mode
      )
      val _ = sites.put(cn, k.file -> c.pos)
      cn
    }

  private def reaction(
      r: DynReactor,
      p: DynParts,
      k: ClassRef,
      x: ast.Reaction,
      env: Map[String, Value],
      mode: Option[Mode[?]]
  ): Reaction[Rec] =
    val f = k.file
    val triggers: Vector[TriggerRef] = x.triggers.toVector.flatMap {
      case ast.Trigger.Ref(ref) if ref.container.isEmpty && p.timers.contains(ref.variable) =>
        p.timers.get(ref.variable)
      case ast.Trigger.Ref(ref) if ref.container.isEmpty && p.hasAction(ref.variable) =>
        p.action(ref.variable)
      case ast.Trigger.Ref(ref) if ref.container.isEmpty && p.watchdogs.contains(ref.variable) =>
        p.watchdogs.get(ref.variable)
      case ast.Trigger.Ref(ref) => portSet(p, ref, f, x.pos)
      case b                    => Some(DynReactor.builtin(r, b))
    }
    val sources: Vector[SourceRef] = x.sources.toVector.flatMap(portSet(p, _, f, x.pos))
    val effects: Vector[EffectRef] = x.effects.toVector.flatMap {
      case ast.Effect.Ref(ref) if ref.container.isEmpty && p.hasAction(ref.variable) =>
        p.action(ref.variable)
      case ast.Effect.Ref(ref) if ref.container.isEmpty && p.watchdogs.contains(ref.variable) =>
        p.watchdogs.get(ref.variable)
      case ast.Effect.Ref(ref) if ref.container.isEmpty && p.modes.contains(ref.variable) =>
        p.modes.get(ref.variable).map(_.reset)
      case ast.Effect.Ref(ref)            => portSet(p, ref, f, x.pos)
      case ast.Effect.Transition(kind, m) =>
        p.modes.get(m) match
          case Some(md) =>
            Some(if kind == ast.TransitionKind.History then md.history else md.reset)
          case None =>
            err(s"unknown mode $m", f, x.pos)
            None
    }
    val dl = x.deadline.map(d => time(d.delay, env, f, x.pos))
    val dlFault = x.attributes.exists(_.name == SupervisionLf.deadlineFault)
    if dlFault && x.deadline.exists(_.code.isDefined) then
      err("@deadline_fault: the deadline must not have a handler", f, x.pos)
    val code = x.code.fold("")(_.raw)
    val body: reactors.Body[Rec] =
      if x.mutation then reactors.Body.Mutate[Rec]((s, _) => (s, Mutation.unit), code)
      else if code.isEmpty then reactors.Body.Empty[Rec]()
      else reactors.Body.Pure[Rec]((s, _) => (s, Effects.none), code)
    val rx = Reaction.of[Rec](triggers, sources, effects, x.name, mode, body)
    dl.fold(rx)(d => if dlFault then rx.deadlineFault(d) else rx.withDeadline(Deadline(d, None)))

  /** Children and strategy of an `@supervise` action. */
  private def supervisor(
      p: DynParts,
      k: ClassRef,
      a: ast.Action,
      at: ast.Attribute
  ): Option[(Vector[Reactor], Strategy)] =
    val f = k.file
    def members(n: String): Vector[DynReactor] = p.children.get(n) match
      case Some(c) => c.members
      case None    =>
        err(s"supervisor ${a.name}: unknown child $n", f, a.pos)
        Vector.empty
    SupervisionLf.parse(at) match
      case Left(es) =>
        es.foreach(err(_, f, a.pos))
        None
      case Right(spec) =>
        if a.origin.contains(ast.ActionOrigin.Physical) then
          err(s"supervisor ${a.name} must be a logical action", f, a.pos)
        val children = spec.children.flatMap(members)
        val watched = spec.watch.flatMap { (c, w) =>
          members(c).flatMap { m =>
            val wd = m.parts.watchdogs.get(w)
            if wd.isEmpty then err(s"supervisor ${a.name}: $c has no watchdog $w", f, a.pos)
            wd
          }
        }
        def dir(d: SupervisionLf.Dir): Directive =
          SupervisionLf.toDirective(d, p.modes.get) match
            case Right(x) => x
            case Left(e)  =>
              err(s"supervisor ${a.name}: $e", f, a.pos)
              Directive.Restart
        def dur(t: ast.Time): Duration = SupervisionLf.duration(t).getOrElse(Duration.Zero)
        val base = Strategy()
        val st = Strategy(
          spec.scope,
          dir(spec.default),
          spec.rules.map((kd, d) => kd -> dir(d)),
          spec.restartAfter.fold(base.restartDelay)(dur),
          spec.maxRestarts.getOrElse(base.maxRestarts),
          spec.within.fold(base.within)(dur),
          watched
        )
        Some(children -> st)

object Elaborator:

  /** Base classes of `c` first, then `c` (see [[Elaborator.linearize]]), with the diagnostics of
    * the walk (unknown base, cyclic inheritance).
    */
  def linearize(prog: LfProgram, c: ClassRef): (Vector[ClassRef], Vector[Diagnostic]) =
    val e = Elaborator(prog)
    val chain = e.linearize(c, c.file)
    (chain, e.diagnostics)

  /** Instantiates class `c` with argument values. The reactor is `None` when instantiation failed
    * (an assembly error, e.g. too deep recursion); its message is then among the diagnostics.
    */
  def instantiate(
      prog: LfProgram,
      c: ClassRef,
      args: Map[String, Value] = Map.empty,
      bankIndex: Option[Int] = None
  ): (Option[DynReactor], Vector[Diagnostic]) =
    val e = Elaborator(prog)
    try
      val r = e.instantiate(c, args, bankIndex)
      (Some(r), e.diagnostics)
    catch
      case ae: AssemblyError =>
        (None, e.diagnostics ++ ae.errors.map(Diagnostic(Severity.Error, _, c.file, c.cls.pos)))

  /** `@maxwait(d)` of an instance: on an `@enclave`, or on a federate (an instance in a
    * `federated reactor`, where `forever` is [[Duration.Forever]]).
    */
  def maxwaitOf(i: ast.Instantiation, federate: Boolean = false): Option[Either[String, Duration]] =
    i.attributes.find(_.name == "maxwait").map { a =>
      val enclave = federate || i.attributes.exists(_.name == "enclave")
      a.params match
        case List(ast.AttrParam(_, Some(ast.Time.Forever))) if federate => Right(Duration.Forever)
        case List(ast.AttrParam(_, Some(t: ast.Time))) if enclave       =>
          SupervisionLf.duration(t).toRight(s"@maxwait: invalid time $t")
        case List(ast.AttrParam(_, Some(ast.Literal.Int(z)))) if enclave && z == 0 =>
          Right(Duration.Zero)
        case _ if !enclave => Left("@maxwait needs @enclave or a federate")
        case _             => Left("@maxwait needs one time, e.g. @maxwait(10 ms)")
    }

  /** Name of the attribute that sets a federate's [[OnUnhandledFault]] (own extension). */
  val onUnhandledFault = "on_unhandled_fault"

  /** LF text of a policy: `stop_federation`, `fail_federate`. */
  def policyText(p: OnUnhandledFault): String =
    p.toString.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase

  private val policies = OnUnhandledFault.values.map(p => policyText(p) -> p).toMap
  private val expected =
    policies.keys.toVector.sorted.map(k => s"\"$k\"").mkString("; expected ", " or ", "")

  /** `@on_unhandled_fault("fail_federate")` of an instance: only on a federate. */
  def onUnhandledFaultOf(
      i: ast.Instantiation,
      federate: Boolean
  ): Option[Either[String, OnUnhandledFault]] =
    i.attributes.find(_.name == onUnhandledFault).map { a =>
      a.params match
        case _ if !federate =>
          Left(s"@$onUnhandledFault needs a federate (an instance in a federated reactor)")
        case List(ast.AttrParam(None, Some(ast.Literal.Str(raw)))) =>
          val v = SupervisionLf.unquote(raw)
          policies.get(v).toRight(s"@$onUnhandledFault: unknown policy \"$v\"$expected")
        case _ => Left(s"@$onUnhandledFault: unknown policy (it needs one string)$expected")
    }

  /** The warning kinds of elaboration and assembly. */
  val kinds: Set[Warning] = Warning.assemblyKinds + Warning.InterleavedNotBank

  /** Elaborates the main reactor (or the named class) and assembles it. A warning that no `@allow`
    * allows fails it, as an error does.
    */
  def assemble(prog: LfProgram, cls: Option[String] = None): Either[Vector[Diagnostic], Assembly] =
    val e = Elaborator(prog)
    val root = cls.flatMap(prog.classes.get).orElse(prog.mainClass)
    root match
      case None =>
        Left(Vector(Diagnostic(Severity.Error, "no main reactor", prog.file, ast.Pos.none)))
      case Some(c) =>
        try
          val r = e.instantiate(c, Map.empty, None)
          if e.diagnostics.exists(_.isError) then Left(e.diagnostics)
          else
            val asm = Assembly.lenient(r)
            val found = e.diagnostics ++ asm.warnings.map(e.diagnosticOf(_, c.file, c.cls.pos))
            val ds = Allows(prog, found.distinct, kinds, Set(prog.file))
            if ds.exists(d => d.isError || d.isWarning) then Left(ds) else Right(asm)
        catch
          case ae: AssemblyError =>
            Left(
              e.diagnostics ++ ae.errors.map(m => Diagnostic(Severity.Error, m, c.file, c.cls.pos))
            )

/** LF source text of a type. */
object TypeText:
  def of(t: ast.Type): String = t match
    case ast.Type.TimeType                   => "time"
    case ast.Type.Named(n, args, stars, arr) =>
      val a = if args.isEmpty then "" else args.map(of).mkString("<", ", ", ">")
      val s = "*" * stars
      val ar = arr.fold("")(x => s"[${x.length.fold("")(_.toString)}]")
      s"$n$a$s$ar"
    case ast.Type.CodeType(c) => c.raw.trim
