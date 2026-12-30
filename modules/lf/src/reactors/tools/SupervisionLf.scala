package reactors.tools

import reactors.*
import reactors.lf as ast

/** LF form of supervision (own extension, LF has none). A supervisor is a logical action of type
  * `Vector[Fault]` with an attribute; the action is the supervisor's `faults` event:
  * {{{
  * @supervise(children = "p, workers", scope = "one_for_all", default = "restart",
  *   restart_after = 10 ms, max_restarts = 3, within = 1 sec, watch = "p.wd",
  *   on_watchdog_expired = "reset(Backup)")
  * logical action sup: Vector[Fault]
  * }}}
  * `children` are instances (a bank means all its members) declared in the same body. `watch` names
  * watchdogs of those children (`bank.wd`: of every member). Directives: `resume`, `restart`,
  * `stop`, `escalate`, `reset(Mode)`, `history(Mode)`. Rules: `on_crashed`, `on_deadline_missed`,
  * `on_watchdog_expired`, `on_tardy`, `on_too_many_restarts`, `on_escalated`. `@deadline_fault` on
  * a reaction with `deadline(d)` and no handler reports a miss as `Fault.DeadlineMissed`.
  */
object SupervisionLf:
  val name = "supervise"
  val deadlineFault = "deadline_fault"

  /** A directive with the mode by name. */
  enum Dir derives CanEqual:
    case Resume, Restart, Stop, Escalate
    case Switch(mode: String, history: Boolean)

  final case class Spec(
      children: Vector[String],
      scope: RestartScope = RestartScope.OneForOne,
      default: Dir = Dir.Restart,
      rules: Vector[(FaultKind, Dir)] = Vector.empty,
      restartAfter: Option[ast.Time] = None,
      maxRestarts: Option[Int] = None,
      within: Option[ast.Time] = None,
      watch: Vector[(String, String)] = Vector.empty
  )

  private def snake(s: String): String = s.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase
  def ruleKey(k: FaultKind): String = "on_" + snake(k.toString)
  def scopeText(s: RestartScope): String = snake(s.toString)

  def dirText(d: Dir): String = d match
    case Dir.Switch(m, h) => s"${if h then "history" else "reset"}($m)"
    case other            => other.toString.toLowerCase

  private val switchRe = "(reset|history)\\(\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*\\)".r

  def parseDir(s: String): Option[Dir] = s.trim match
    case "resume"                       => Some(Dir.Resume)
    case "restart"                      => Some(Dir.Restart)
    case "stop"                         => Some(Dir.Stop)
    case "escalate"                     => Some(Dir.Escalate)
    case switchRe(k: String, m: String) => Some(Dir.Switch(m, k == "history"))
    case _                              => None

  def toDirective(d: Dir, mode: String => Option[Mode[?]]): Either[String, Directive] = d match
    case Dir.Resume       => Right(Directive.Resume)
    case Dir.Restart      => Right(Directive.Restart)
    case Dir.Stop         => Right(Directive.Stop)
    case Dir.Escalate     => Right(Directive.Escalate)
    case Dir.Switch(m, h) =>
      mode(m)
        .map(x => Directive.Switch(if h then x.history else x.reset))
        .toRight(s"unknown mode $m")

  def fromDirective(d: Directive): Dir = d match
    case Directive.Resume    => Dir.Resume
    case Directive.Restart   => Dir.Restart
    case Directive.Stop      => Dir.Stop
    case Directive.Escalate  => Dir.Escalate
    case Directive.Switch(t) => Dir.Switch(t.mode.name, t.history)

  private val defaults = Strategy()

  def duration(t: ast.Time): Option[Duration] = t match
    case ast.Time.Interval(v, u) => Duration.of(v, u)
    case ast.Time.Forever        => Some(Duration.Forever)
    case ast.Time.Never          => Some(Duration.Never)

  def time(d: Duration): ast.Time =
    d.show match
      case "forever" => ast.Time.Forever
      case "never"   => ast.Time.Never
      case "0"       => ast.Time.Interval(0, "sec")
      case shown     =>
        val Array(v, u) = shown.split(" ")
        ast.Time.Interval(v.toLong, u)

  private[tools] def unquote(s: String): String =
    val q = if s.startsWith("\"\"\"") then 3 else if s.startsWith("\"") then 1 else 0
    s.drop(q).dropRight(q)

  private def names(s: String): Vector[String] =
    s.split(",").map(_.trim).filter(_.nonEmpty).toVector

  /** The spec of an `@supervise` attribute, or the problems with it. */
  def parse(a: ast.Attribute): Either[Vector[String], Spec] =
    // Local accumulators of the attribute walk (a tool, not the model); they do not escape.
    val errs = Vector.newBuilder[String]
    var spec = Spec(Vector.empty)
    def str(n: String, v: Option[ast.Literal | ast.Time]): Option[String] = v match
      case Some(ast.Literal.Str(raw)) => Some(unquote(raw))
      case _                          =>
        errs += s"@supervise: $n needs a string"
        None
    def tm(n: String, v: Option[ast.Literal | ast.Time]): Option[ast.Time] = v match
      case Some(t: ast.Time) if duration(t).isDefined => Some(t)
      case Some(ast.Literal.Int(z)) if z == 0         => Some(ast.Time.Interval(0, "sec"))
      case _                                          =>
        errs += s"@supervise: $n needs a time"
        None
    def dir(n: String, v: Option[ast.Literal | ast.Time]): Option[Dir] =
      str(n, v).flatMap { s =>
        val d = parseDir(s)
        if d.isEmpty then errs += s"@supervise: unknown directive \"$s\" for $n"
        d
      }
    val kinds = FaultKind.values.map(k => ruleKey(k) -> k).toMap
    val scopes = RestartScope.values.map(s => scopeText(s) -> s).toMap
    a.params.foreach { p =>
      (p.name, p.value) match
        case (Some("children"), v) =>
          str("children", v).foreach(s => spec = spec.copy(children = names(s)))
        case (Some("scope"), v) =>
          str("scope", v).foreach { s =>
            scopes.get(s) match
              case Some(x) => spec = spec.copy(scope = x)
              case None    => errs += s"@supervise: unknown scope \"$s\""
          }
        case (Some("default"), v) => dir("default", v).foreach(d => spec = spec.copy(default = d))
        case (Some("restart_after"), v) =>
          tm("restart_after", v).foreach(t => spec = spec.copy(restartAfter = Some(t)))
        case (Some("within"), v) => tm("within", v).foreach(t => spec = spec.copy(within = Some(t)))
        case (Some("max_restarts"), v) =>
          v match
            case Some(ast.Literal.Int(n)) if n >= 0 => spec = spec.copy(maxRestarts = Some(n.toInt))
            case _ => errs += "@supervise: max_restarts needs a non-negative integer"
        case (Some("watch"), v) =>
          str("watch", v).foreach { s =>
            names(s).foreach { w =>
              w.split('.') match
                case Array(c, x) => spec = spec.copy(watch = spec.watch :+ (c -> x))
                case _           => errs += s"@supervise: watch entry \"$w\" must be child.watchdog"
            }
          }
        case (Some(k), v) if kinds.contains(k) =>
          dir(k, v).foreach(d => spec = spec.copy(rules = spec.rules :+ (kinds(k) -> d)))
        case (n, _) => errs += s"@supervise: unknown parameter ${n.getOrElse("(unnamed)")}"
    }
    if spec.children.isEmpty then errs += "@supervise: children is missing or empty"
    val e = errs.result()
    if e.isEmpty then Right(spec) else Left(e)

  /** The attribute of a spec; parameters with default values are left out. */
  def attribute(s: Spec): ast.Attribute =
    def strP(n: String, v: String) = ast.AttrParam(Some(n), Some(ast.Literal.Str("\"" + v + "\"")))
    def timeP(n: String, t: ast.Time) = ast.AttrParam(Some(n), Some(t))
    val ps = List(
      Some(strP("children", s.children.mkString(", "))),
      Option.when(s.scope != defaults.scope)(strP("scope", scopeText(s.scope))),
      Option.when(s.default != Dir.Restart)(strP("default", dirText(s.default))),
      s.restartAfter.map(timeP("restart_after", _)),
      s.maxRestarts.map(n => ast.AttrParam(Some("max_restarts"), Some(ast.Literal.Int(n)))),
      s.within.map(timeP("within", _)),
      Option.when(s.watch.nonEmpty)(strP("watch", s.watch.map((c, w) => s"$c.$w").mkString(", ")))
    ).flatten ++ s.rules.map((k, d) => strP(ruleKey(k), dirText(d)))
    ast.Attribute(name, ps)

  /** The spec of a supervisor in `owner`, or why it cannot be written in LF. */
  def specOf(owner: Reactor, s: Supervisor): Either[String, Spec] =
    def nameOf(c: Reactor): Either[String, String] =
      owner.children.find(_.members.exists(_ eq c)) match
        case Some(b: Bank[?]) =>
          if b.members.forall(m => s.children.exists(_ eq m)) then Right(b.name)
          else Left(s"supervisor ${s.name}: single bank members cannot be supervised in LF")
        case Some(k) => Right(k.name)
        case None    => Left(s"supervisor ${s.name}: $c is not a child of $owner")
    def watchdogOwner(w: Watchdog): Option[Reactor] =
      owner.children.flatMap(_.members).find(_.watchdogs.exists(_ eq w))
    val st = s.strategy
    for
      _ <- Either.cond(
        st.crashRules.isEmpty,
        (),
        s"supervisor ${s.name}: rules by exception type (onCrash) have no LF form"
      )
      children <- s.children.foldLeft[Either[String, Vector[String]]](Right(Vector.empty))(
        (acc, c) => acc.flatMap(v => nameOf(c).map(v :+ _))
      )
      watch <- st.watched.foldLeft[Either[String, Vector[(String, String)]]](Right(Vector.empty))(
        (acc, w) =>
          acc.flatMap(v =>
            watchdogOwner(w) match
              case None =>
                Left(s"supervisor ${s.name}: watchdog ${w.name} is not in a direct child")
              case Some(c) => nameOf(c).map(n => v :+ (n -> w.name))
          )
      )
    yield Spec(
      children.distinct,
      st.scope,
      fromDirective(st.default),
      st.rules.map((k, d) => k -> fromDirective(d)),
      Option.when(st.restartDelay != defaults.restartDelay)(time(st.restartDelay)),
      Option.when(st.maxRestarts != defaults.maxRestarts)(st.maxRestarts),
      Option.when(st.within != defaults.within)(time(st.within)),
      watch.distinct
    )
