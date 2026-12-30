package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import scala.language.dynamics
import scala.quoted.*

/** The state of a reactor: an immutable record of named fields, read as structural members and
  * updated by `withX` members, which return a new record. A reactor states its fields as an upper
  * bound of its type member `S`, for example `type S <: Rec { val count: Int; def withCount(c:
  * Int): S }`, and builds its initial state with [[Rec.of]], which checks the fields at compile
  * time.
  *
  * `focus`: the footprint of the reaction that has this record (its body runs), else None. The type
  * of the body hides the other fields ([[Focused]]); a member that takes a name or shows the whole
  * record could still reach them, so they are hidden there too.
  */
final class Rec private[reactors] (
    private val fields: Map[String, Any],
    private val focus: Option[Footprint] = None
) extends Selectable:

  /** The value of field `name`. */
  def selectDynamic(name: String): Any =
    if !focus.forall(_.sees(name)) then
      throw ReactorError(s"field $name is not in the footprint (.state)")
    fields.getOrElse(name, throw ReactorError(s"state has no field $name: $this"))

  /** `withX(v)`: a copy with field `x` (or `X`) set to `v`. */
  def applyDynamic(name: String)(args: Any*): Any =
    if !name.startsWith("with") || name.length < 5 || args.size != 1 then
      throw ReactorError(s"state has no method $name: $this")
    val f = name.substring(4)
    val lower = Character.toLowerCase(f.charAt(0)).toString + f.substring(1)
    val key =
      if fields.contains(lower) then lower
      else
        fields.keys
          .find(_.capitalize == f)
          .getOrElse(throw ReactorError(s"state has no field for $name: $this"))
    if !focus.forall(_.writes(key)) then
      throw ReactorError(s"field $key is not among the writes of the footprint (.state)")
    Rec(fields.updated(key, args.head), focus)

  /** Field names and values (with a footprint: its fields). */
  def toMap: Map[String, Any] = focus.fold(fields)(fp => fields.filter((n, _) => fp.sees(n)))

  override def equals(o: Any): Boolean = o match
    case r: Rec => r.toMap.equals(toMap)
    case _      => false
  override def hashCode: Int = toMap.hashCode
  override def toString: String =
    toMap.toVector.sortBy(_._1).map((k, v) => s"$k = $v").mkString("Rec(", ", ", ")")

/** `Rec.of[S](count = 0, name = "")`: the record with these fields, typed `S`. A macro checks the
  * named arguments against the structural bound of `S`: every field given once, with a conforming
  * type, none missing. `Rec.of[Rec]()` is the empty record.
  */
@caps.assumeSafe
object Rec extends Dynamic:

  /** The record without fields: the state of a stateless reactor. */
  val empty: Rec = Rec(Map.empty)

  /** `base` with the fields `written` of `next`: the engine's commit of a reaction with a state
    * footprint, so that reactions with separate footprints of one level, which all start from the
    * same state, keep each other's writes. A state that is not a record is replaced.
    */
  private[reactors] def merge(base: Any, next: Any, written: Set[String]): Any = (base, next) match
    case (b: Rec, n: Rec) =>
      Rec(written.foldLeft(b.fields)((m, f) => n.fields.get(f).fold(m)(m.updated(f, _))))
    case _ => next

  /** `state` as a body with footprint `fp` gets it. */
  private[reactors] def focused(state: Any, fp: Footprint): Any = state match
    case r: Rec => Rec(r.fields, Some(fp))
    case other  => other

  /** A record from field values, unchecked: it casts, so only [[Rec.of]] and tools may use it. */
  private[reactors] def unsafe[S](fields: Map[String, Any]): S = Rec(fields).asInstanceOf[S]

  inline def applyDynamicNamed[S <: Rec](inline name: String)(inline args: (String, Any)*): S =
    ${ RecMacro.build[S]('name, 'args) }

  inline def applyDynamic[S <: Rec](inline name: String)(inline args: Any*): S =
    ${ RecMacro.build[S]('name, 'args) }

