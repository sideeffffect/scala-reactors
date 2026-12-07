package reactors.safe

import scala.quoted.*

/** Compile-time check of a reaction body: no source of nondeterminism. Safe mode allows
  * `scala.util.Random` and `java.time` (they are safe as capabilities); a reaction must not use
  * them, because its outputs must depend only on its inputs and state. The check sees only the
  * body, not the methods it calls.
  */
@caps.assumeSafe
object Determinism:
  /** Checks `body` and returns its source text (for LF export).
    *
    * `body` is a by-value parameter on purpose: capture checking skips the argument of an `inline`
    * parameter of a method inlined from another compilation unit, so a leaked context would pass. A
    * by-value argument is bound to a proxy `val`; the macro reads its tree.
    */
  inline def inspect[A](body: A): String = ${ inspectImpl('body) }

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

  /** A reason if `fullName` (of a symbol and its owner) is nondeterministic. */
  def reason(fullName: String, ownerName: String, name: String): Option[String] =
    if forbiddenOwners.contains(ownerName) || forbiddenOwners.contains(fullName) then
      Some(s"$fullName is nondeterministic")
    else if name == "now" && ownerName.startsWith("java.time.") then
      Some(s"$fullName reads the physical clock")
    else if fullName == "java.util.UUID.randomUUID" then Some(s"$fullName is random")
    else None

  private def inspectImpl[A](body: Expr[A])(using Quotes): Expr[String] =
    import quotes.reflect.*
    def isProxy(s: Symbol): Boolean = s.name.contains("$proxy")
    def unwrap(t: Term): Term = t match
      case Inlined(_, _, e) => unwrap(e)
      case Typed(e, _)      => unwrap(e)
      case i: Ident         =>
        i.symbol.tree match
          case v: ValDef if isProxy(i.symbol) =>
            v.rhs.map(unwrap).getOrElse(i)
          case _ => i
      case _ => t
    val tree = unwrap(body.asTerm)
    val seen = scala.collection.mutable.Set.empty[Symbol]
    val traverser = new TreeTraverser:
      override def traverseTree(t: Tree)(owner: Symbol): Unit =
        t match
          case i: Ident if isProxy(i.symbol) && seen.add(i.symbol) =>
            i.symbol.tree match
              case v: ValDef => v.rhs.foreach(traverseTree(_)(owner))
              case _         => ()
          case r: Ref if !r.symbol.isNoSymbol =>
            val s = r.symbol
            val o = s.maybeOwner
            val on = if o.isNoSymbol then "" else o.fullName
            reason(s.fullName, on, s.name).foreach(m =>
              report.error(s"nondeterministic reaction body: $m", r.pos)
            )
          case _ => ()
        super.traverseTree(t)(owner)
    traverser.traverseTree(tree)(Symbol.spliceOwner)
    // Context-function literals are synthetic closures: use the body of the closure.
    def find(t: Term): Option[String] = t match
      case Block(List(d: DefDef), _: Closure) => d.rhs.flatMap(find)
      case Inlined(_, _, e)                   => find(e)
      case _                                  => t.pos.sourceCode.filter(_.trim.nonEmpty)
    val text = find(tree).getOrElse("")
    Expr(
      if text.trim.startsWith("{") then reactors.Code.strip(text) else reactors.Code.dedent(text)
    )
