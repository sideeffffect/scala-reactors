package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import scala.quoted.*

/** Compile-time checks, for the macros of the DSL, of what safe mode accepts although it makes a
  * run nondeterministic (register S9-2, S9-3, S9-4).
  */
@caps.assumeSafe
private[reactors] object SafeGaps:

  private val lazyTypes = Set(
    "scala.collection.immutable.LazyList",
    "scala.collection.immutable.Stream",
    "scala.collection.View",
    "scala.collection.Iterator"
  )

  private val runtimes =
    for
      family <- Set("zio", "typelevel")
      // The Typelevel objects inherit their methods from `RuntimeOps` and `LfMainOps`.
      name <- Set("Runtime", "RuntimeOps", "LfMain", "LfMainOps", "Running")
    yield s"reactors.$family.$name"

  private def changes(className: String): Boolean =
    lazyTypes(className) || className.startsWith("scala.collection.mutable.") ||
      className.startsWith("java.util.concurrent.atomic.") ||
      className == "java.util.Collection" || className == "java.util.Map" ||
      className == "java.lang.AbstractStringBuilder"

  /** The first part of `t` (itself, a type argument, a field of a case class or of an enum case)
    * that is a mutable or lazy collection. Not seen: what a type parameter, a trait or the private
    * state of a class hides. Not reported, as checked code rejects them: a write to an `Array`, a
    * case class with a `var`.
    */
  def changing(using Quotes)(t: quotes.reflect.TypeRepr): Option[String] =
    import quotes.reflect.*
    def first(ts: List[TypeRepr], seen: Set[Symbol]): Option[String] =
      ts.iterator.map(go(_, seen)).collectFirst { case Some(s) => s }
    def fields(of: TypeRepr, c: Symbol, seen: Set[Symbol]): Option[String] =
      first(c.caseFields.map(of.memberType), seen)
    def go(t: TypeRepr, seen: Set[Symbol]): Option[String] =
      val d = t.dealias
      if d.baseClasses.exists(c => changes(c.fullName)) then
        Some(d.show(using Printer.TypeReprShortCode))
      else if d.isFunctionType || d.isContextFunctionType then None
      else
        d match
          case AndType(a, b)       => first(List(a, b), seen)
          case OrType(a, b)        => first(List(a, b), seen)
          case AnnotatedType(u, _) => go(u, seen)
          case tb: TypeBounds      => go(tb.hi, seen)
          case _                   =>
            val c = d.typeSymbol
            first(d.typeArgs, seen).orElse {
              if !c.isClassDef || seen(c) || c.fullName.startsWith("scala.") then None
              else
                fields(d, c, seen + c).orElse {
                  c.children.iterator
                    .filter(_.isClassDef)
                    .map(k => fields(k.typeRef, k, seen + c))
                    .collectFirst { case Some(s) => s }
                }
            }
    go(t, Set.empty)

  /** Fails at a call in a reaction body that reads a clock or an unseeded random source, or that
    * uses a runtime (safe code may call it, to run a program). A call in a helper that the body
    * calls is not seen.
    */
  def rejectImpureCalls(using Quotes)(body: quotes.reflect.Term): Unit =
    import quotes.reflect.*
    def has(s: Symbol, name: String): Boolean = s.fullName.stripSuffix("$") == name
    def impure(r: Ref): Boolean =
      val s = r.symbol
      val owner = s.maybeOwner.fullName.stripSuffix("$")
      def ofRandom = r.tpe match
        case TermRef(q, _) => has(q.termSymbol, "scala.util.Random")
        case _             => false
      if runtimes(owner) then true
      else if owner.startsWith("java.time.") then
        (s.name == "now" && !s.signature.paramSigs.contains("java.time.Clock")) ||
        (owner == "java.time.Clock" && (s.name.startsWith("system") || s.name.startsWith("tick")))
      else if s.name == "random" then
        owner == "scala.math.package" || owner == "scala.math" || owner == "java.lang.Math"
      else if s.isClassConstructor then owner == "scala.util.Random" && s.paramSymss.flatten.isEmpty
      else has(s, "scala.util.Random") || ofRandom
    object find extends TreeTraverser:
      override def traverseTree(tree: Tree)(owner: Symbol): Unit =
        tree match
          case r: Ref if impure(r) =>
            if runtimes(r.symbol.maybeOwner.fullName.stripSuffix("$")) then
              report.errorAndAbort(
                s"a reaction body may not use a runtime: ${r.show(using Printer.TreeShortCode)}. " +
                  "Run a program outside the bodies; `Effects.stop` stops this one",
                r.pos
              )
            report.errorAndAbort(
              s"a reaction body may not call ${r.show(using Printer.TreeShortCode)}: a run would " +
                "not be deterministic. Use the view (`v.tag`, `v.physicalNow`), a physical action, " +
                "or `scala.util.Random(seed)`",
              r.pos
            )
          case _ => super.traverseTree(tree)(owner)
    find.traverseTree(body)(Symbol.spliceOwner)
