package reactors.tools

import reactors.*
import reactors.lf as ast

import scala.collection.mutable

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

/** A reactor built from an LF class at run time. Reaction bodies are empty: the result has the
  * structure of the program (ports, connections, reactions, modes) for analysis and diagrams.
  */
final class DynReactor(cls: ClassRef, val params: Map[String, Value]) extends Reactor:
  override def className: String = cls.name
  val ports = mutable.LinkedHashMap.empty[String, PortSet[?] & Element]
  val timers = mutable.LinkedHashMap.empty[String, Timer]
  val actions = mutable.LinkedHashMap.empty[String, Action[?]]
  val watchdogs = mutable.LinkedHashMap.empty[String, Watchdog]
  val modes = mutable.LinkedHashMap.empty[String, Mode]
  val children = mutable.LinkedHashMap.empty[String, Either[DynReactor, Bank[DynReactor]]]

  def addPort(name: String, tpe: String, isInput: Boolean, width: Option[Int]): Unit =
    val p: PortSet[?] & Element = width match
      case Some(w) => multiportNamed[Any](name, tpe, isInput, w, w.toString)
      case None    => if isInput then inputNamed[Any](name, tpe) else outputNamed[Any](name, tpe)
    ports(name) = p

  def addTimer(name: String, offset: Duration, period: Option[Duration]): Unit =
    timers(name) = timerNamed(name, offset, period)

  def addAction(
      name: String,
      physical: Boolean,
      minDelay: Duration,
      minSpacing: Option[Duration],
      policy: Policy,
      tpe: String
  ): Unit = actions(name) = actionNamed[Any](name, physical, minDelay, minSpacing, policy, tpe)

  def addWatchdog(name: String, timeout: Duration, effects: Vector[EffectRef], code: String): Unit =
    watchdogs(name) = watchdogWith(name, timeout, effects, Body.Imperative(_ => (), code))

  def addSupervisor(name: String, children: Vector[Reactor], strategy: Strategy): Unit =
    actions(name) = superviseNamed(name, children, strategy).faults

  def addState(name: String, tpe: String, init: String, reset: Boolean): Unit =
    val _ = stateNamed[Any](name, () => (), reset, tpe, init)

  def addMode(name: String, initial: Boolean): Unit = modes(name) = modeNamed(name, initial)

  def addChild(
      name: String,
      r: DynReactor,
      enclave: Boolean,
      maxwait: Option[Duration] = None
  ): Unit =
    children(name) = Left(if enclave then enclaveNamed(name, r, maxwait) else childNamed(name, r))

  def addBank(name: String, width: Int, enclave: Boolean, maxwait: Option[Duration] = None)(
      make: Int => DynReactor
  ): Unit =
    children(name) = Right(
      if enclave then enclaveBankNamed(name, width, maxwait)(make)
      else bankNamed(name, width)(make)
    )

  def addConnection(
      l: Vector[PortSet[?]],
      r: Vector[PortSet[?]],
      iterated: Boolean,
      after: Option[Duration],
      physical: Boolean
  ): Connection =
    connectDynamic(l, r, iterated, after, physical)

  def addReaction(
      label: Option[String],
      t: Vector[TriggerRef],
      s: Vector[SourceRef],
      e: Vector[EffectRef],
      deadline: Option[Duration],
      code: String,
      mutation: Boolean = false,
      deadlineFault: Boolean = false
  ): Unit =
    val body =
      if mutation then Body.Mutate(_ => (), code)
      else if code.isEmpty then Body.Empty
      else Body.Imperative(_ => (), code)
    val r = addReaction(label, t, s, e, body)
    deadline.foreach(d =>
      if deadlineFault then r.deadlineFault(d) else r.setDeadline(Deadline(d, None))
    )

  def within(m: Option[Mode])(body: => Unit): Unit = m match
    case Some(x) => inMode(x)(body)
    case None    => body

  def builtin(k: ast.Trigger): Builtin = k match
    case ast.Trigger.Shutdown => shutdown
    case ast.Trigger.Reset    => reset
    case _                    => startup

