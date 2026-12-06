package reactors.tools

import reactors.{AssemblyError, Duration}
import reactors.lf as ast

/** Semantic checks of an LF program: names, references, directions, modes, times, and (through
  * elaboration and assembly) widths, multiple sources and causality loops.
  */
object Validator:

  /** Names a main or federated reactor's parameter may not have: flags of the generated `main`
    * (upstream C: fast, timeout, keepalive, workers, id, rti, help; this project: trace, federate).
    */
  val reservedParams: Set[String] =
    Set("fast", "timeout", "keepalive", "workers", "id", "rti", "help", "trace", "federate")

  val knownTargets: Set[String] =
    Set("C", "CCpp", "Cpp", "Python", "TypeScript", "Rust", "uC", "Polyglot", "Scala")

  def validate(prog: LfProgram): Vector[Diagnostic] =
    val b = Vector.newBuilder[Diagnostic]
    val file = prog.file
    def err(m: String, p: ast.Pos) = b += Diagnostic(Severity.Error, m, file, p)
    def warn(m: String, p: ast.Pos) = b += Diagnostic(Severity.Warning, m, file, p)
    val model = prog.model

    model.target match
      case None    => warn("no target declaration", ast.Pos.none)
      case Some(t) => if !knownTargets(t.name) then err(s"unknown target ${t.name}", t.pos)

    val mains = model.reactors.filter(_.kind != ast.ReactorKind.Plain)
    if mains.size > 1 then err("more than one main or federated reactor", mains(1).pos)
    model.reactors.groupBy(_.name).foreach {
      case (Some(n), rs) if rs.size > 1 => err(s"duplicate reactor class $n", rs(1).pos)
      case _                            => ()
    }
    model.reactors.foreach(r =>
      if r.name.isEmpty && r.kind == ast.ReactorKind.Plain then
        err("only the main reactor may be unnamed", r.pos)
    )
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
          warn(s"package import <$p> is not supported; its classes are unknown", i.pos)
        case _ => ()
    )

    val elab = Elaborator(prog)
    model.reactors.foreach(r => checkReactor(prog, elab, ClassRef(r, file), err, warn))

    // Structure: elaborate every class (main with its own defaults) and assemble.
    if !b.result().exists(_.isError) then
      model.reactors.foreach { r =>
        val c = ClassRef(r, file)
        val generic = r.typeParams.nonEmpty
        try
          val e = Elaborator(prog)
          val inst = e.instantiate(c, Map.empty, None)
          b ++= e.diagnostics
          if !e.diagnostics.exists(_.isError) then
            val asm = reactors.Assembly.of(inst)
            asm.warnings.foreach(w => warn(w, r.pos))
        catch
          case ae: AssemblyError =>
            val msgs = if generic then ae.errors.filterNot(_.contains("cannot")) else ae.errors
            msgs.foreach(m => err(m, r.pos))
      }
    b.result().distinct

  private def checkReactor(
      prog: LfProgram,
      elab: Elaborator,
      c: ClassRef,
      err: (String, ast.Pos) => Unit,
      warn: (String, ast.Pos) => Unit
  ): Unit =
    val chain = elab.linearize(c, c.file)
    val all = chain.flatMap(_.cls.members)
    val inModes = all.collect { case m: ast.Mode => m.members }.flatten
    val members = all ++ inModes
    val params = chain.flatMap(_.cls.params).map(_.name).toSet ++ Set("bank_index")
    val classes = prog.classesOf(c.file)

    // Parameters (upstream LFValidator.checkParameter).
    c.cls.params.foreach { p =>
      p.init match
        case None if c.cls.kind != ast.ReactorKind.Plain =>
          err(s"parameter ${p.name} must have a default value", c.cls.pos)
        case Some(ast.Initializer.Assign(ast.Expr.ParamRef(q))) =>
          err(s"parameter ${p.name} cannot be initialized using parameter $q", c.cls.pos)
        case _ => ()
      if c.cls.kind != ast.ReactorKind.Plain && reservedParams(p.name) then
        err(s"parameter ${p.name} conflicts with a built-in command-line option", c.cls.pos)
    }

    // Names may repeat across modes (mode-local scopes), so count per scope.
    val topNames = all.collect {
      case x: ast.Input                    => x.name -> x.pos
      case x: ast.Output                   => x.name -> x.pos
      case x: ast.Timer                    => x.name -> x.pos
      case x: ast.Action                   => x.name -> x.pos
      case x: ast.Instantiation            => x.name -> x.pos
      case x: ast.StateVar                 => x.name -> x.pos
      case x: ast.Mode if x.name.isDefined => x.name.get -> x.pos
    }
    topNames
      .groupBy(_._1)
      .foreach((n, xs) => if xs.size > 1 then err(s"duplicate name $n", xs(1)._2))

    val inputs = members.collect { case x: ast.Input => x.name }.toSet
    val outputs = members.collect { case x: ast.Output => x.name }.toSet
    val timers = members.collect { case x: ast.Timer => x.name }.toSet
    val actions = members.collect { case x: ast.Action => x.name }.toSet ++
      members.collect { case x: ast.Watchdog => x.name }
    val modes = members.collect { case x: ast.Mode => x.name.getOrElse("") }.toSet
    val insts = members.collect { case x: ast.Instantiation => x }
    val instClass: Map[String, Option[ClassRef]] =
      insts.map(i => i.name -> classes.get(i.reactorClass)).toMap

    insts.foreach { i =>
      Elaborator
        .maxwaitOf(i, c.cls.kind == ast.ReactorKind.Federated)
        .foreach(_.left.foreach(err(_, i.pos)))
      classes.get(i.reactorClass) match
        case None    => err(s"unknown reactor class ${i.reactorClass}", i.pos)
        case Some(k) =>
          val ps = elab.linearize(k, k.file).flatMap(_.cls.params).map(_.name).toSet
          i.args.foreach(a =>
            if !ps(a.param) then err(s"${i.reactorClass} has no parameter ${a.param}", i.pos)
          )
          // A parameter without a default needs an argument (upstream: a default is required).
          elab
            .linearize(k, k.file)
            .flatMap(_.cls.params)
            .filter(p => p.init.isEmpty && p.name != "bank_index")
            .filterNot(p => i.args.exists(_.param == p.name))
            .distinctBy(_.name)
            .foreach(p =>
              err(
                s"parameter ${p.name} must have a default value or an argument in ${i.name}",
                i.pos
              )
            )
          if k.cls.kind != ast.ReactorKind.Plain then
            err(s"cannot instantiate main reactor ${k.name}", i.pos)
    }

    def childPorts(inst: String): Option[(Set[String], Set[String])] =
      instClass.get(inst).flatten.map { k =>
        val ms = elab.linearize(k, k.file).flatMap(_.cls.members)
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

    def checkTime(e: ast.Expr, pos: ast.Pos, what: String): Unit = e match
      case ast.Expr.TimeExpr(ast.Time.Interval(_, u)) =>
        if Duration.of(1, u).isEmpty then err(s"invalid time unit $u in $what", pos)
      case ast.Expr.Lit(ast.Literal.Int(v)) if v != 0 =>
        err(s"$what: a non-zero time needs a unit", pos)
      case ast.Expr.ParamRef(p) if !params(p) => err(s"$what: unknown parameter $p", pos)
      case _                                  => ()

    members.foreach {
      case t: ast.Timer =>
        t.offset.foreach(checkTime(_, t.pos, s"timer ${t.name}"))
        t.period.foreach(checkTime(_, t.pos, s"timer ${t.name}"))
      case a: ast.Action =>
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
          if !Set("defer", "drop", "replace", "update")(p) then
            err(s"unknown spacing policy \"$p\"", a.pos)
        }
      case r: ast.Reaction =>
        r.triggers.foreach {
          case ast.Trigger.Ref(ref) =>
            kind(ref) match
              case Some("in" | "child-out" | "timer" | "action") => ()
              case Some(k) => err(s"${elab.show(ref)} ($k) cannot trigger a reaction", ref.pos)
              case None    => err(s"unknown trigger ${elab.show(ref)}", ref.pos)
          case ast.Trigger.Reset =>
            if modes.isEmpty && !insideModes(prog, c) then
              warn("reset trigger outside a modal context", r.pos)
          case _ => ()
        }
        r.sources.foreach { ref =>
          kind(ref) match
            case Some("in" | "child-out") => ()
            case Some(k) => err(s"${elab.show(ref)} ($k) cannot be a source", ref.pos)
            case None    => err(s"unknown source ${elab.show(ref)}", ref.pos)
        }
        r.effects.foreach {
          case ast.Effect.Ref(ref) =>
            kind(ref) match
              case Some("out" | "child-in" | "action" | "mode") => ()
              case Some(k) => err(s"${elab.show(ref)} ($k) cannot be an effect", ref.pos)
              case None    => err(s"unknown effect ${elab.show(ref)}", ref.pos)
          case ast.Effect.Transition(_, m) => if !modes(m) then err(s"unknown mode $m", r.pos)
        }
        r.deadline.foreach(d => checkTime(d.delay, r.pos, "deadline"))
        val mutTargets = Set("TypeScript", "Scala")
        if r.mutation && !prog.model.target.exists(t => mutTargets(t.name)) then
          warn("mutations are only supported by the TypeScript and Scala targets", r.pos)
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
        cn.delay.foreach(checkTime(_, cn.pos, "after"))
      case _ => ()
    }

    val ms = all.collect { case m: ast.Mode => m }
    if ms.nonEmpty && ms.count(_.initial) != 1 then
      err(s"${c.name} must have exactly one initial mode", c.cls.pos)
    ms.flatMap(_.members).foreach {
      case p: ast.Input  => err("ports cannot be declared inside a mode", p.pos)
      case p: ast.Output => err("ports cannot be declared inside a mode", p.pos)
      case _             => ()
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
