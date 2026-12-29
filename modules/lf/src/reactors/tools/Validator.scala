package reactors.tools

import reactors.{AssemblyError, Duration, Warning}
import reactors.lf as ast

/** Semantic checks of an LF program after upstream `LFValidator.java` (lf-lang f98cfbe): target,
  * main reactor, names, references, directions, multiple drivers, widths, modes, times, imports,
  * instantiation cycles, and (through elaboration and assembly) causality loops.
  */
object Validator:

  /** Names a main or federated reactor's parameter may not have: flags of the generated `main`
    * (upstream C: fast, timeout, keepalive, workers, id, rti, help; this project: trace, federate).
    */
  val reservedParams: Set[String] =
    Set("fast", "timeout", "keepalive", "workers", "id", "rti", "help", "trace", "federate")

  val knownTargets: Set[String] =
    Set("C", "CCpp", "Cpp", "Python", "TypeScript", "Rust", "uC", "Polyglot", "Scala")

  val spacingPolicies: List[String] = List("defer", "drop", "replace", "update")

  /** Upstream `SupportedSerializers`, lower case. */
  val serializers: Set[String] = Set("native", "ros2", "proto", "custom")

  // Upstream messages (LFValidator.java private constants).
  val underscoreMessage: String =
    "Names of objects (inputs, outputs, actions, timers, parameters, state, reactor definitions, " +
      "and reactor instantiation) may not start with \"__\": "
  val reservedMessage: String =
    "Reserved words in the target language are not allowed for objects (inputs, outputs, actions," +
      " timers, parameters, state, reactor definitions, and reactor instantiation): "

  /** Names a Scala-target declaration must not use: members of `Reactor` (see `ScalaGenerator`). */
  def reservedNames(target: Option[String]): Set[String] =
    if target.contains("Scala") then ScalaGenerator.reservedNames else Set.empty

  /** The warning kinds the validator reports (elaboration and assembly included). */
  val kinds: Set[Warning] = Set(
    Warning.WidthMismatch,
    Warning.WidthNotMultiple,
    Warning.PackageImport,
    Warning.UnusedImportedClass,
    Warning.UnusedImport,
    Warning.ReactionWithoutTrigger,
    Warning.ResetOutsideMode,
    Warning.UnspecifiedTransition,
    Warning.MutationTarget,
    Warning.InterleavedNotBank
  )

  /** Errors, and the warnings that no `@allow` allows (see [[Allows]]). */
  def validate(prog: LfProgram): Vector[Diagnostic] =
    Allows(prog, all(prog), kinds, Set(prog.file))

  /** Every finding, also warnings that an `@allow` allows. */
  def all(prog: LfProgram): Vector[Diagnostic] =
    val b = Vector.newBuilder[Diagnostic]
    val file = prog.file
    def err(m: String, p: ast.Pos): Unit = b += Diagnostic(Severity.Error, m, file, p)
    def warn(k: Warning, m: String, p: ast.Pos): Unit = b += Diagnostic.warning(k, m, file, p)
    val model = prog.model
    val target = model.target.map(_.name)

    model.target match
      case None    => err("Target declaration is required in .lf files.", ast.Pos.none)
      case Some(t) => if !knownTargets(t.name) then err(s"Unrecognized target: ${t.name}", t.pos)

    val mains = model.reactors.filter(_.kind != ast.ReactorKind.Plain)
    if mains.size > 1 then err("Multiple definitions of main or federated reactor.", mains(1).pos)
    model.reactors.groupBy(_.name).foreach {
      case (Some(n), rs) if rs.size > 1 => err(s"Duplicate Reactor '$n'", rs(1).pos)
      case _                            => ()
    }
    model.reactors.foreach { r =>
      r.name match
        case None if r.kind == ast.ReactorKind.Plain => err("Reactor must be named.", r.pos)
        case Some(n)                                 => checkName(n, target, r.pos, err)
        case None                                    => ()
    }

    checkImports(prog, warn)
    val cyclic = checkInstantiationCycles(prog, err)
    // An imported name may not be the name of a local class or of another import.
    val localNames = model.reactors.flatMap(_.name).toSet
    val importedNames =
      model.imports.flatMap(i => i.reactors.map(ir => ir.alias.getOrElse(ir.name) -> i.pos))
    importedNames.foreach((n, p) =>
      if localNames(n) then err(s"imported class $n conflicts with the reactor class $n", p)
    )
    importedNames
      .groupBy(_._1)
      .foreach((n, xs) => if xs.size > 1 then err(s"two imports under the name $n", xs(1)._2))
    // Deviation: LF packages (Lingo) are not supported.
    model.imports.foreach(i =>
      i.source match
        case ast.ImportSource.Package(p) =>
          warn(
            Warning.PackageImport,
            s"package import <$p> is not supported; its classes are unknown",
            i.pos
          )
        case _ => ()
    )

    val elab = Elaborator(prog)
    model.reactors.foreach(r => checkReactor(prog, elab, ClassRef(r, file), err, warn))

    // Structure: elaborate every class (main with its own defaults) and assemble.
    if !cyclic && !b.result().exists(_.isError) then
      model.reactors.foreach { r =>
        val c = ClassRef(r, file)
        val generic = r.typeParams.nonEmpty
        try
          val e = Elaborator(prog)
          val inst = e.instantiate(c, Map.empty, None)
          b ++= e.diagnostics
          if !e.diagnostics.exists(_.isError) then
            val asm = reactors.Assembly.lenient(inst)
            asm.warnings.foreach(w => b += e.diagnosticOf(w, file, r.pos))
        catch
          case ae: AssemblyError =>
            val msgs = if generic then ae.errors.filterNot(_.contains("cannot")) else ae.errors
            msgs.foreach(m => err(m, r.pos))
      }
    // The width check above and assembly report the same connection: keep the first.
    b.result()
      .distinctBy(d => if d.kind.exists(Warning.assemblyKinds) then (d.kind, d.file, d.pos) else d)

  /** Upstream `checkName`: no `__` prefix, no reserved word of the target. */
  private def checkName(
      n: String,
      target: Option[String],
      pos: ast.Pos,
      err: (String, ast.Pos) => Unit
  ): Unit =
    if n.startsWith("__") then err(underscoreMessage + n, pos)
    if reservedNames(target)(n) then err(reservedMessage + n, pos)

  /** Upstream `checkImport` / `checkImportedReactor`: warn about imports that nothing uses. */
  private def checkImports(
      prog: LfProgram,
      warn: (Warning, String, ast.Pos) => Unit
  ): Unit =
    val used: Set[String] = prog.model.reactors.flatMap { r =>
      r.superClasses ++ allMembers(r.members).collect { case i: ast.Instantiation =>
        i.reactorClass
      }
    }.toSet
    prog.model.imports.foreach { imp =>
      val names = imp.reactors.map(ir => ir.alias.getOrElse(ir.name))
      val unused = names.filterNot(used)
      unused.foreach(n => warn(Warning.UnusedImportedClass, s"Unused reactor class: $n", imp.pos))
      if names.nonEmpty && unused.size == names.size then
        warn(Warning.UnusedImport, "Unused import.", imp.pos)
    }

  /** Upstream `checkInstantiation` / `checkImportedReactor`: the instantiation graph of classes
    * must be acyclic. Returns true if it has a cycle.
    */
  private def checkInstantiationCycles(
      prog: LfProgram,
      err: (String, ast.Pos) => Unit
  ): Boolean =
    val files = prog.file +: prog.imported.keys.toVector.sorted
    def classesIn(f: String): Vector[ClassRef] =
      val m = if f == prog.file then prog.model else prog.imported(f)
      m.reactors.toVector.map(ClassRef(_, f))
    type Key = (String, String)
    def key(c: ClassRef): Key = (c.file, c.name)
    val all = files.flatMap(classesIn)
    val byKey = all.map(c => key(c) -> c).toMap
    val elab = Elaborator(prog)
    def children(c: ClassRef): Vector[Key] =
      val visible = prog.classesOf(c.file)
      elab
        .linearize(c, c.file)
        .flatMap(k => allMembers(k.cls.members))
        .collect { case i: ast.Instantiation => visible.get(i.reactorClass).map(key) }
        .flatten
        .distinct
    val graph = all.map(c => key(c) -> children(c)).toMap
    def reach(from: Key): Set[Key] =
      @scala.annotation.tailrec
      def go(todo: List[Key], seen: Set[Key]): Set[Key] = todo match
        case Nil                => seen
        case k :: ks if seen(k) => go(ks, seen)
        case k :: ks            => go(graph.getOrElse(k, Vector.empty).toList ++ ks, seen + k)
      go(graph.getOrElse(from, Vector.empty).toList, Set.empty)
    val reachable = graph.keys.map(k => k -> reach(k)).toMap
    val inCycle = graph.keys.filter(k => reachable(k)(k)).toSet
    def cycleOf(k: Key): Vector[String] =
      all.map(key).filter(o => o == k || (reachable(k)(o) && reachable(o)(k))).map(_._2)
    prog.model.reactors.foreach { r =>
      val c = ClassRef(r, prog.file)
      allMembers(r.members).foreach {
        case i: ast.Instantiation =>
          prog.classes.get(i.reactorClass).map(key).foreach { k =>
            if inCycle(k) && reachable(k)(key(c)) then
              err(s"Instantiation is part of a cycle: ${cycleOf(k).mkString(", ")}.", i.pos)
          }
        case _ => ()
      }
    }
    prog.model.imports.foreach { imp =>
      imp.reactors.foreach { ir =>
        prog.classes.get(ir.alias.getOrElse(ir.name)).map(key).foreach { k =>
          if (reachable(k) + k).exists(inCycle) then
            err(s"Imported reactor '${byKey(k).name}' has cyclic instantiation in it.", imp.pos)
        }
      }
    }
    inCycle.nonEmpty

  /** Members of a body, with the members of its modes. */
  private def allMembers(ms: List[ast.Member]): List[ast.Member] =
    ms.flatMap {
      case m: ast.Mode => m :: m.members
      case x           => List(x)
    }

  /** A member with the class that declares it and its mode (None: the reactor level). */
  private final case class Placed(m: ast.Member, owner: ClassRef, mode: Option[ast.Mode])

  /** A named declaration for the name checks. */
  private final case class Named(
      name: String,
      kind: String,
      owner: ClassRef,
      mode: Option[ast.Mode],
      pos: ast.Pos
  )

  private def checkReactor(
      prog: LfProgram,
      elab: Elaborator,
      c: ClassRef,
      err: (String, ast.Pos) => Unit,
      warn: (Warning, String, ast.Pos) => Unit
  ): Unit =
    val target = prog.model.target.map(_.name)
    val chain = elab.linearize(c, c.file)
    val placed: Vector[Placed] = chain.flatMap { k =>
      k.cls.members.toVector.flatMap {
        case m: ast.Mode => Placed(m, k, None) +: m.members.toVector.map(Placed(_, k, Some(m)))
        case x           => Vector(Placed(x, k, None))
      }
    }
    val all = placed.filter(_.mode.isEmpty).map(_.m)
    val members = placed.map(_.m)
    val paramDecls = chain.flatMap(_.cls.params)
    val classes = prog.classesOf(c.file)
    val isMain = c.cls.kind != ast.ReactorKind.Plain

    // Upstream checkInput / checkOutput: a main or federated reactor has no ports.
    if isMain then
      c.cls.members.foreach {
        case p: ast.Input  => err("Main reactor cannot have inputs.", p.pos)
        case p: ast.Output => err("Main reactor cannot have outputs.", p.pos)
        case _             => ()
      }

    // Upstream checkParameter.
    c.cls.params.foreach { p =>
      checkName(p.name, target, c.cls.pos, err)
      p.init match
        case None =>
          err(s"Parameter must have a default value: ${p.name}", c.cls.pos)
        case Some(ast.Initializer.Assign(ast.Expr.ParamRef(_))) =>
          err(s"Parameter cannot be initialized using parameter: ${p.name}", c.cls.pos)
        case Some(ast.Initializer.Assign(e)) if p.tpe.contains(ast.Type.TimeType) =>
          Validator.checkTime(e, c.cls.pos, s"parameter ${p.name}", paramDecls, err)
        case _ => ()
      if isMain && reservedParams(p.name) then
        err(
          s"Parameter '${p.name}' name conflicts with a built-in command-line option.",
          c.cls.pos
        )
    }

    // Names: one scope per class, mode members included (upstream scopes state variables, timers,
    // actions and instantiations on the reactor level, not modes).
    val named: Vector[Named] =
      val own = c.cls.params.map(p => Named(p.name, "Parameter", c, None, c.cls.pos)).toVector
      val (inherited, mine) = placed.partition(_.owner != c)
      def decl(ps: Vector[Placed]): Vector[Named] = ps.flatMap { p =>
        def n(name: String, kind: String, pos: ast.Pos) =
          Some(Named(name, kind, p.owner, p.mode, pos))
        p.m match
          case x: ast.Input                    => n(x.name, "Input", x.pos)
          case x: ast.Output                   => n(x.name, "Output", x.pos)
          case x: ast.Timer                    => n(x.name, "Timer", x.pos)
          case x: ast.Action                   => n(x.name, "Action", x.pos)
          case x: ast.Instantiation            => n(x.name, "Instantiation", x.pos)
          case x: ast.StateVar                 => n(x.name, "StateVar", x.pos)
          case x: ast.Watchdog                 => n(x.name, "Watchdog", x.pos)
          case x: ast.Method                   => n(x.name, "Method", x.pos)
          case x: ast.Mode if x.name.isDefined => n(x.name.get, "Mode", x.pos)
          case _                               => None
      }
      decl(inherited) ++ own ++ decl(mine)
    named.filter(_.owner == c).foreach(x => checkName(x.name, target, x.pos, err))
    val variableKinds = Set("Input", "Output", "Timer", "Action", "Parameter", "Instantiation")
    named.groupBy(_.name).foreach { (n, xs) =>
      if xs.size > 1 then
        val first = xs.head
        xs.tail.foreach { x =>
          if x.owner != first.owner then
            err(s"Cannot extend ${first.owner.name} due to the following conflicts: $n.", c.cls.pos)
          else
            (x.mode, x.kind) match
              case (Some(_), "StateVar") =>
                err(
                  s"Duplicate state variable '$n'. (State variables are currently scoped on reactor level not modes)",
                  x.pos
                )
              case (Some(_), "Timer") =>
                err(
                  s"Duplicate Timer '$n'. (Timers are currently scoped on reactor level not modes)",
                  x.pos
                )
              case (Some(_), "Action") =>
                err(
                  s"Duplicate Action '$n'. (Actions are currently scoped on reactor level not modes)",
                  x.pos
                )
              case (Some(_), "Instantiation") =>
                err(
                  s"Duplicate Instantiation '$n'. (Instantiations are currently scoped on reactor level not modes)",
                  x.pos
                )
              case (_, k) =>
                val cluster = if variableKinds(k) then "Variable" else k
                err(s"Duplicate $cluster '$n' in Reactor '${x.owner.name}'", x.pos)
        }
    }

    val inputs = members.collect { case x: ast.Input => x.name }.toSet
    val outputs = members.collect { case x: ast.Output => x.name }.toSet
    val timers = members.collect { case x: ast.Timer => x.name }.toSet
    val actions = members.collect { case x: ast.Action => x.name }.toSet ++
      members.collect { case x: ast.Watchdog => x.name }
    val modeDecls = members.collect { case x: ast.Mode => x }
    val modes = modeDecls.map(_.name.getOrElse("")).toSet
    val insts = members.collect { case x: ast.Instantiation => x }
    val instClass: Map[String, Option[ClassRef]] =
      insts.map(i => i.name -> classes.get(i.reactorClass)).toMap

    insts.foreach { i =>
      Elaborator
        .maxwaitOf(i, c.cls.kind == ast.ReactorKind.Federated)
        .foreach(_.left.foreach(err(_, i.pos)))
      Elaborator
        .onUnhandledFaultOf(i, c.cls.kind == ast.ReactorKind.Federated)
        .foreach(_.left.foreach(err(_, i.pos)))
      classes.get(i.reactorClass) match
        case None    => err(s"unknown reactor class ${i.reactorClass}", i.pos)
        case Some(k) =>
          val ps = elab.linearize(k, k.file).flatMap(_.cls.params).map(_.name).toSet
          i.args.foreach(a =>
            if !ps(a.param) then err(s"${i.reactorClass} has no parameter ${a.param}", i.pos)
          )
          if k.cls.kind != ast.ReactorKind.Plain then
            err(s"Cannot instantiate a main (or federated) reactor: ${i.reactorClass}", i.pos)
    }

    def childMembers(inst: String): Option[Vector[ast.Member]] =
      instClass.get(inst).flatten.map(k => elab.linearize(k, k.file).flatMap(_.cls.members))

    def childPorts(inst: String): Option[(Set[String], Set[String])] =
      childMembers(inst).map { ms =>
        (
          ms.collect { case x: ast.Input => x.name }.toSet,
          ms.collect { case x: ast.Output => x.name }.toSet
        )
      }

    /** Kind of a reference: "in", "out", "child-in", "child-out", "timer", "action", "mode". */
    def kind(ref: ast.VarRef): Option[String] = ref.container match
      case None =>
        val v = ref.variable
        if inputs(v) then Some("in")
        else if outputs(v) then Some("out")
        else if timers(v) then Some("timer")
        else if actions(v) then Some("action")
        else if modes(v) then Some("mode")
        else None
      case Some(cn) =>
        childPorts(cn) match
          case Some((ins, outs)) =>
            if ins(ref.variable) then Some("child-in")
            else if outs(ref.variable) then Some("child-out")
            else None
          case None => None

    def checkTime(e: ast.Expr, pos: ast.Pos, what: String): Unit =
      Validator.checkTime(e, pos, what, paramDecls, err)

    // Upstream width of a port reference (inferPortWidth): bank width times port width, from
    // integer literals, the instance's arguments and parameter defaults; None if unknown.
    def paramInt(k: ClassRef, p: String, args: List[ast.Assignment]): Option[Int] =
      val fromArgs = args.find(_.param == p).map(_.init)
      val fromDefault = elab.linearize(k, k.file).flatMap(_.cls.params).findLast(_.name == p)
      fromArgs.orElse(fromDefault.flatMap(_.init)) match
        case Some(ast.Initializer.Assign(ast.Expr.Lit(ast.Literal.Int(v)))) => Some(v.toInt)
        case _                                                              => None
    def specWidth(w: Option[ast.WidthSpec], k: ClassRef, args: List[ast.Assignment]) =
      w match
        case None                          => Some(1)
        case Some(ast.WidthSpec.Variable)  => None
        case Some(ast.WidthSpec.Terms(ts)) =>
          ts.foldLeft(Option(0)) { (acc, t) =>
            val tw = t match
              case ast.WidthTerm.Width(n) => Some(n)
              case ast.WidthTerm.Param(p) => paramInt(k, p, args)
              case _                      => None
            for a <- acc; x <- tw yield a + x
          }
    def portWidth(ref: ast.VarRef): Option[Int] = ref.container match
      case None =>
        members
          .collectFirst {
            case x: ast.Input if x.name == ref.variable  => x.width
            case x: ast.Output if x.name == ref.variable => x.width
          }
          .flatMap(w => specWidth(w, c, Nil))
      case Some(cn) =>
        for
          i <- insts.find(_.name == cn)
          k <- classes.get(i.reactorClass)
          bank <- specWidth(i.width, c, Nil)
          decl <- elab.linearize(k, k.file).flatMap(_.cls.members).collectFirst {
            case x: ast.Input if x.name == ref.variable  => x.width
            case x: ast.Output if x.name == ref.variable => x.width
          }
          w <- specWidth(decl, k, i.args)
        yield bank * w

    val reactions = placed.collect { case Placed(r: ast.Reaction, _, m) => (r, m) }
    val connections = placed.collect { case Placed(cn: ast.Connection, _, m) => (cn, m) }
    def sameVar(a: ast.VarRef, b: ast.VarRef) =
      a.container == b.container && a.variable == b.variable
    // Upstream: two writers conflict unless they are in different modes of this reactor.
    def overlap(a: Option[ast.Mode], b: Option[ast.Mode]) =
      a.isEmpty || b.isEmpty || a.exists(x => b.exists(_ eq x))

    members.foreach {
      case t: ast.Timer =>
        t.offset.foreach(checkTime(_, t.pos, s"timer ${t.name}"))
        t.period.foreach(checkTime(_, t.pos, s"timer ${t.name}"))
      case s: ast.StateVar =>
        if s.reset && s.init.isEmpty then
          err("The state variable can not be automatically reset without an initial value.", s.pos)
      case a: ast.Action =>
        if a.origin.isEmpty then err("Action must have modifier `logical` or `physical`.", a.pos)
        a.attributes.find(_.name == SupervisionLf.name).foreach { at =>
          SupervisionLf.parse(at) match
            case Left(es)    => es.foreach(err(_, a.pos))
            case Right(spec) =>
              (spec.children ++ spec.watch.map(_._1)).distinct.foreach { n =>
                if !instClass.contains(n) then err(s"supervisor ${a.name}: unknown child $n", a.pos)
              }
        }
        a.minDelay.foreach(checkTime(_, a.pos, s"action ${a.name}"))
        a.minSpacing.foreach(checkTime(_, a.pos, s"action ${a.name}"))
        a.policy.map(_.stripPrefix("\"").stripSuffix("\"")).foreach { p =>
          if !spacingPolicies.contains(p) then
            err(
              s"Unrecognized spacing violation policy: $p. Available policies are: ${spacingPolicies.mkString(", ")}.",
              a.pos
            )
        }
      case r: ast.Reaction =>
        if r.triggers.isEmpty then
          warn(Warning.ReactionWithoutTrigger, "Reaction has no trigger.", r.pos)
        r.triggers.foreach {
          case ast.Trigger.Ref(ref) =>
            kind(ref) match
              case Some("in" | "child-out" | "timer" | "action") => ()
              case Some("child-in")                              =>
                err(
                  s"Cannot have an input of a contained reactor as a trigger: ${elab.show(ref)}",
                  ref.pos
                )
              case Some("out") =>
                err(s"Cannot have an output of this reactor as a trigger: ${ref.variable}", ref.pos)
              case Some(k) => err(s"${elab.show(ref)} ($k) cannot trigger a reaction", ref.pos)
              case None    => err(s"unknown trigger ${elab.show(ref)}", ref.pos)
          case ast.Trigger.Reset =>
            if modes.isEmpty && !insideModes(prog, c) then
              warn(Warning.ResetOutsideMode, "reset trigger outside a modal context", r.pos)
          case _ => ()
        }
        val trigRefs = r.triggers.collect { case ast.Trigger.Ref(t) => t }
        r.sources.foreach { ref =>
          if trigRefs.exists(sameVar(_, ref)) then
            err(s"Source is already listed as a trigger: ${ref.variable}", ref.pos)
          kind(ref) match
            case Some("in" | "child-out") => ()
            case Some("child-in")         =>
              err(
                s"Cannot have an input of a contained reactor as a source: ${elab.show(ref)}",
                ref.pos
              )
            case Some("out") =>
              err(s"Cannot have an output of this reactor as a source: ${ref.variable}", ref.pos)
            case Some(k) => err(s"${elab.show(ref)} ($k) cannot be a source", ref.pos)
            case None    => err(s"unknown source ${elab.show(ref)}", ref.pos)
        }
        r.effects.foreach {
          case ast.Effect.Ref(ref) =>
            kind(ref) match
              case Some("out" | "child-in" | "action") => ()
              case Some("mode")                        =>
                val m = modeDecls.find(_.name.contains(ref.variable))
                if m.exists(transitionMatters(prog, classes, elab, _)) then
                  warn(
                    Warning.UnspecifiedTransition,
                    "You should specify a transition type! Reset and history transitions have different effects on this target mode. Currently, a reset type is implicitly assumed.",
                    r.pos
                  )
              case Some("in") =>
                err(s"Cannot have an input of this reactor as an effect: ${ref.variable}", ref.pos)
              case Some("child-out") =>
                err(
                  s"Cannot have an output of a contained reactor as an effect: ${elab.show(ref)}",
                  ref.pos
                )
              case Some(k) => err(s"${elab.show(ref)} ($k) cannot be an effect", ref.pos)
              case None    => err(s"unknown effect ${elab.show(ref)}", ref.pos)
          case ast.Effect.Transition(_, m) => if !modes(m) then err(s"unknown mode $m", r.pos)
        }
        r.deadline.foreach(d => checkTime(d.delay, r.pos, "deadline"))
        val mutTargets = Set("TypeScript", "Scala")
        if r.mutation && !prog.model.target.exists(t => mutTargets(t.name)) then
          warn(
            Warning.MutationTarget,
            "mutations are only supported by the TypeScript and Scala targets",
            r.pos
          )
      case cn: ast.Connection =>
        cn.left.foreach { ref =>
          kind(ref) match
            case Some("in" | "child-out") => ()
            case Some(k)                  =>
              err(s"${elab.show(ref)} ($k) cannot be on the left of a connection", ref.pos)
            case None => err(s"unknown port ${elab.show(ref)}", ref.pos)
        }
        cn.right.foreach { ref =>
          kind(ref) match
            case Some("out" | "child-in") => ()
            case Some(k)                  =>
              err(s"${elab.show(ref)} ($k) cannot be on the right of a connection", ref.pos)
            case None => err(s"unknown port ${elab.show(ref)}", ref.pos)
        }
        cn.delay.foreach {
          case d @ (_: ast.Expr.ParamRef | _: ast.Expr.TimeExpr | _: ast.Expr.Lit) =>
            checkTime(d, cn.pos, "after")
          case _ => err("After delays can only be given by time literals or parameters.", cn.pos)
        }
        // Upstream checkSerializer (SupportedSerializers; any name for Python).
        cn.serializer.map(_.stripPrefix("\"").stripSuffix("\"")).foreach { s =>
          if !serializers(s.toLowerCase) && !target.contains("Python") then
            err("Serializer can be [NATIVE, ROS2, PROTO, CUSTOM]", cn.pos)
        }
      case _ => ()
    }

    // Upstream checkConnection: widths, and one writer per port (mode-aware).
    connections.foreach { (cn, cm) =>
      val lw = cn.left.map(portWidth)
      val rw = cn.right.map(portWidth)
      if lw.forall(_.isDefined) && rw.forall(_.isDefined) then
        val (l, r) = (lw.flatten.sum, rw.flatten.sum)
        if l != r then
          if cn.iterated then
            if l == 0 || r % l != 0 then
              warn(
                Warning.WidthNotMultiple,
                s"Left width $l does not divide right width $r",
                cn.pos
              )
          else warn(Warning.WidthMismatch, s"Left width $l does not match right width $r", cn.pos)
      cn.right.foreach { rp =>
        if reactions.exists { (r, rm) =>
            overlap(cm, rm) && r.effects.exists {
              case ast.Effect.Ref(e) => sameVar(e, rp)
              case _                 => false
            }
          }
        then
          err(
            s"Cannot connect: Port named '${rp.variable}' is already effect of a reaction.",
            rp.pos
          )
        if connections.exists((o, om) =>
            (o ne cn) && overlap(cm, om) && o.right.exists(sameVar(_, rp))
          )
        then
          err(
            s"Cannot connect: Port named '${rp.variable}' may only appear once on the right side of a connection.",
            rp.pos
          )
      }
    }

    // Upstream checkInitialMode.
    val ms = all.collect { case m: ast.Mode => m }
    if ms.nonEmpty then
      if ms.count(_.initial) == 0 then
        err("Every modal reactor requires one initial mode.", c.cls.pos)
      ms.filter(_.initial)
        .drop(1)
        .foreach(m => err("A modal reactor can only have one initial mode.", m.pos))

    // Upstream checkMissingStateResetInMode: state of a mode entered with reset must be reset.
    val resetModes = ms.filter { m =>
      placed.exists {
        case Placed(r: ast.Reaction, _, Some(_)) =>
          r.effects.exists {
            case ast.Effect.Transition(ast.TransitionKind.Reset, n) => m.name.contains(n)
            case ast.Effect.Ref(ast.VarRef(None, n, _, _))          => m.name.contains(n)
            case _                                                  => false
          }
        case _ => false
      }
    }
    resetModes.foreach { m =>
      val states = m.members.collect { case s: ast.StateVar => s }
      if states.nonEmpty && !hasResetReaction(m.members) then
        states.filterNot(_.reset).foreach { s =>
          err(
            s"State variable is not reset upon mode entry: ${s.name}. It is neither marked for automatic reset nor is there a reset reaction.",
            s.pos
          )
        }
      m.members.foreach {
        case i: ast.Instantiation =>
          val bad = unresetState(prog, elab, classes, i)
          if bad.nonEmpty then
            err(
              s"This reactor contains state variables that are not reset upon mode entry: ${bad.mkString(", ")}. The state variables are neither marked for automatic reset nor have a dedicated reset reaction. It is unsafe to instantiate this reactor inside a mode entered with reset.",
              i.pos
            )
        case _ => ()
      }
    }

  /** Upstream `checkExpressionIsTime`. A code expression is left to the target compiler (as for the
    * C++ target).
    */
  private def checkTime(
      e: ast.Expr,
      pos: ast.Pos,
      what: String,
      params: Vector[ast.Parameter],
      err: (String, ast.Pos) => Unit
  ): Unit = e match
    case ast.Expr.TimeExpr(ast.Time.Interval(_, u)) =>
      if Duration.of(1, u).isEmpty then err(s"invalid time unit $u in $what", pos)
    case ast.Expr.TimeExpr(_)                       => ()
    case ast.Expr.Lit(ast.Literal.Int(v)) if v == 0 => ()
    case ast.Expr.Lit(ast.Literal.Int(_))           => err(s"Missing time unit: $what", pos)
    case ast.Expr.ParamRef("bank_index")            => ()
    case ast.Expr.ParamRef(p)                       =>
      params.findLast(_.name == p) match
        case None    => err(s"$what: unknown parameter $p", pos)
        case Some(d) =>
          d.tpe match
            case Some(ast.Type.Named(n, _, _, _)) if !Set("Duration", "reactors.Duration")(n) =>
              err(s"Referenced parameter is not of time type: $p", pos)
            case _ => ()
    case ast.Expr.CodeExpr(_) => ()
    case _                    => err(s"Invalid time value: $what", pos)

  private def hasResetReaction(ms: Iterable[ast.Member]): Boolean =
    ms.exists {
      case r: ast.Reaction => r.triggers.contains(ast.Trigger.Reset)
      case _               => false
    }

  /** State variables of `i`'s class and its contained classes that a reset leaves unchanged. */
  private def unresetState(
      prog: LfProgram,
      elab: Elaborator,
      classes: Map[String, ClassRef],
      i: ast.Instantiation
  ): Vector[String] =
    // (seen classes, findings so far), threaded through the depth-first walk.
    type Acc = (Set[(String, String)], Vector[String])
    def visit(acc: Acc, k: ClassRef): Acc =
      val (seen, bad) = acc
      if seen((k.file, k.name)) then acc
      else
        val ms = elab.linearize(k, k.file).flatMap(_.cls.members)
        val states = ms.collect { case s: ast.StateVar => s }
        val found =
          if states.nonEmpty && !hasResetReaction(ms) then
            states.filterNot(_.reset).map(s => s"${s.name} in ${k.name}")
          else Vector.empty
        val vis = prog.classesOf(k.file)
        allMembers(ms.toList)
          .collect { case j: ast.Instantiation => vis.get(j.reactorClass) }
          .flatten
          .foldLeft[Acc]((seen + ((k.file, k.name)), bad ++ found))(visit)
    classes.get(i.reactorClass).fold(Vector.empty[String])(visit((Set.empty, Vector.empty), _)._2)

  /** Upstream `checkUnspecifiedTransitionType`: reset and history differ for this mode. */
  private def transitionMatters(
      prog: LfProgram,
      classes: Map[String, ClassRef],
      elab: Elaborator,
      m: ast.Mode
  ): Boolean =
    def local(ms: Iterable[ast.Member]): Boolean = ms.exists {
      case _: ast.StateVar | _: ast.Timer | _: ast.Action => true
      case cn: ast.Connection                             => cn.delay.isDefined
      case _                                              => false
    }
    // `seen` holds the classes on the current path: a cycle does not count (and is an error
    // elsewhere).
    def deep(seen: Set[(String, String)], k: ClassRef): Boolean =
      !seen((k.file, k.name)) && {
        val ms = elab.linearize(k, k.file).flatMap(_.cls.members)
        val inner = seen + ((k.file, k.name))
        ms.exists(_.isInstanceOf[ast.Mode]) || local(allMembers(ms.toList)) ||
        allMembers(ms.toList).exists {
          case j: ast.Instantiation =>
            prog.classesOf(k.file).get(j.reactorClass).exists(deep(inner, _))
          case _ => false
        }
      }
    local(m.members) || m.members.exists {
      case i: ast.Instantiation => classes.get(i.reactorClass).exists(deep(Set.empty, _))
      case _                    => false
    }

  private def insideModes(prog: LfProgram, c: ClassRef): Boolean =
    prog.model.reactors.exists(r =>
      r.members.exists {
        case m: ast.Mode =>
          m.members.exists {
            case i: ast.Instantiation => i.reactorClass == c.name
            case _                    => false
          }
        case _ => false
      }
    )
