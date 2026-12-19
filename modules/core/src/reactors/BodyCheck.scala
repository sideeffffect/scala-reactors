package reactors

import scala.quoted.*

/** Compile-time checks of a reaction body (also a deadline, tardy or watchdog handler and a
  * mutation):
  *
  *   - **determinism**: no source of nondeterminism that safe mode allows (`scala.util.Random`,
  *     `java.time.*.now`, ...); outputs must depend only on inputs and state;
  *   - **checked exceptions**: no `scala.unsafeExceptions` (it would switch off `CanThrow`);
  *   - **external I/O**: only through [[Io]] (`uses[Io]`), not `println`, `Console`, `java.io`,
  *     `java.nio`, `java.net`, ... (feature 034);
  *   - **context escape**: no thread hand-off (`Executor`, `Future`, ...: their signatures are not
  *     capture-checked, so a closure over the context would pass capture checking), and the
  *     context is never a value (`summon[Ctx[...]]` stored or passed explicitly), also without
  *     capture checking;
  *   - **declared reads**: a port is read only if it is a trigger, a source or an effect of the
  *     reaction, an action only if it is a trigger; a state only if it belongs to this reactor.
  *
  * The checks see only the body, not the methods it calls; the engine still checks at run time.
  */
@caps.assumeSafe
object BodyCheck:

  /** Checks `body` against the declarations in `decl` (the builder expression, for example
    * `reaction(in).effects(out)`) and returns the source text of `body` (for LF export).
    *
    * `body` is a by-value parameter on purpose: capture checking skips the argument of an `inline`
    * parameter of a method inlined from another compilation unit, so a leaked context would pass. A
    * by-value argument is bound to a proxy `val`; the macro reads its tree.
    */
  inline def inspect[A](body: A, decl: Any): String = ${ inspectImpl('body, 'decl, 'false) }

  /** [[inspect]] for a body of the capability DSL whose declarations the compiler checks (a static
    * reaction: the engine skips its run-time checks). The call site must be capture-checked:
    * without capture checking the declarations are not proved, so it is a compile error.
    */
  inline def inspectStatic[A](body: A): String = ${ inspectStaticImpl('body) }

  /** True if the source imports capture checking (or safe mode, which implies it). A compiler
    * option (`-language:experimental.captureChecking`) is not seen: import it in the file.
    */
  private val ccImport =
    raw"(?m)^\s*import\s+(scala\.)?language\.experimental\.(captureChecking|safe)\b".r

  private def inspectStaticImpl[A](body: Expr[A])(using Quotes): Expr[String] =
    import quotes.reflect.*
    val pos = Position.ofMacroExpansion
    val checked = pos.sourceFile.content.exists(ccImport.findFirstIn(_).isDefined)
    if !checked then
      report.errorAndAbort(
        "a reaction of the capability DSL needs capture checking: add " +
          "`import language.experimental.captureChecking` (or `safe`) to this file, or use " +
          "`dynamicReaction` (checked at run time)",
        pos
      )
    inspectImpl(body, '{ () }, '{ false })

  /** [[inspect]] for a watchdog handler: it has no triggers, so it reads no port or action. */
  inline def inspectHandler[A](body: A, effects: Any): String =
    ${ inspectImpl('body, 'effects, 'true) }

  /** Owners whose members are nondeterministic. */
  private val forbiddenOwners = Set(
    "scala.util.Random",
    "scala.util.Random$",
    "java.util.Random",
    "java.util.concurrent.ThreadLocalRandom",
    "java.security.SecureRandom",
    "java.time.Clock",
    "java.time.InstantSource",
    "java.lang.System",
    "java.lang.System$",
    "java.lang.Runtime",
    "java.lang.Thread",
    "java.lang.Thread$"
  )

  /** Owners whose members run code on another thread: a closure given to them could keep the
    * context after the reaction (their signatures are not capture-checked).
    */
  private val threadOwners = Set(
    "java.util.concurrent.Executor",
    "java.util.concurrent.ExecutorService",
    "java.util.concurrent.ScheduledExecutorService",
    "java.util.concurrent.Executors",
    "java.util.concurrent.Executors$",
    "java.util.concurrent.ForkJoinPool",
    "java.util.concurrent.CompletableFuture",
    "java.util.concurrent.CompletableFuture$",
    "java.util.Timer",
    "scala.concurrent.Future",
    "scala.concurrent.Future$",
    "scala.concurrent.Promise",
    "scala.concurrent.Promise$",
    "scala.concurrent.ExecutionContext",
    "scala.concurrent.ExecutionContext$",
    "scala.concurrent.ExecutionContextExecutor"
  )

  /** A reason if `fullName` (of a symbol and its owner) is nondeterministic. */
  def reason(fullName: String, ownerName: String, name: String): Option[String] =
    if forbiddenOwners.contains(ownerName) || forbiddenOwners.contains(fullName) then
      Some(s"$fullName is nondeterministic")
    else if threadOwners.contains(ownerName) || threadOwners.contains(fullName) then
      Some(s"$fullName runs code on another thread")
    else if name == "now" && ownerName.startsWith("java.time.") then
      Some(s"$fullName reads the physical clock")
    else if fullName == "java.util.UUID.randomUUID" then Some(s"$fullName is random")
    else None

  /** A reason if `fullName` switches off the checking of exceptions (`CanThrow`). */
  def uncheckedThrows(fullName: String, ownerName: String): Option[String] =
    if (fullName + ".").startsWith("scala.unsafeExceptions.") ||
      ownerName.startsWith("scala.unsafeExceptions")
    then Some(s"$fullName switches off the check of declared exceptions (use `throws`)")
    else None

  /** Packages and classes that do external I/O. */
  private val ioPrefixes = Vector(
    "java.io.",
    "java.nio.",
    "java.net.",
    "javax.net.",
    "java.sql.",
    "scala.io.",
    "scala.sys.process.",
    "java.lang.Process",
    "java.lang.ProcessBuilder",
    "scala.Console"
  )
  private val printMethods = Set("print", "println", "printf")

  /** A reason if `fullName` does external I/O (outside [[Io]]). Pure helpers of these packages are
    * allowed: exceptions (checked by the caller) and character sets.
    */
  def externalIo(fullName: String, ownerName: String, name: String): Option[String] =
    def io(n: String) = ioPrefixes.exists(p => n == p.stripSuffix(".") || n.startsWith(p))
    val shown = fullName.replace("$.", ".")
    if (ownerName == "scala.Predef$" || ownerName == "scala.Predef") && printMethods(name) then
      Some(s"$shown does I/O")
    else if !ownerName.startsWith("java.nio.charset") && (io(ownerName) || io(fullName)) then
      Some(s"$shown does I/O")
    else None

  /** Builder methods whose arguments declare triggers; `uses` and `effects` declare more. */
  private val roots = Set("reaction", "physicalReaction", "mutation", "watchdog")
  private val declaring = roots ++ Set("uses", "effects")

  /** Read methods of ports and actions. */
  private val reads =
    Set("get", "getOption", "take", "isPresent", "values", "presentChannels", "intendedTag")
  /** Read methods that are extensions on ports (`Ownership.scala`). */
  private val extensionReads = Set("take")
  private val portClasses =
    Set("Port", "Input", "Output", "Channels", "MultiPort", "BankPorts", "Interleaved")
  private val actionClasses = Set("Action")

  private def inspectImpl[A](body: Expr[A], decl: Expr[Any], handler: Expr[Boolean])(using
      Quotes
  ): Expr[String] =
    import quotes.reflect.*

    /** A `val` that the inliner made: a proxy of an argument or of the prefix. */
    def isBinding(s: Symbol): Boolean =
      s.isValDef &&
        (s.name.contains("$proxy") || s.name.endsWith("_this") ||
          (s.flags.is(Flags.Synthetic) && !s.owner.isClassDef))

    val bindings = scala.collection.mutable.Map.empty[Symbol, Term]
    def bound(s: Symbol): Option[Term] =
      if isBinding(s) then
        bindings
          .get(s)
          .orElse(s.tree match
            case v: ValDef => v.rhs
            case _         => None)
      else None

    def unwrap(t: Term): Term = t match
      case Inlined(_, bs, e) =>
        bs.foreach { case v: ValDef => v.rhs.foreach(bindings(v.symbol) = _); case _ => () }
        unwrap(e)
      case Typed(e, _)   => unwrap(e)
      case Block(Nil, e) => unwrap(e)
      case i: Ident      => bound(i.symbol).map(unwrap).getOrElse(i)
      case _             => t

    val safePkg = "reactors"
    def inSafe(s: Symbol): Boolean = !s.isNoSymbol && s.fullName.startsWith(safePkg + ".")
    def ownerClass(s: Symbol): String =
      val o = s.maybeOwner
      if o.isNoSymbol || !inSafe(o) then "" else o.name.stripSuffix("$")

    /** The path of an element reference: `in` -> List(in), `child.out` -> List(child, out). */
    def path(t: Term): List[Symbol] = unwrap(t) match
      case i: Ident                                       => List(i.symbol)
      case s @ Select(This(_), _)                         => List(s.symbol)
      case s @ Select(q, _)                               => path(q) :+ s.symbol
      case Apply(Select(q, "apply"), _)                   => path(q)
      case Apply(TypeApply(Select(q, "ports"), _), List(f)) => path(q) ++ selected(f).toList
      case Apply(Select(q, "ports"), List(f))             => path(q) ++ selected(f).toList
      case Apply(TypeApply(i: Ident, _), List(a)) if i.name == "interleaved" => path(a)
      case Apply(i: Ident, List(a)) if i.name == "interleaved" => path(a)
      case TypeApply(f, _)                                => path(f)
      case _                                              => Nil

    /** The member that a lambda `_.out` selects (bank ports `b.ports(_.out)`). */
    def selected(f: Term): Option[Symbol] = unwrap(f) match
      case Block(List(d: DefDef), _: Closure) =>
        d.rhs.map(unwrap) match
          case Some(s @ Select(_, _)) => Some(s.symbol)
          case _                      => None
      case _ => None

    def show(k: List[Symbol]): String = k.map(_.name).mkString(".")

    def args(ts: List[Term]): List[Term] = ts.flatMap { a =>
      unwrap(a) match
        case Repeated(es, _) => es.flatMap(e => args(List(e)))
        case NamedArg(_, v)  => args(List(v))
        case u               => List(u)
    }

    // Declarations: paths of triggers (`reaction(...)`), and of all readable ports.
    var rooted = false
    val triggerKeys = scala.collection.mutable.Set.empty[List[Symbol]]
    val declaredKeys = scala.collection.mutable.Set.empty[List[Symbol]]
    def collect(t: Term): Unit = unwrap(t) match
      case Apply(fun, as) =>
        val name = fun match
          case Select(_, n)               => n
          case TypeApply(Select(_, n), _) => n
          case i: Ident                   => i.name
          case TypeApply(i: Ident, _)     => i.name
          case _                          => ""
        if declaring(name) && inSafe(fun.symbol) then
          val ks = args(as).map(path).filter(_.nonEmpty)
          declaredKeys ++= ks
          if roots(name) then
            rooted = true
            triggerKeys ++= ks
        collect(fun)
      case TypeApply(f, _) => collect(f)
      case Select(q, _)    => collect(q)
      case _               => ()
    if handler.valueOrAbort then
      rooted = true
      unwrap(decl.asTerm) match
        case Apply(_, as) => declaredKeys ++= args(as).map(path).filter(_.nonEmpty)
        case _            => ()
    else collect(decl.asTerm)

    def checkRead(recv: Term, isAction: Boolean): Unit =
      val k = path(recv)
      // A path from a local or a lambda parameter is unknown here: the engine checks it.
      val local = k.headOption.exists(s =>
        !s.maybeOwner.isClassDef && (s.flags.is(Flags.Param) || !isBinding(s))
      )
      val ok = !rooted || k.isEmpty || local ||
        (if isAction then triggerKeys(k) else declaredKeys(k))
      if !ok then
        val what =
          if isAction then "is not among its triggers"
          else "is not among its triggers, sources or effects"
        report.error(s"undeclared read: the reaction reads ${show(k)}, which $what", recv.pos)

    val tree = unwrap(body.asTerm)
    val seen = scala.collection.mutable.Set.empty[Symbol]
    val reported = scala.collection.mutable.Set.empty[(Int, String)]

    // The context may appear only as a `using` argument, as the receiver of a member, or as the
    // value of an inliner binding: as any other value it could be kept after the reaction.
    def strip(t: Term): Term = t match
      case Inlined(_, _, e) => strip(e)
      case Typed(e, _)      => strip(e)
      case Block(Nil, e)    => strip(e)
      case _                => t
    val ctxType = TypeRepr.of[Ctx[Nothing]]
    val allowed = java.util.IdentityHashMap[Tree, Unit]()
    def allow(t: Term): Unit = { val _ = allowed.put(strip(t), ()) }
    def isUsing(f: Term): Boolean = f.tpe.widen match
      case m: MethodType => m.isImplicit
      case _             => false
    val traverser = new TreeTraverser:
      override def traverseTree(t: Tree)(owner: Symbol): Unit =
        t match
          case i: Ident if isBinding(i.symbol) && seen.add(i.symbol) =>
            bound(i.symbol).foreach(traverseTree(_)(owner))
          case _ => ()
        t match
          case Apply(f, List(recv))
              if extensionReads(f.symbol.name) && ownerClass(f.symbol) == "Ownership$package" =>
            checkRead(recv, isAction = false)
          case s @ Select(recv, name) if !s.symbol.isNoSymbol =>
            val cls = ownerClass(s.symbol)
            if rooted && reads(name) && (portClasses(cls) || actionClasses(cls)) then
              checkRead(recv, actionClasses(cls))
            if cls == "State" then
              unwrap(recv) match
                case Select(This(_), _)                                 => ()
                case Select(q, _) if q.tpe <:< TypeRepr.of[Reactor] =>
                  val k = path(recv)
                  report.error(
                    s"state of another reactor: ${show(k)} belongs to ${show(k.init)}",
                    recv.pos
                  )
                case _ => ()
          case _ => ()
        t match
          case Apply(f, as) if isUsing(f) => as.foreach(allow)
          case Select(q, _)               => allow(q)
          case v: ValDef if isBinding(v.symbol) => v.rhs.foreach(allow)
          case i: Ident
              if !allowed.containsKey(i) && i.symbol.isTerm && !isBinding(i.symbol) &&
                i.tpe.widen <:< ctxType =>
            report.error(
              "reaction context used as a value: it may only be a `using` argument, so that it " +
                "cannot outlive its reaction",
              i.pos
            )
          case _ => ()
        t match
          case r: Ref if !r.symbol.isNoSymbol =>
            val s = r.symbol
            val o = s.maybeOwner
            val on = if o.isNoSymbol then "" else o.fullName
            // `pool.execute` of a `ThreadPoolExecutor` overrides `Executor.execute`.
            reason(s.fullName, on, s.name)
              .orElse(
                s.allOverriddenSymbols
                  .flatMap(x => reason(x.fullName, x.owner.fullName, x.name))
                  .nextOption()
              )
              .foreach(m => report.error(s"nondeterministic reaction body: $m", r.pos))
            uncheckedThrows(s.fullName, on).foreach(m =>
              report.error(s"unchecked exceptions in a reaction body: $m", r.pos)
            )
            // Packages and objects are only prefixes; the member that does I/O is reported.
            val prefix = s.isPackageDef || s.flags.is(Flags.Module)
            val throwable = o.isClassDef && o.typeRef <:< TypeRepr.of[Throwable]
            if !prefix && !throwable then
              externalIo(s.fullName, on, s.name).filter(m => reported.add(r.pos.start -> m)).foreach(m =>
                report.error(
                  s"external I/O in a reaction body: $m; declare uses[Io] on the builder and " +
                    "call Io (Io.println, Io.readFile, ...)",
                  r.pos
                )
              )
          case _ => ()
        super.traverseTree(t)(owner)
    traverser.traverseTree(tree)(Symbol.spliceOwner)

    // Context-function literals are synthetic closures: use the body of the closure.
    // A closure that only applies a proxy is the eta-expansion of a by-value body: follow it.
    // A curried context function (`A ?-> B ?-> Unit`) applies it twice.
    def applied(t: Term): Option[Term] = unwrap(t) match
      case Apply(Select(q, _), _) if unwrap(q) ne q => Some(unwrap(q))
      case Apply(Select(q @ Apply(Select(_, "apply"), _), "apply"), _) => applied(q)
      case _                                        => None
    def find(t: Term): Option[String] = t match
      case Block(List(d: DefDef), _: Closure) =>
        d.rhs.flatMap(r => applied(r).fold(find(r))(find))
      case Inlined(_, _, e) => find(e)
      case _                => t.pos.sourceCode.filter(_.trim.nonEmpty)
    val text = find(tree).getOrElse("")
    Expr(
      if text.trim.startsWith("{") then Code.strip(text) else Code.dedent(text)
    )