private object RecMacro:

  def build[S <: Rec: Type](name: Expr[String], args: Expr[Seq[Any]])(using Quotes): Expr[S] =
    import quotes.reflect.*
    if name.valueOrAbort != "of" then
      report.errorAndAbort(s"Rec has no member ${name.valueOrAbort}; use Rec.of[S](field = value)")
    given CanEqual[Symbol, Symbol] = CanEqual.derived
    given CanEqual[TypeRepr, TypeRepr] = CanEqual.derived
    val rec = TypeRepr.of[Rec].typeSymbol
    def fail(t: TypeRepr): Nothing =
      report.errorAndAbort(s"Rec.of: cannot read the fields of ${t.show}")
    // Fields of a structural shape: refinements that are not methods.
    def fieldsOf(t: TypeRepr): Map[String, TypeRepr] = t match
      case Refinement(parent, n, info) =>
        val here = info match
          case _: MethodType | _: PolyType => Map.empty
          case ByNameType(r)               => Map(n -> r)
          case r                           => Map(n -> r)
        fieldsOf(parent) ++ here
      case AndType(a, b)                       => fieldsOf(a) ++ fieldsOf(b)
      case tr: TypeRef if tr.typeSymbol == rec => Map.empty
      case tr: TypeRef                         =>
        val d = tr.dealias
        if d != tr then fieldsOf(d)
        else
          tr.qualifier.memberType(tr.typeSymbol) match
            case tb: TypeBounds => fieldsOf(tb.hi)
            case _              => fail(t)
      case tb: TypeBounds => fieldsOf(tb.hi)
      case other          =>
        val d = other.dealias.simplified
        if d != other then fieldsOf(d) else fail(other)
    val fields = fieldsOf(TypeRepr.of[S])
    // `withX(v: T): S` returns the pure `S`, so it would hide a capability in `v`: a body could keep
    // its `View`. A field with a root capability in its type is therefore not a state field.
    def isCapability(t: TypeRepr): Boolean =
      t.baseClasses.exists(_.fullName == "scala.caps.Capability")
    def hasRoot(t: TypeRepr): Boolean = t match
      case OrType(a, b) => hasRoot(a) || hasRoot(b)
      case t: TermRef   => t.termSymbol.fullName.startsWith("scala.caps.")
      case _            => false
    def impure(t: TypeRepr): Boolean = t match
      case AnnotatedType(u, a) =>
        a.tpe.typeSymbol.fullName match
          case "scala.annotation.retainsCap" => true
          case "scala.annotation.retains"    =>
            a.tpe.typeArgs.exists(hasRoot) || (!isCapability(u) && argsImpure(u))
          case _ => impure(u)
      case AppliedType(f, _) if f.typeSymbol.name.startsWith("Impure") => true
      case AndType(a, b)                                               => impure(a) && impure(b)
      case OrType(a, b)                                                => impure(a) || impure(b)
      case _ if isCapability(t)                                        => true
      case AppliedType(_, _)                                           => argsImpure(t)
      case _                                                           =>
        val d = t.dealias
        d != t && impure(d)
    def argsImpure(t: TypeRepr): Boolean = t match
      case AppliedType(_, as) if t.isFunctionType =>
        impure(as.last) // it takes, not holds, the others
      case AppliedType(_, as) => as.exists(impure)
      case _                  => false
    fields.toVector.sortBy(_._1).foreach { (n, t) =>
      if impure(t) then
        report.errorAndAbort(
          s"Rec.of: the state field $n: ${t.show} can hold a capability; make its type pure " +
            "(`C^{}` for a reactor or an element, `A -> B` for a function)"
        )
      SafeGaps.changing(t).foreach { part =>
        report.errorAndAbort(
          s"Rec.of: the state field $n cannot hold $part: a mutable or lazy value can change " +
            "outside the reaction. Use an immutable, strict type"
        )
      }
    }
    def strip(t: Term): Term = t match
      case Inlined(_, Nil, e) => strip(e)
      case Typed(e, _)        => strip(e)
      case Block(Nil, e)      => strip(e)
      case _                  => t
    val given0 = args match
      case Varargs(es) =>
        es.map { e =>
          strip(e.asTerm) match
            case Apply(_, List(n, v)) =>
              val key = strip(n) match
                case Literal(StringConstant(s)) => s
                case o => report.errorAndAbort(s"Rec.of: name every argument, got ${o.show}", e)
              key -> v
            case o => report.errorAndAbort(s"Rec.of: name every argument, got ${o.show}", e)
        }
      case _ => report.errorAndAbort("Rec.of: arguments expected")
    val names = given0.map(_._1)
    names.diff(names.distinct).foreach(n => report.errorAndAbort(s"Rec.of: field $n given twice"))
    given0.foreach { (n, v) =>
      fields.get(n) match
        case None    => report.errorAndAbort(s"Rec.of: ${Type.show[S]} has no field $n", v.pos)
        case Some(t) =>
          if !(v.tpe.widen <:< t) then
            report.errorAndAbort(
              s"Rec.of: field $n has type ${t.show}, got ${v.tpe.widen.show}",
              v.pos
            )
    }
    val missing = fields.keySet -- names
    if missing.nonEmpty then
      report.errorAndAbort(s"Rec.of: missing fields ${missing.toVector.sorted.mkString(", ")}")
    val pairs = given0.map((n, v) => '{ (${ Expr(n) }, ${ v.asExprOf[Any] }) })
    '{ Rec.unsafe[S](Map(${ Varargs(pairs) }*)) }
