package examples

import reactors.*
import reactors.lf as ast

/** Normal form for comparing LF: no comments, times in ns, declarations as a set, no instance
  * arguments equal to the parameter default.
  */
final class Canon(classes: Iterable[ast.Reactor]):
  private lazy val defaults: Map[String, Map[String, Any]] =
    classes
      .flatMap(c =>
        c.name.map(_ -> c.params.flatMap(p => p.init.map(i => p.name -> init(i))).toMap)
      )
      .toMap

  def time(t: ast.Time): Any = t match
    case ast.Time.Interval(v, u) => Duration.of(v, u).map(_.toNanos)
    case other                   => other

  def expr(e: ast.Expr): Any = e match
    case ast.Expr.TimeExpr(t)                       => time(t)
    case ast.Expr.Lit(ast.Literal.Int(v)) if v == 0 => Some(0L)
    case other                                      => other

  def target(t: Option[ast.TargetDecl]): Any =
    t.map(d =>
      d.name -> d.config.toList
        .flatMap(_.pairs)
        .map { kv =>
          kv.key -> (kv.value match
            case ast.Element.TimeValue(x) => time(x)
            case other                    => other)
        }
        .toSet
    )

  def reactor(r: ast.Reactor): Any =
    (r.kind, r.name, r.params.map(p => (p.name, p.tpe, p.init.map(init))), members(r.members))

  def init(i: ast.Initializer): Any = i match
    case ast.Initializer.Assign(e) => expr(e)
    case other                     => other

  def members(ms: List[ast.Member]): Any =
    val (reactions, others) = ms.partition(_.isInstanceOf[ast.Reaction])
    (others.map(member).toSet, reactions.map(member))

  def member(m: ast.Member): Any = m match
    case t: ast.Timer  => ("timer", t.name, t.offset.map(expr), t.period.map(expr))
    case a: ast.Action =>
      val attrs = a.attributes.map(at =>
        at.name -> at.params.map(p =>
          p.name -> p.value.map {
            case t: ast.Time => time(t)
            case l           => l
          }
        )
      )
      (
        "action",
        attrs,
        a.origin,
        a.name,
        a.minDelay.map(expr),
        a.minSpacing.map(expr),
        a.policy,
        a.tpe
      )
    case s: ast.StateVar      => ("state", s.reset, s.name, s.tpe, s.init.map(init))
    case i: ast.Instantiation =>
      (
        "inst",
        i.name,
        i.width,
        i.reactorClass,
        i.args
          .map(a => a.param -> init(a.init))
          .filterNot((k, v) => defaults.get(i.reactorClass).flatMap(_.get(k)).contains(v))
          .toSet
      )
    case c: ast.Connection =>
      ("conn", c.left, c.iterated, c.physical, c.right, c.delay.map(expr))
    case r: ast.Reaction =>
      val effects = r.effects.map {
        case ast.Effect.Ref(v) => v
        case t                 => t
      }
      (
        "reaction",
        r.attributes.map(_.name),
        r.name,
        r.triggers,
        r.sources,
        effects,
        r.code,
        r.deadline.map(d => (expr(d.delay), d.code))
      )
    case m: ast.Mode => ("mode", m.initial, m.name, members(m.members))
    case other       => other
