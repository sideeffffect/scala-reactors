package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

/** Position of an instance in the program tree: `main`, `main.x`, `main.b[2]`. Stable across
  * mutations: siblings have distinct names.
  */
final case class Path(segments: Vector[String]) derives CanEqual:
  def /(name: String): Path = Path(segments :+ name)
  def parent: Option[Path] = Option.when(segments.size > 1)(Path(segments.init))
  def name: String = segments.last

  /** Fully qualified name, as in traces: `main.x.y`. */
  def fqn: String = segments.mkString(".")

  /** True if `p` is this path or below it. */
  def contains(p: Path): Boolean = p.segments.startsWith(segments)
  override def toString: String = fqn

@caps.assumeSafe
object Path:
  val main: Path = Path(Vector("main"))

/** Where an instance sits: facts of its position, not of its definition. */
final case class Placement(
    bankIndex: Option[Int] = None,
    parentMode: Option[Mode[?]^{}] = None,
    enclave: Boolean = false,
    maxwait: Option[Duration] = None,
    federate: Option[FederateSpec] = None
):
  /** An enclave root: its own event queue and logical clock (a federate is one). */
  def isEnclave: Boolean = enclave || federate.isDefined

/** The members of a definition, read once. The kernel keeps pure views of the elements (`X^{}`,
  * see [[Untracked]]): it names them by identity and never uses them as capabilities.
  */
final case class Members(
    inputs: Vector[PortDecl[?]^{}],
    outputs: Vector[PortDecl[?]^{}],
    timers: Vector[Timer^{}],
    actions: Vector[Action[?]^{}],
    watchdogs: Vector[Watchdog^{}],
    modes: Vector[Mode[?]^{}],
    children: Vector[Child[?]^{}],
    connections: Vector[Connection],
    reactions: Vector[Reaction[?]],
    supervisors: Vector[Supervisor^{}]
):
  def ports: Vector[PortDecl[?]^{}] = inputs ++ outputs

object Members:
  def of(r: Reactor^): Members = Members(
    Untracked.all(r.inputs),
    Untracked.all(r.outputs),
    Untracked.all(r.timers),
    Untracked.all(r.actions),
    Untracked.all(r.watchdogs),
    Untracked.all(r.modes),
    Untracked.all(r.children),
    r.connections,
    r.reactions,
    Untracked.all(r.supervisors)
  )

/** One reactor instance of a program: an immutable tree. `connections` and `children` start as
  * declared and change by mutations; `supervised` holds children that mutations put under a
  * supervisor ([[Mutation.supervise]]), after the declared ones.
  */
final case class Instance(
    path: Path,
    definition: Reactor^{},
    placement: Placement,
    members: Members,
    children: Vector[Instance],
    connections: Vector[Connection],
    supervised: Vector[(Supervisor^{}, Reactor^{})] = Vector.empty[(Supervisor^{}, Reactor^{})]
):
  def name: String = path.name
  def fqn: String = path.fqn
  def federateSpec: Option[FederateSpec] = placement.federate
  def isEnclave: Boolean = placement.isEnclave

  /** This instance and all below it, parents before children, children in order. */
  def all: Vector[Instance] = this +: children.flatMap(_.all)

  /** The instance at `p`, if it is in this subtree. */
  def find(p: Path): Option[Instance] =
    if p == path then Some(this)
    else if !path.contains(p) then None
    else
      val next = p.segments(path.segments.size)
      children.find(_.name == next).flatMap(_.find(p))

  /** This tree with the instance at `p` replaced by `f` of it. */
  def update(p: Path)(f: Instance => Instance): Instance =
    if p == path then f(this)
    else if !path.contains(p) then this
    else copy(children = children.map(c => if c.path.contains(p) then c.update(p)(f) else c))

  /** Children of a supervisor: the declared ones, then those a mutation added. */
  def supervisedBy(s: Supervisor^{}): Vector[Reactor^{}] =
    s.children ++ supervised.filter(_._1 eq s).map(_._2)

  override def toString: String = s"Instance($fqn)"

/** Elaboration: definitions to an immutable [[Instance]] tree. Checks that each definition object
  * and each element is used at one place only, that ports are listed on the right side, and that
  * sibling names differ.
  */
object Elaborate:

  /** The program rooted at `main`. */
  def apply(main: Reactor^): Either[AssemblyError, Instance] =
    tree(main, Path.main, Placement(), Set.empty)

  /** The subtree of a definition at `path` (a child created by a mutation, or a restart). `used`:
    * definitions elsewhere in the program.
    */
  def tree(
      r: Reactor^,
      path: Path,
      placement: Placement,
      used: Set[Reactor^{}]
  ): Either[AssemblyError, Instance] =
    val (inst, errs) = build(Untracked(r), path, placement, Vector.empty)
    val defs = inst.all.map(_.definition)
    // One reactor at two places (`Child(w)` twice, or in a child and a bank) is a run-time check:
    // `consume` cannot reject it statically. A `Reactor` is a `SharedCapability`, which separation
    // checking does not track (`consume r: R^` accepts two uses); an exclusive reactor field is
    // rejected by the classifier rule, and a field cannot be consumed in a class body
    // (scala/scala3#26665). Related gaps: scala/scala3#26584 (a parameter stored in a field),
    // scala/scala3#27533 (consume on a method of the consumed value). Pinned in `ChildConsumeSuite`.
    val twice = defs.diff(defs.distinct).distinct ++ defs.filter(used.contains)
    val defErrs = twice.map(d => s"reactor $d is used at more than one place")
    val elements = inst.all.flatMap(i => owned(i).map(_ -> i.path))
    val elErrs = elements
      .groupBy(_._1)
      .toVector
      .collect { case (e, ps) if ps.size > 1 => s"element $e is listed more than once" }
      .distinct
      .sorted
    val all = errs ++ defErrs ++ elErrs
    if all.isEmpty then Right(inst) else Left(AssemblyError(all))

  /** Elements an instance lists (ports with their channels, supervisor fault actions). */
  def owned(i: Instance): Vector[AnyRef^{}] =
    val m = i.members
    val faults: Vector[AnyRef^{}] = m.supervisors.map(s => Untracked(s.faults))
    Vector[Vector[AnyRef^{}]](
      m.ports,
      m.timers,
      m.actions,
      m.watchdogs,
      m.modes,
      m.supervisors,
      faults,
      m.reactions
    ).flatten

  private def build(
      r: Reactor^{},
      path: Path,
      placement: Placement,
      errs0: Vector[String]
  ): (Instance, Vector[String]) =
    val m = Members.of(r)
    val errs = Vector.newBuilder[String]
    errs ++= errs0
    m.inputs.foreach(p => if !p.isInput then errs += s"$path: output $p is listed in inputs")
    m.outputs.foreach(p => if p.isInput then errs += s"$path: input $p is listed in outputs")
    val names = m.children.flatMap(c => c.members.indices.map(c.memberName))
    names.diff(names.distinct).distinct.foreach(n => errs += s"$path: two children named $n")
    val kids = m.children.flatMap { c =>
      Child.membersOf(c).zipWithIndex.map { (d, i) =>
        val pl = Placement(c.bankIndex(i), c.mode, c.enclave, c.maxwait, c.federateSpec)
        build(d, path / c.memberName(i), pl, Vector.empty)
      }
    }
    kids.foreach(k => errs ++= k._2)
    (Instance(path, r, placement, m, kids.map(_._1), m.connections), errs.result())