/** Builds runtime structure from LF classes. Collects diagnostics instead of failing early. */
final class Elaborator(prog: LfProgram):
  private val diags = Vector.newBuilder[Diagnostic]
  private var depth = 0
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

  /** Instantiates a class with argument values. */
  def instantiate(c: ClassRef, args: Map[String, Value], bankIndex: Option[Int]): DynReactor =
    depth += 1
    if depth > 64 then
      depth -= 1
      throw AssemblyError(Vector(s"instantiation too deep at ${c.name}: recursive reactor?"))
    try build(c, args, bankIndex)
    finally depth -= 1

  private def build(c: ClassRef, args: Map[String, Value], bankIndex: Option[Int]): DynReactor =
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
    val r = DynReactor(c, env)
    // Members with their mode, in source order, bases first.
    val members: Vector[(ClassRef, Option[String], ast.Member)] = chain.flatMap { k =>
      k.cls.members.toVector.flatMap {
        case m: ast.Mode =>
          m.members.toVector.map(x => (k, Some(m.name.getOrElse("")), x)) :+ (k, None, m)
        case x => Vector((k, None, x))
      }
    }
    def modeOf(n: Option[String]): Option[Mode] = n.flatMap(r.modes.get)
    members.foreach {
      case (_, _, m: ast.Mode) => r.addMode(m.name.getOrElse(""), m.initial)
      case _                   => ()
    }
    members.foreach {
      case (k, mn, i: ast.Instantiation) =>
        r.within(modeOf(mn))(instance(r, k, i, env))
      case _ => ()
    }
    members.foreach {
      case (k, _, p: ast.Input) =>
        r.addPort(
          p.name,
          typeName(p.tpe),
          isInput = true,
          p.width.map(width(_, r, env, k.file, p.pos))
        )
      case (k, _, p: ast.Output) =>
        r.addPort(
          p.name,
          typeName(p.tpe),
          isInput = false,
          p.width.map(width(_, r, env, k.file, p.pos))
        )
      case _ => ()
    }
    members.foreach {
      case (k, mn, t: ast.Timer) =>
        r.within(modeOf(mn)) {
          r.addTimer(
            t.name,
            t.offset.fold(Duration.Zero)(time(_, env, k.file, t.pos)),
            t.period.map(time(_, env, k.file, t.pos)).filterNot(_.isZero)
          )
        }
      case (k, mn, a: ast.Action) if !a.attributes.exists(_.name == SupervisionLf.name) =>
        val policy = a.policy.map(_.stripPrefix("\"").stripSuffix("\"")) match
          case None | Some("defer") => Policy.Defer
          case Some("drop")         => Policy.Drop
          case Some("replace")      => Policy.Replace
          case Some("update")       => Policy.Update
          case Some(o)              =>
            err(s"unknown spacing policy \"$o\"", k.file, a.pos)
            Policy.Defer
        r.within(modeOf(mn)) {
          r.addAction(
            a.name,
            a.origin.contains(ast.ActionOrigin.Physical),
            a.minDelay.fold(Duration.Zero)(time(_, env, k.file, a.pos)),
            a.minSpacing.map(time(_, env, k.file, a.pos)),
            policy,
            typeName(a.tpe)
          )
        }
      case (_, mn, s: ast.StateVar) =>
        r.within(modeOf(mn))(
          r.addState(s.name, typeName(s.tpe), s.init.fold("")(_.toString), s.reset)
        )
      case _ => ()
    }
    // Watchdogs after actions: a handler's effects are actions.
    members.foreach {
      case (k, mn, w: ast.Watchdog) =>
        val effs: Vector[EffectRef] = w.effects.toVector.flatMap {
          case ast.Effect.Ref(ref) if ref.container.isEmpty && r.actions.contains(ref.variable) =>
            r.actions.get(ref.variable)
          case e =>
            err(s"watchdog ${w.name}: effect $e must be an action", k.file, w.pos)
            None
        }
        r.within(modeOf(mn)) {
          r.addWatchdog(w.name, time(w.timeout, env, k.file, w.pos), effs, w.code.raw)
        }
      case _ => ()
    }
    // Supervisors after children and watchdogs.
    members.foreach {
      case (k, mn, a: ast.Action) =>
        a.attributes.find(_.name == SupervisionLf.name).foreach { at =>
          supervisor(r, k, a, at)
            .foreach(st => r.within(modeOf(mn))(r.addSupervisor(a.name, st._1, st._2)))
        }
      case _ => ()
    }
    members.foreach {
      case (k, mn, cn: ast.Connection) => r.within(modeOf(mn))(connection(r, k, cn, env))
      case (k, mn, rx: ast.Reaction)   => r.within(modeOf(mn))(reaction(r, k, rx, env))
      case _                           => ()
    }
    r

  private def typeName(t: Option[ast.Type]): String = t.fold("")(TypeText.of)

  private def width(
      w: ast.WidthSpec,
      r: DynReactor,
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
          case ast.WidthTerm.Param(p) =>
            env.get(p) match
              case Some(Value.IntV(v)) => v.toInt
              case other               =>
                err(s"width parameter $p is not an integer: $other", file, pos)
                1
          case ast.WidthTerm.WidthOf(ref) =>
            portSet(r, ref, file).map(_.width).getOrElse(1)
          case ast.WidthTerm.CodeTerm(c) =>
            c.raw.trim.toIntOption.getOrElse {
              err(s"cannot evaluate width `${c.raw.trim}`", file, pos)
              1
            }
        }.sum

  private def instance(
      r: DynReactor,
      k: ClassRef,
      i: ast.Instantiation,
      env: Map[String, Value]
  ): Unit =
    prog.classesOf(k.file).get(i.reactorClass) match
      case None      => err(s"unknown reactor class ${i.reactorClass}", k.file, i.pos)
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
          case None    => r.addChild(i.name, instantiate(cls, args, None), enclave, maxwait)
          case Some(w) =>
            val n = width(w, r, env, k.file, i.pos)
            r.addBank(i.name, n, enclave, maxwait)(j => instantiate(cls, args, Some(j)))

  /** Resolves a port reference. */
  def portSet(
      r: DynReactor,
      ref: ast.VarRef,
      file: String,
      stmt: ast.Pos = ast.Pos.none
  ): Option[PortSet[?]] =
    val found: Option[PortSet[?]] = ref.container match
      case None    => r.ports.get(ref.variable)
      case Some(c) =>
        r.children.get(c) match
          case Some(Left(child)) => child.ports.get(ref.variable)
          case Some(Right(bank)) =>
            if bank.members.forall(_.ports.contains(ref.variable)) then
              Some(
                bank.ports[Any, PortDirection](m =>
                  m.ports(ref.variable).asInstanceOf[PortSet[Any]]
                )
              )
            else None
          case None => None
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
      r: DynReactor,
      k: ClassRef,
      c: ast.Connection,
      env: Map[String, Value]
  ): Unit =
    val l = c.left.flatMap(portSet(r, _, k.file, c.pos)).toVector
    val rt = c.right.flatMap(portSet(r, _, k.file, c.pos)).toVector
    if l.size == c.left.size && rt.size == c.right.size then
      val cn =
        r.addConnection(l, rt, c.iterated, c.delay.map(time(_, env, k.file, c.pos)), c.physical)
      val _ = sites.put(cn, k.file -> c.pos)

  private def reaction(r: DynReactor, k: ClassRef, x: ast.Reaction, env: Map[String, Value]): Unit =
    val f = k.file
    val triggers: Vector[TriggerRef] = x.triggers.toVector.flatMap {
      case ast.Trigger.Ref(ref) if ref.container.isEmpty && r.timers.contains(ref.variable) =>
        r.timers.get(ref.variable)
      case ast.Trigger.Ref(ref) if ref.container.isEmpty && r.actions.contains(ref.variable) =>
        r.actions.get(ref.variable)
      case ast.Trigger.Ref(ref) if ref.container.isEmpty && r.watchdogs.contains(ref.variable) =>
        r.watchdogs.get(ref.variable)
      case ast.Trigger.Ref(ref) => portSet(r, ref, f, x.pos)
      case b                    => Some(r.builtin(b))
    }
    val sources: Vector[SourceRef] = x.sources.toVector.flatMap(portSet(r, _, f, x.pos))
    val effects: Vector[EffectRef] = x.effects.toVector.flatMap {
      case ast.Effect.Ref(ref) if ref.container.isEmpty && r.actions.contains(ref.variable) =>
        r.actions.get(ref.variable)
      case ast.Effect.Ref(ref) if ref.container.isEmpty && r.watchdogs.contains(ref.variable) =>
        r.watchdogs.get(ref.variable)
      case ast.Effect.Ref(ref) if ref.container.isEmpty && r.modes.contains(ref.variable) =>
        r.modes.get(ref.variable).map(_.reset)
      case ast.Effect.Ref(ref)            => portSet(r, ref, f, x.pos)
      case ast.Effect.Transition(kind, m) =>
        r.modes.get(m) match
          case Some(mode) =>
            Some(if kind == ast.TransitionKind.History then mode.history else mode.reset)
          case None =>
            err(s"unknown mode $m", f, x.pos)
            None
    }
    val dl = x.deadline.map(d => time(d.delay, env, f, x.pos))
    val dlFault = x.attributes.exists(_.name == SupervisionLf.deadlineFault)
    if dlFault && x.deadline.exists(_.code.isDefined) then
      err("@deadline_fault: the deadline must not have a handler", f, x.pos)
    r.addReaction(
      x.name,
      triggers,
      sources,
      effects,
      dl,
      x.code.fold("")(_.raw),
      x.mutation,
      dlFault
    )

  /** Children and strategy of an `@supervise` action. */
  private def supervisor(
      r: DynReactor,
      k: ClassRef,
      a: ast.Action,
      at: ast.Attribute
  ): Option[(Vector[Reactor], Strategy)] =
    val f = k.file
    def members(n: String): Vector[Reactor] = r.children.get(n) match
      case Some(Left(c))  => Vector(c)
      case Some(Right(b)) => b.members
      case None           =>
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
            val wd = m match
              case d: DynReactor => d.watchdogs.get(w)
              case _             => None
            if wd.isEmpty then err(s"supervisor ${a.name}: $c has no watchdog $w", f, a.pos)
            wd
          }
        }
        def dir(d: SupervisionLf.Dir): Directive =
          SupervisionLf.toDirective(d, r.modes.get) match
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
