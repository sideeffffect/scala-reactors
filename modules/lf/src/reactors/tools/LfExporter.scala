package reactors.tools

import reactors.*
import reactors.lf as ast

/** Scala reactor program to LF (`target Scala`). Uses the members of the definitions, their
  * recorded LF sources ([[LfExtra]]) and the reaction bodies captured at compile time. One LF class
  * per Scala class (the first instance defines it). Limits: base classes are flattened; type
  * arguments of instances are lost; single channels of multiports or single bank members cannot be
  * referenced in LF.
  */
object LfExporter:

  final case class Result(model: ast.Model, warnings: Vector[String])

  def toLf(main: Reactor, cfg: Option[RunConfig] = None): Either[Vector[String], String] =
    exportModel(main, cfg).map(r => ast.Formatter.format(r.model))

  def exportModel(main: Reactor, cfg: Option[RunConfig] = None): Either[Vector[String], Result] =
    try
      val _ = Assembly.of(main)
      val e = Exporter()
      val model = e.model(main, cfg)
      val errs = e.errors.result()
      if errs.nonEmpty then Left(errs) else Right(Result(model, e.warnings.result()))
    catch case a: AssemblyError => Left(a.errors)

  private val intRe = "-?\\d+".r
  private val timeRe = "(\\d+)\\s*([a-z]+)".r

  /** LF expression for a recorded value source. */
  def exprOf(typeName: String, source: String, value: Option[Any]): ast.Expr =
    val s = source.trim
    (typeName, value) match
      case ("Duration" | "time", Some(n: Long)) => timeExpr(Duration.nanos(n))
      case _                                    =>
        s match
          case intRe()          => ast.Expr.Lit(ast.Literal.Int(BigInt(s)))
          case "true" | "false" => ast.Expr.Lit(ast.Literal.Bool(s))
          case timeRe(v: String, u: String) if Duration.of(1, u).isDefined =>
            ast.Expr.TimeExpr(ast.Time.Interval(v.toLong, u))
          case "forever"                                => ast.Expr.TimeExpr(ast.Time.Forever)
          case "never"                                  => ast.Expr.TimeExpr(ast.Time.Never)
          case _ if s.matches("[A-Za-z_][A-Za-z0-9_]*") => ast.Expr.ParamRef(s)
          case _ if s.startsWith("\"") && s.endsWith("\"") && s.length >= 2 =>
            ast.Expr.Lit(ast.Literal.Str(s))
          case _ if s.startsWith("{=") && s.endsWith("=}") =>
            ast.Expr.CodeExpr(ast.Code(s.drop(2).dropRight(2).trim))
          case _ => ast.Expr.CodeExpr(ast.Code(s))

  /** Target code of a body, as written (generated code keeps the LF text): a lambda head such as
    * `(s, v) =>` may follow `{=` on the first line, so the text must not be moved to a new line.
    */
  def body(src: String): ast.Code = ast.Code(src)

  private def isTime(t: String) = t == "Duration" || t == "time"

  /** Class default of a parameter. */
  def defaultOf(p: LfExtra.Param): ast.Expr =
    (p.value, p.defaultSource.trim) match
      case (_: Long, s) if isTime(p.typeName) && s.matches("-?\\d+") =>
        timeExpr(Duration.nanos(s.toLong))
      case (_, s) if s.isEmpty => valueOf(p)
      case (_, s)              => exprOf(p.typeName, s, None)

  /** Actual value of a parameter in one instance. */
  def valueOf(p: LfExtra.Param): ast.Expr = p.value match
    case n: Long if isTime(p.typeName) => timeExpr(Duration.nanos(n))
    case s: String                     => ast.Expr.Lit(ast.Literal.Str(ShowValue(s)))
    case v                             => exprOf(p.typeName, ShowValue(v), None)

  /** Comparable form: times in nanoseconds. */
  def canon(e: ast.Expr): Any = e match
    case ast.Expr.TimeExpr(ast.Time.Interval(v, u)) => Duration.of(v, u).map(_.toNanos)
    case ast.Expr.Lit(ast.Literal.Int(v)) if v == 0 => Some(0L)
    case other                                      => other

  /** `@allow("id", ...)` for the kinds a connection allows, in declaration order. */
  def allowAttr(ks: Set[Warning]): List[ast.Attribute] =
    if ks.isEmpty then Nil
    else
      val ps = ks.toList
        .sortBy(_.ordinal)
        .map(k => ast.AttrParam(None, Some(ast.Literal.Str(s"\"${k.id}\""))))
      List(ast.Attribute(Allows.name, ps))

  def timeExpr(d: Duration): ast.Expr =
    d.show match
      case "0"       => ast.Expr.Lit(ast.Literal.Int(0))
      case "forever" => ast.Expr.TimeExpr(ast.Time.Forever)
      case "never"   => ast.Expr.TimeExpr(ast.Time.Never)
      case shown     =>
        val Array(v, u) = shown.split(" ")
        ast.Expr.TimeExpr(ast.Time.Interval(v.toLong, u))

  def typeOf(t: String): Option[ast.Type] = t.trim match
    case ""                  => None
    case "time" | "Duration" => Some(ast.Type.TimeType)
    case n if n.matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*") =>
      Some(ast.Type.Named(n, Nil, 0, None))
    case other => Some(ast.Type.CodeType(ast.Code(other)))

  // Collects errors and warnings while one export walks the program.
  private final class Exporter:
    val errors = Vector.newBuilder[String]
    val warnings = Vector.newBuilder[String]

    def model(main: Reactor, cfg: Option[RunConfig]): ast.Model =
      def walk(r: Reactor): Vector[Reactor] =
        r.children.flatMap(_.members).flatMap(c => c +: walk(c))
      val classes0 = walk(main).distinctBy(_.className).filterNot(_.className == main.className)
      val kind = main match
        case _: Federation => ast.ReactorKind.Federated
        case _             => ast.ReactorKind.Main
      val classes = classes0.toList.map(reactorClass(_, ast.ReactorKind.Plain)) :+
        reactorClass(main, kind)
      ast.Model(Some(target(cfg, main)), Nil, Nil, classes)

    private def target(cfg: Option[RunConfig], main: Reactor): ast.TargetDecl =
      // Always explicit: upstream LF defaults to centralized, this generator to decentralized.
      val coordination = main match
        case f: Federation =>
          val c =
            if f.coordination == Coordination.Centralized then "centralized" else "decentralized"
          List(ast.KeyValue("coordination", ast.Element.Path(c)))
        case _ => Nil
      val pairs = coordination ++ cfg.toList.flatMap { c =>
        c.timeout.toList.map(d =>
          timeExpr(d) match
            case ast.Expr.TimeExpr(t) => ast.KeyValue("timeout", ast.Element.TimeValue(t))
            case _ => ast.KeyValue("timeout", ast.Element.Lit(ast.Literal.Int(0)))
        ) ++
          Option.when(c.fast)(ast.KeyValue("fast", ast.Element.Lit(ast.Literal.Bool("true")))) ++
          // A federation runs with keepalive anyway (lfc, 023 FederatedProgramKeepsAlive).
          Option.when(c.keepalive && !main.isInstanceOf[Federation])(
            ast.KeyValue("keepalive", ast.Element.Lit(ast.Literal.Bool("true")))
          ) ++
          Option.when(c.workers != 1)(
            ast.KeyValue("workers", ast.Element.Lit(ast.Literal.Int(c.workers)))
          )
      }
      ast.TargetDecl("Scala", Option.when(pairs.nonEmpty)(ast.KeyValues(pairs)))()

    private def params(r: Reactor): Vector[LfExtra.Param] =
      r.lfExtras.collect { case p: LfExtra.Param => p }

    private def reactorClass(r: Reactor, kind: ast.ReactorKind): ast.Reactor =
      val ps = params(r).map { p =>
        ast.Parameter(
          Nil,
          p.name,
          typeOf(p.typeName),
          Some(ast.Initializer.Assign(defaultOf(p)))
        )
      }
      val (top, byMode) = members(r)
      val withModes = top.flatMap {
        case Left(m)  => Some(ast.Mode(m.initial, Some(m.name), byMode.getOrElse(m, Nil))())
        case Right(x) => Some(x)
      }
      ast.Reactor(
        Nil,
        kind,
        realtime = false,
        Some(r.className),
        r.typeParams.toList.map(t => ast.TypeParam.Ids(List(t))),
        ps.toList,
        r match
          case f: Federation if f.rti != Host("localhost", Host.DefaultPort) =>
            Some(hostText(f.rti))
          case _ => None
        ,
        Nil,
        withModes
      )()

    /** Top-level members (modes as placeholders) and members of each mode. Declarations first, then
      * connections, then reactions in priority order; a mode's placeholder comes before its first
      * reaction.
      */
    private def members(
        r: Reactor
    ): (List[Either[Mode[?], ast.Member]], Map[Mode[?], List[ast.Member]]) =
      val placed = Vector.newBuilder[(Option[Mode[?]], ast.Member)]
      def put(m: Option[Mode[?]], x: ast.Member): Unit = placed += (m -> x)
      r.lfExtras.foreach {
        case LfExtra.Preamble(code) => put(None, ast.Preamble(None, body(code))())
        case _                      => ()
      }
      (r.inputs ++ r.outputs).foreach { p =>
        val (isIn, w, tn) = p match
          case mp: MultiPort[?] =>
            (mp.isInput, Some(width(mp.widthSource, mp.width)), mp.typeName)
          case q: Port[?] => (q.isInput, None, q.typeName)
        val t = typeOf(tn)
        put(
          None,
          if isIn then ast.Input(Nil, false, w, p.name, t)() else ast.Output(Nil, w, p.name, t)()
        )
      }
      r.timers.foreach { t =>
        val noArgs = t.offset.isZero && t.period.isEmpty
        put(
          t.mode,
          ast.Timer(
            Nil,
            t.name,
            Option.when(!noArgs)(fieldSrc(t.lfSources, "offset").getOrElse(timeExpr(t.offset))),
            t.period.map(p => fieldSrc(t.lfSources, "period").getOrElse(timeExpr(p)))
          )()
        )
      }
      r.actions.foreach { a =>
        val pol =
          Option.when(a.policy != Policy.Defer)("\"" + a.policy.toString.toLowerCase + "\"")
        val spacing =
          a.minSpacing.map(d => fieldSrc(a.lfSources, "minSpacing").getOrElse(timeExpr(d)))
        val delay = Option
          .when(!a.minDelay.isZero || spacing.isDefined || pol.isDefined)(
            fieldSrc(a.lfSources, "minDelay").getOrElse(timeExpr(a.minDelay))
          )
        put(
          a.mode,
          ast.Action(
            Nil,
            Some(if a.physical then ast.ActionOrigin.Physical else ast.ActionOrigin.Logical),
            a.name,
            delay,
            spacing.orElse(pol.map(_ => timeExpr(Duration.Zero))),
            pol,
            typeOf(a.typeName)
          )()
        )
      }
      r.supervisors.foreach { sv =>
        SupervisionLf.specOf(r, sv) match
          case Left(e)     => errors += e
          case Right(spec) =>
            val faultType = ast.Type.Named("Fault", Nil, 0, None)
            put(
              sv.mode,
              ast.Action(
                List(SupervisionLf.attribute(spec)),
                Some(ast.ActionOrigin.Logical),
                sv.name,
                None,
                None,
                None,
                Some(ast.Type.Named("Vector", List(faultType), 0, None))
              )()
            )
      }
      r.watchdogs.foreach { w =>
        put(
          w.mode,
          ast.Watchdog(
            Nil,
            w.name,
            src(r, w, "timeout").getOrElse(timeExpr(w.timeout)),
            w.effects.toList.collect { case a: Action[?] =>
              ast.Effect.Ref(ast.VarRef(None, a.name, false, None)())
            },
            body(w.handlerSource.getOrElse(""))
          )()
        )
      }
      r.lfExtras.foreach {
        case LfExtra.State(m, n, tn, init, reset) =>
          put(
            m,
            ast.StateVar(
              Nil,
              reset,
              n,
              typeOf(tn),
              Some(ast.Initializer.Assign(exprOf(tn, init, None)))
            )()
          )
        case LfExtra.Method(m, n, as, ret, b, const) =>
          put(
            m,
            ast.Method(
              const,
              n,
              as.toList.map((a, t) => ast.MethodArg(a, typeOf(t))),
              ret.flatMap(typeOf),
              body(b)
            )()
          )
        case _ => ()
      }
      r.children.foreach(c => child(r, c).foreach(put(c.mode, _)))
      r.connections.foreach { c =>
        val l = c.left.map(ref(r, _))
        val rt = c.right.map(ref(r, _))
        put(
          c.mode,
          ast.Connection(
            c.link
              .map(_.absentAfter)
              .filter(_ != Duration.Zero)
              .map(timeAttr("absent_after", _))
              .toList ++ allowAttr(c.allow),
            l.toList,
            c.iterated,
            c.physical,
            rt.toList,
            c.delay.map(d => fieldSrc(c.lfSources, "delay").getOrElse(timeExpr(d))),
            None
          )()
        )
      }
      val decls = placed.result()
      val rs = r.reactions.map(x => x.mode -> reaction(r, x))
      val modes: Vector[Mode[?]] = r.modes
      // Mode placeholders: before the first reaction of the mode, else after all reactions.
      val firstIn = modes.map(m => m -> rs.indexWhere(_._1.exists(_ eq m))).toMap
      val top =
        decls.collect { case (None, x) => Right(x) } ++
          rs.zipWithIndex.flatMap { case ((m, x), i) =>
            modes.filter(md => firstIn(md) == i).map(Left(_)) ++
              Option.when(m.isEmpty)(Right(x))
          } ++ modes.filter(firstIn(_) < 0).map(Left(_))
      val inMode = modes.map { m =>
        val own = (decls ++ rs).collect { case (Some(x), y) if x eq m => y }
        m -> own.toList
      }.toMap
      (top.toList, inMode)

    private def child(owner: Reactor, ch: Child[Reactor]): Option[ast.Instantiation] =
      ch.members.headOption.map { c =>
        val bank = ch.isInstanceOf[Bank[?]]
        val defaults = seenDefaults(c)
        val args = params(c).filterNot(p => bank && p.name == "bank_index").flatMap { p =>
          val e = src(owner, ch, s"arg:${p.name}").getOrElse(valueOf(p))
          Option.when(!defaults.get(p.name).map(canon).contains(canon(e)))(
            ast.Assignment(p.name, ast.Initializer.Assign(e))
          )
        }
        val w = Option.when(bank)(
          sourceOf(owner, ch, "width") match
            case Some(p) if p.matches("[A-Za-z_][A-Za-z0-9_]*") =>
              ast.WidthSpec.Terms(List(ast.WidthTerm.Param(p)))
            case _ => ast.WidthSpec.Terms(List(ast.WidthTerm.Width(ch.members.size)))
        )
        val spec = ch.federateSpec
        val attrs =
          if spec.isDefined then
            spec.flatMap(_.maxwait).map(d => timeAttr("maxwait", d)).toList ++
              spec
                .map(_.onUnhandledFault)
                .filter(_ != OnUnhandledFault.StopFederation)
                .map(p =>
                  ast.Attribute(
                    Elaborator.onUnhandledFault,
                    List(
                      ast.AttrParam(
                        None,
                        Some(ast.Literal.Str(s"\"${Elaborator.policyText(p)}\""))
                      )
                    )
                  )
                )
          else
            (if ch.enclave then List(ast.Attribute("enclave", Nil)) else Nil) ++
              ch.maxwait.map(d =>
                ast.Attribute("maxwait", List(ast.AttrParam(None, Some(SupervisionLf.time(d)))))
              )
        val host = spec.map(_.host).filter(_ != Host.local).map(hostText)
        ast.Instantiation(attrs, ch.name, w, c.className, Nil, args.toList, host)()
      }

    private def sourceOf(r: Reactor, el: AnyRef, field: String): Option[String] =
      r.lfExtras.collectFirst { case LfExtra.Source(e, f, s) if (e eq el) && f == field => s }

    private def src(r: Reactor, el: AnyRef, field: String): Option[ast.Expr] =
      sourceOf(r, el, field).map(exprOf("", _, None))

    private def fieldSrc(sources: Map[String, String], field: String): Option[ast.Expr] =
      sources.get(field).map(exprOf("", _, None))

    /** Default parameter values of a class. */
    private def seenDefaults(c: Reactor): Map[String, ast.Expr] =
      params(c).map(p => p.name -> defaultOf(p)).toMap

    private def width(src: String, w: Int): ast.WidthSpec =
      val s = src.trim
      if s.matches("[A-Za-z_][A-Za-z0-9_]*") then ast.WidthSpec.Terms(List(ast.WidthTerm.Param(s)))
      else ast.WidthSpec.Terms(List(ast.WidthTerm.Width(w)))

    /** True if `r` lists port declaration `p`. */
    private def lists(r: Reactor, p: PortDecl[?]): Boolean =
      (r.inputs ++ r.outputs).exists(_ eq p)

    private def ref(owner: Reactor, ps: PortSet[?]): ast.VarRef = ps match
      case i: Interleaved[?] =>
        val v = ref(owner, i.inner)
        ast.VarRef(v.container, v.variable, true, None)()
      case b: BankPorts[?] => ast.VarRef(Some(b.bank.name), b.portName, false, None)()
      case m: MultiPort[?] => elementRef(owner, m)
      case p: Port[?]      =>
        p.multiport match
          case Some((mp, i)) =>
            errors += s"$owner: channel $i of ${mp.name} cannot be referenced in LF"
            elementRef(owner, mp)
          case None => elementRef(owner, p)

    private def elementRef(owner: Reactor, p: PortDecl[?]): ast.VarRef =
      if lists(owner, p) then ast.VarRef(None, p.name, false, None)()
      else
        owner.children.find(_.members.exists(lists(_, p))) match
          case Some(_: Bank[?]) | None =>
            errors += s"$owner: port ${p.name} cannot be referenced in LF (a single bank member?)"
            ast.VarRef(None, p.name, false, None)()
          case Some(c) => ast.VarRef(Some(c.name), p.name, false, None)()

    private def reaction(owner: Reactor, x: Reaction[?]): ast.Reaction =
      val triggers = x.triggers.toList.map {
        case b: Builtin =>
          b.kind match
            case BuiltinKind.Startup  => ast.Trigger.Startup
            case BuiltinKind.Shutdown => ast.Trigger.Shutdown
            case BuiltinKind.Reset    => ast.Trigger.Reset
        case t: Timer       => ast.Trigger.Ref(ast.VarRef(None, t.name, false, None)())
        case a: Action[?]   => ast.Trigger.Ref(ast.VarRef(None, a.name, false, None)())
        case w: Watchdog    => ast.Trigger.Ref(ast.VarRef(None, w.name, false, None)())
        case ps: PortSet[?] => ast.Trigger.Ref(ref(owner, ps))
      }
      val sources = x.sources.toList.map { case ps: PortSet[?] => ref(owner, ps) }
      val effects = x.effects.toList.map {
        case ModeTransition(m, h) =>
          ast.Effect.Transition(
            if h then ast.TransitionKind.History else ast.TransitionKind.Reset,
            m.name
          )
        case a: Action[?]   => ast.Effect.Ref(ast.VarRef(None, a.name, false, None)())
        case w: Watchdog    => ast.Effect.Ref(ast.VarRef(None, w.name, false, None)())
        case ps: PortSet[?] => ast.Effect.Ref(ref(owner, ps))
      }
      val attrs =
        Option.when(x.deadlineIsFault)(ast.Attribute(SupervisionLf.deadlineFault, Nil)).toList
      val code = x.body match
        case Body.Empty() => None
        case b            => Some(body(b.source))
      val dl = x.deadline.map(d =>
        ast.Deadline(
          fieldSrc(x.lfSources, "deadline").getOrElse(timeExpr(d.delay)),
          d.handler.map(h => body(h.source))
        )
      )
      val tardy = x.tardyHandler.map(h => ast.Lateness.Tardy(Some(body(h.source))))
      ast.Reaction(attrs, x.isMutation, x.label, triggers, sources, effects, code, tardy, dl)()

    /** LF host after `at`: `address:port`, IPv6 in brackets. */
    private def hostText(h: Host): String =
      val a = if h.address.contains(':') then s"[${h.address}]" else h.address
      s"$a:${h.port}"

    /** `@name(d)`, e.g. `@maxwait(10 ms)`. */
    private def timeAttr(name: String, d: Duration): ast.Attribute =
      val v: ast.Literal | ast.Time = timeExpr(d) match
        case ast.Expr.TimeExpr(t) => t
        case _                    => ast.Literal.Int(0)
      ast.Attribute(name, List(ast.AttrParam(None, Some(v))))
