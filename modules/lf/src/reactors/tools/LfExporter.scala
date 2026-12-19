package reactors.tools

import reactors.*
import reactors.lf as ast

/** Scala reactor program to LF (`target Scala`). Uses the declarations recorded by the DSL and the
  * reaction bodies captured at compile time. One LF class per Scala class (the first instance
  * defines it). Limits: base classes are flattened; type arguments of instances are lost; single
  * channels of multiports or single bank members cannot be referenced in LF.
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
          case timeRe(v, u) if Duration.of(1, u).isDefined =>
            ast.Expr.TimeExpr(ast.Time.Interval(v.toLong, u))
          case "forever"                                => ast.Expr.TimeExpr(ast.Time.Forever)
          case "never"                                  => ast.Expr.TimeExpr(ast.Time.Never)
          case _ if s.matches("[A-Za-z_][A-Za-z0-9_]*") => ast.Expr.ParamRef(s)
          case _ if s.startsWith("\"") && s.endsWith("\"") && s.length >= 2 =>
            ast.Expr.Lit(ast.Literal.Str(s))
          case _ if s.startsWith("{=") && s.endsWith("=}") =>
            ast.Expr.CodeExpr(ast.Code(s.drop(2).dropRight(2).trim))
          case _ => ast.Expr.CodeExpr(ast.Code(s))

  /** Target code of a body. Multi-line code starts on its own line: `Code.normalize` drops the
    * indentation of a first line that follows `{=`, and nested lines would lose theirs.
    */
  def body(src: String): ast.Code = ast.Code(if src.contains('\n') then "\n" + src else src)

  private def isTime(t: String) = t == "Duration" || t == "time"

  /** Class default of a parameter. */
  def defaultOf(p: Decl.ParamDecl): ast.Expr =
    (p.value, p.defaultSource.trim) match
      case (_: Long, s) if isTime(p.typeName) && s.matches("-?\\d+") =>
        timeExpr(Duration.nanos(s.toLong))
      case (_, s) if s.isEmpty => valueOf(p)
      case (_, s)              => exprOf(p.typeName, s, None)

  /** Actual value of a parameter in one instance. */
  def valueOf(p: Decl.ParamDecl): ast.Expr = p.value match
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

  private final class Exporter:
    val errors = Vector.newBuilder[String]
    val warnings = Vector.newBuilder[String]

    def model(main: Reactor, cfg: Option[RunConfig]): ast.Model =
      val seen = scala.collection.mutable.LinkedHashMap.empty[String, Reactor]
      def walk(r: Reactor): Unit =
        r.decls.foreach {
          case Decl.ChildDecl(_, _, ms, _) =>
            ms.foreach { c =>
              if !seen.contains(c.className) then seen(c.className) = c
              walk(c)
            }
          case _ => ()
        }
      walk(main)
      seen.remove(main.className)
      val kind = main match
        case _: Federation => ast.ReactorKind.Federated
        case _             => ast.ReactorKind.Main
      val classes = seen.values.toList.map(reactorClass(_, ast.ReactorKind.Plain)) :+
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
          ) ++
          Option.when(c.seed != 0L)(
            ast.KeyValue("seed", ast.Element.Lit(ast.Literal.Int(c.seed)))
          )
      }
      ast.TargetDecl("Scala", Option.when(pairs.nonEmpty)(ast.KeyValues(pairs)))()

    private def params(r: Reactor): Vector[Decl.ParamDecl] =
      r.decls.collect { case p: Decl.ParamDecl => p }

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

    /** Top-level members (modes as placeholders) and members of each mode, in order. */
    private def members(r: Reactor): (List[Either[Mode, ast.Member]], Map[Mode, List[ast.Member]]) =
      val top = List.newBuilder[Either[Mode, ast.Member]]
      val inMode = scala.collection.mutable.LinkedHashMap.empty[Mode, List[ast.Member]]
      def put(m: Option[Mode], x: ast.Member): Unit = m match
        case Some(mode) => inMode(mode) = inMode.getOrElse(mode, Nil) :+ x
        case None       => top += Right(x)
      r.decls.foreach {
        case Decl.PortDecl(p) =>
          val (isIn, w, tn) = p match
            case mp: MultiPort[?] =>
              (mp.isInput, Some(width(mp.widthSource, mp.width)), mp.typeName)
            case q: Port[?] => (q.isInput, None, q.typeName)
          val t = typeOf(tn)
          put(
            None,
            if isIn then ast.Input(Nil, false, w, p.name, t)() else ast.Output(Nil, w, p.name, t)()
          )
        case Decl.TimerDecl(t) =>
          val noArgs = t.offset.isZero && t.period.isEmpty
          put(
            t.mode,
            ast.Timer(
              Nil,
              t.name,
              Option.when(!noArgs)(src(r, t, "offset").getOrElse(timeExpr(t.offset))),
              t.period.map(p => src(r, t, "period").getOrElse(timeExpr(p)))
            )()
          )
        case Decl.ActionDecl(a) =>
          val pol =
            Option.when(a.policy != Policy.Defer)("\"" + a.policy.toString.toLowerCase + "\"")
          val spacing = a.minSpacing.map(timeExpr)
          val delay = Option
            .when(!a.minDelay.isZero || spacing.isDefined || pol.isDefined)(timeExpr(a.minDelay))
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
        case Decl.SupervisorDecl(sv) =>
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
        case Decl.WatchdogDecl(w) =>
          put(
            w.mode,
            ast.Watchdog(
              Nil,
              w.name,
              src(r, w, "timeout").getOrElse(timeExpr(w.timeout)),
              w.effects.toList.collect { case a: Action[?] =>
                ast.Effect.Ref(ast.VarRef(None, a.name, false, None)())
              },
              body(w.handler.source)
            )()
          )
        case Decl.StateDecl(s) =>
          put(
            s.mode,
            ast.StateVar(
              Nil,
              s.reset,
              s.name,
              typeOf(s.typeName),
              Some(ast.Initializer.Assign(exprOf(s.typeName, s.initSource, None)))
            )()
          )
        case Decl.ChildDecl(n, m, ms, bank) =>
          ms.headOption.foreach { c =>
            val defaults = seenDefaults(c)
            val key: AnyRef = if bank then ms else c
            val args = params(c).filterNot(p => bank && p.name == "bank_index").flatMap { p =>
              val e = src(r, key, s"arg:${p.name}").getOrElse(valueOf(p))
              Option.when(!defaults.get(p.name).map(canon).contains(canon(e)))(
                ast.Assignment(p.name, ast.Initializer.Assign(e))
              )
            }
            val w = Option.when(bank)(
              r.lfSourceOf(ms, "width") match
                case Some(p) if p.matches("[A-Za-z_][A-Za-z0-9_]*") =>
                  ast.WidthSpec.Terms(List(ast.WidthTerm.Param(p)))
                case _ => ast.WidthSpec.Terms(List(ast.WidthTerm.Width(ms.size)))
            )
            val spec = c.federateSpec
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
                (if c.isEnclave then List(ast.Attribute("enclave", Nil)) else Nil) ++
                  c.maxwait.map(d =>
                    ast.Attribute("maxwait", List(ast.AttrParam(None, Some(SupervisionLf.time(d)))))
                  )
            val host = spec.map(_.host).filter(_ != Host.local).map(hostText)
            put(m, ast.Instantiation(attrs, n, w, c.className, Nil, args.toList, host)())
          }
        case Decl.ConnectionDecl(c) =>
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
              c.delay.map(timeExpr),
              None
            )()
          )
        case Decl.ReactionDecl(x)                     => put(x.mode, reaction(r, x))
        case Decl.ModeDecl(m)                         => top += Left(m)
        case Decl.MethodDecl(m, n, as, ret, b, const) =>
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
        case Decl.PreambleDecl(code)    => put(None, ast.Preamble(None, body(code))())
        case Decl.ParamDecl(_, _, _, _) => ()
      }
      (top.result(), inMode.toMap)

    private def src(r: Reactor, el: AnyRef, field: String): Option[ast.Expr] =
      r.lfSourceOf(el, field).map(exprOf("", _, None))

    /** Default parameter values of a class. */
    private val defaultsCache = scala.collection.mutable.Map.empty[String, Map[String, ast.Expr]]
    private def seenDefaults(c: Reactor): Map[String, ast.Expr] =
      defaultsCache.getOrElseUpdate(
        c.className,
        params(c).map(p => p.name -> defaultOf(p)).toMap
      )

    private def width(src: String, w: Int): ast.WidthSpec =
      val s = src.trim
      if s.matches("[A-Za-z_][A-Za-z0-9_]*") then ast.WidthSpec.Terms(List(ast.WidthTerm.Param(s)))
      else ast.WidthSpec.Terms(List(ast.WidthTerm.Width(w)))

    private def childName(owner: Reactor, c: Reactor): Option[String] =
      if c.parent.exists(_ eq owner) && c.bankIndex.isEmpty then Some(c.name) else None

    private def ref(owner: Reactor, ps: PortSet[?]): ast.VarRef = ps match
      case i: Interleaved[?] =>
        val v = ref(owner, i.inner)
        ast.VarRef(v.container, v.variable, true, None)()
      case b: BankPorts[?] => ast.VarRef(Some(b.bank.name), b.portName, false, None)()
      case m: MultiPort[?] => elementRef(owner, m.owner, m.name)
      case p: Port[?]      =>
        p.multiport match
          case Some((mp, i)) =>
            errors += s"${owner.fqn}: channel $i of ${mp.fqn} cannot be referenced in LF"
            elementRef(owner, mp.owner, mp.name)
          case None => elementRef(owner, p.owner, p.name)

    private def elementRef(owner: Reactor, el: Reactor, n: String): ast.VarRef =
      if el eq owner then ast.VarRef(None, n, false, None)()
      else
        childName(owner, el) match
          case Some(c) => ast.VarRef(Some(c), n, false, None)()
          case None    =>
            errors += s"${owner.fqn}: ${el.fqn}.$n cannot be referenced in LF (a single bank member?)"
            ast.VarRef(Some(el.name), n, false, None)()

    private def reaction(owner: Reactor, x: Reaction): ast.Reaction =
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
      val attrs = (x.body match
        case Body.Pure(_, _) => List(ast.Attribute("pure", Nil))
        case _               => Nil
      ) ++ Option.when(x.deadlineIsFault)(ast.Attribute(SupervisionLf.deadlineFault, Nil)) ++
        Option.when(x.readsPhysicalTime)(ast.Attribute("physical", Nil))
      // The LF code that the generator recorded, if the Scala body differs from it.
      def src(field: String, scala: String): String = owner.lfSourceOf(x, field).getOrElse(scala)
      val code = x.body match
        case Body.Empty => None
        case b          => Some(body(src("code", b.source)))
      val dl = x.deadline.map(d =>
        ast.Deadline(timeExpr(d.delay), d.handler.map(h => body(src("deadlineCode", h.source))))
      )
      val tardy =
        x.tardyHandler.map(h => ast.Lateness.Tardy(Some(body(src("tardyCode", h.source)))))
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
