package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

/** Problems found while elaborating or assembling a reactor program. */
final case class AssemblyError(errors: Vector[String])
    extends RuntimeException(errors.mkString("assembly failed:\n  ", "\n  ", ""))

/** A channel-level connection after pairing. `owner`: the instance whose connection it is. */
final case class ChannelEdge(
    id: Int,
    src: Int,
    dst: Int,
    delay: Option[Duration],
    physical: Boolean,
    chain: List[Mode[?]^{}],
    connection: Connection,
    owner: Path
):
  def isDelayed: Boolean = delay.isDefined || physical

  /** A connection between federates (see [[Federation.link]]). */
  def link: Option[LinkSpec] = connection.link

  /** Receiver tag of a message sent at sender tag `t`. */
  def shift(t: Tag): Tag = delay.fold(t)(t.delay)

/** Facts about one reaction instance after assembly. `owner`: reactor id; `index`: position in the
  * owner's reactions (its priority).
  */
final case class ReactionInfo(
    rid: Int,
    reaction: Reaction[?],
    owner: Int,
    index: Int,
    fqn: String,
    level: Int,
    chain: List[Mode[?]^{}],
    triggerPorts: Vector[Int],
    readPorts: Set[Int],
    writePorts: Set[Int],
    triggerTimers: Vector[Int],
    triggerActions: Vector[Int],
    effectActions: Set[Int],
    triggerBuiltins: Vector[BuiltinKind],
    effectModes: Set[Mode[?]^{}],
    inferredDeadline: Option[Duration],
    triggerWatchdogs: Vector[Int] = Vector.empty,
    effectWatchdogs: Set[Int] = Set.empty
)

/** The frozen program: instances, channels, connections, reactions sorted by level, and the
  * precedence graph. Build it with [[Assembly.of]]. Reactor ids index [[instances]] (preorder);
  * elements map to the id of the instance that lists them.
  */
final class Assembly private (
    val root: Instance,
    val instances: Vector[Instance],
    val ports: Vector[Port[?]^{}],
    val timers: Vector[Timer^{}],
    val actions: Vector[Action[?]^{}],
    val watchdogs: Vector[Watchdog^{}],
    val supervisors: Vector[Supervisor^{}],
    val modes: Vector[Mode[?]^{}],
    val edges: Vector[ChannelEdge],
    val reactions: Vector[ReactionInfo],
    /** Every warning, also allowed ones (see [[AssemblyWarning.allowed]]). */
    val warnings: Vector[AssemblyWarning],
    val unusedAllows: Vector[UnusedAllow],
    owners: Map[AnyRef, Int],
    portIds: Map[Port[?]^{}, Int],
    timerIds: Map[Timer^{}, Int],
    actionIds: Map[Action[?]^{}, Int],
    watchdogIds: Map[Watchdog^{}, Int],
    private[reactors] val reactorIds: Map[Path, Int],
    definitionIds: Map[Reactor^{}, Int],
    enclaveIds: Vector[Int],
    private[reactors] val dag: Dag[AnyRef],
    private[reactors] val contrib: Map[Path, Assembly.Contribution],
    // The structure log of the program, shared by its schedulers (they change it under its lock):
    // not part of the frozen program's value, so it does not show in the type `Assembly`.
    @caps.unsafe.untrackedCaptures private[reactors] val log: StructureLog^,
    /** Version of [[log]] that this assembly reflects. */
    private[reactors] val structureVersion: Long
):
  /** The top-level definition. */
  def main: Reactor^{} = root.definition

  /** Paths of the instances, by reactor id. */
  val reactors: Vector[Path] = instances.map(_.path)

  // Lookups take any view of an element: they use its identity only.
  def portId(p: Port[?]^): Int = portIds(Untracked(p))
  def timerId(t: Timer^): Int = timerIds(Untracked(t))
  def actionId(a: Action[?]^): Int = actionIds(Untracked(a))
  def watchdogId(w: Watchdog^): Int = watchdogIds(Untracked(w))
  def reactorId(r: Path): Int = reactorIds(r)
  def hasPort(p: Port[?]^): Boolean = portIds.contains(Untracked(p))
  private[reactors] def findPort(p: Port[?]^): Option[Int] = portIds.get(Untracked(p))
  private[reactors] def findTimer(t: Timer^): Option[Int] = timerIds.get(Untracked(t))
  private[reactors] def findAction(a: Action[?]^): Option[Int] = actionIds.get(Untracked(a))
  private[reactors] def hasReactor(r: Path): Boolean = reactorIds.contains(r)
  private[reactors] def findWatchdog(w: Watchdog^): Option[Int] = watchdogIds.get(Untracked(w))

  /** The instance at `p`. */
  def instance(p: Path): Instance = instances(reactorIds(p))

  /** Id of the instance of a definition. */
  private[reactors] def findDefinition(r: Reactor^): Option[Int] = definitionIds.get(Untracked(r))

  /** Path of the instance that lists element `e` (a port channel, timer, action, watchdog, mode,
    * supervisor, reaction or builtin).
    */
  def ownerOf(e: AnyRef^): Path = reactors(owners(Untracked(e)))
  def findOwner(e: AnyRef^): Option[Path] = owners.get(Untracked(e)).map(reactors)
  private[reactors] def ownerId(e: AnyRef^): Int = owners(Untracked(e))

  /** Fully qualified name of an element: owner path and element name. */
  def fqn(e: Element^): String = s"${ownerOf(e).fqn}.${e.name}"

  val portOwner: Vector[Path] = ports.map(ownerOf)
  def portFqn(p: Int): String = s"${portOwner(p).fqn}.${ports(p).name}"

  /** Enclave of each port. */
  val portEnclave: Vector[Int] = ports.map(p => enclaveIds(owners(p)))

  private lazy val edgeIds: Map[(Port[?]^{}, Port[?]^{}), ChannelEdge] =
    edges.map(e => (ports(e.src), ports(e.dst)) -> e).toMap

  /** The edge from channel `src` to channel `dst`, if any. */
  private[reactors] def edgeBetween(src: Port[?]^, dst: Port[?]^): Option[ChannelEdge] =
    edgeIds.get((Untracked(src), Untracked(dst)))

  /** Enclave of a reactor: 0 is the main enclave, then enclave roots in instance order. */
  def enclaveOf(r: Path): Int = enclaveIds(reactorIds(r))
  val enclaveCount: Int = enclaveIds.maxOption.getOrElse(0) + 1

  /** Edges between enclaves: (source enclave, destination enclave, edge). */
  val crossEdges: Vector[(Int, Int, ChannelEdge)] = edges.flatMap { e =>
    val s = portEnclave(e.src)
    val d = portEnclave(e.dst)
    Option.when(s != d)((s, d, e))
  }

  /** Precedence edges between reaction ids (the DAG with ports contracted away). */
  lazy val precedence: Vector[(Int, Int)] =
    val ids = reactions.map(ri => (ri.reaction: AnyRef) -> ri.rid).toMap
    Assembly
      .contract(_ => true, dag.edges.toVector)
      .toVector
      .flatMap((a, bs) => bs.toVector.map(b => ids(a) -> ids(b)))
      .sorted

  /** What makes [[Assembly.of]] fail: warnings that are not allowed, and unused allows. */
  def problems: Vector[String] =
    warnings.filterNot(_.allowed).map(_.toString) ++ unusedAllows.map(_.toString)

  /** True if the program has a mutation. */
  val hasMutations: Boolean = reactions.exists(_.reaction.isMutation)

  /** Number of levels. */
  val levels: Int = reactions.map(_.level + 1).maxOption.getOrElse(0)

  // Federation

  /** The federation, if `main` is one. */
  lazy val federation: Option[Federation^{}] = main match
    case f: Federation => Some(f)
    case _             => None

  /** Federate instances in instance order. */
  lazy val federates: Vector[Instance] =
    federation.fold(Vector.empty)(_ => root.children.filter(_.federateSpec.isDefined))

  /** Federate of each enclave; -1 for the federation itself (enclave 0) or without federation. */
  lazy val federateOfEnclave: Vector[Int] =
    val m =
      if federation.isEmpty then Map.empty[Int, Int]
      else
        reactors
          .filter(_.segments.size > 1)
          .map(r => enclaveOf(r) -> federates.indexWhere(_.path == Path(r.segments.take(2))))
          .toMap
    Vector.tabulate(enclaveCount)(m.getOrElse(_, -1))

  def federateOf(r: Path): Int = federateOfEnclave(enclaveOf(r))

  /** Connections between federates. */
  lazy val links: Vector[ChannelEdge] = edges.filter(_.link.isDefined)

  private def undelayedOut(p: Int): Vector[Int] = outEdges(p).filterNot(_.isDelayed).map(_.dst)

  /** Ports that one value written to `p` reaches in the same tag. */
  private def reach(p: Int): Set[Int] =
    @annotation.tailrec
    def go(todo: List[Int], seen: Set[Int]): Set[Int] = todo match
      case Nil       => seen
      case q :: rest =>
        val next = undelayedOut(q).filterNot(seen.contains)
        go(next.toList ++ rest, seen ++ next)
    go(List(p), Set(p))

  /** For each link: the lowest level of a reaction that reads its destination. Before that level
    * runs, the receiver must know whether the link carries a message at the current tag.
    */
  lazy val linkReadLevel: Map[Int, Int] =
    val readers: Map[Int, Vector[Int]] =
      reactions
        .flatMap(ri => (ri.readPorts -- ri.writePorts).toVector.map(_ -> ri.level))
        .groupMap(_._1)(_._2)
    links.flatMap { e =>
      reach(e.dst).toVector.flatMap(readers.getOrElse(_, Vector.empty)).minOption.map(e.id -> _)
    }.toMap

  /** For each link: the level from which its source port is final in a tag (all writers ran), or
    * None if another link feeds it (then it is final at the end of the tag).
    */
  lazy val linkFinalLevel: Map[Int, Option[Int]] =
    val inEdges = edges.filterNot(_.isDelayed).groupMap(_.dst)(_.src)
    val writers: Map[Int, Vector[Int]] =
      reactions.flatMap(ri => ri.writePorts.toVector.map(_ -> ri.level)).groupMap(_._1)(_._2)
    links.map { e =>
      @annotation.tailrec
      def go(todo: List[Int], seen: Set[Int], fed: Boolean): (Set[Int], Boolean) = todo match
        case Nil       => (seen, fed)
        case q :: rest =>
          val srcs = inEdges.getOrElse(q, Vector.empty)
          val f =
            fed || srcs.exists(s => edges.exists(x => x.src == s && x.dst == q && x.link.isDefined))
          val next = srcs.filterNot(seen.contains).distinct
          go(next.toList ++ rest, seen ++ next, f)
      val (seen, fed) = go(List(e.src), Set(e.src), fed = false)
      val lvl = seen.toVector.flatMap(writers.getOrElse(_, Vector.empty)).maxOption.fold(0)(_ + 1)
      e.id -> Option.unless(fed)(lvl)
    }.toMap

  /** Modes that enclose a reactor instance, innermost first. */
  def chainOf(r: Path): List[Mode[?]^{}] = chains(reactorIds(r))

  // `instances` is in pre-order: a parent comes before its children.
  private val chains: Vector[List[Mode[?]^{}]] =
    instances.foldLeft(Vector.empty[List[Mode[?]^{}]]) { (b, inst) =>
      b :+ (inst.placement.parentMode.toList ++
        inst.path.parent.flatMap(reactorIds.get).fold(List.empty[Mode[?]^{}])(b(_)))
    }

  /** Modes that enclose an element: its own mode, then those of its reactor. */
  def elementChain(mode: Option[Mode[?]^{}], owner: Path): List[Mode[?]^{}] =
    mode.toList ++ chainOf(owner)

  /** For each id below `n`, the values paired with it, in order. */
  private def byId[A](n: Int, pairs: Vector[(Int, A)]): Vector[Vector[A]] =
    val m = pairs.groupMap(_._1)(_._2)
    Vector.tabulate(n)(m.getOrElse(_, Vector.empty))

  /** Reaction ids triggered by a port. */
  val portReaders: Vector[Vector[Int]] =
    byId(ports.size, reactions.flatMap(ri => ri.triggerPorts.map(_ -> ri.rid)))

  val timerReaders: Vector[Vector[Int]] =
    byId(timers.size, reactions.flatMap(ri => ri.triggerTimers.map(_ -> ri.rid)))

  val actionReaders: Vector[Vector[Int]] =
    byId(actions.size, reactions.flatMap(ri => ri.triggerActions.map(_ -> ri.rid)))

  val watchdogReaders: Vector[Vector[Int]] =
    byId(watchdogs.size, reactions.flatMap(ri => ri.triggerWatchdogs.map(_ -> ri.rid)))

  val outEdges: Vector[Vector[ChannelEdge]] = byId(ports.size, edges.map(e => e.src -> e))

  /** Owner (reactor id) of each supervisor. */
  val supervisorOwner: Vector[Int] = supervisors.map(owners)

  /** Reactor ids of the children of each supervisor, in start order (declared, then added by
    * mutations); children that a mutation deleted are left out.
    */
  val supervisorChildren: Vector[Vector[Int]] =
    supervisors
      .zip(supervisorOwner)
      .map((s, o) => instances(o).supervisedBy(s).flatMap(definitionIds.get))

  /** Supervisor id of each supervised child, by reactor id. */
  val supervisedBy: Map[Int, Int] =
    supervisorChildren.zipWithIndex.flatMap((cs, i) => cs.map(_ -> i)).toMap

  /** Nearest supervisor that covers each reactor: (supervisor id, reactor id of its supervised
    * child that contains the reactor).
    */
  val cover: Vector[Option[(Int, Int)]] = reactors.map { r =>
    // Within the reactor's enclave: an enclave root ends the walk.
    Iterator
      .iterate(Option(r))(x =>
        x.filterNot(y => instance(y).isEnclave && y != root.path).flatMap(_.parent)
      )
      .takeWhile(_.isDefined)
      .flatten
      .map(reactorId)
      .collectFirst { case id if supervisedBy.contains(id) => (supervisedBy(id), id) }
  }

  /** Reactor ids of the subtree of each reactor, itself included. */
  val subtree: Vector[Set[Int]] =
    // Children come after their parent: fill from the end.
    val m = instances.indices.reverse.foldLeft(Map.empty[Int, Set[Int]]) { (m, i) =>
      m.updated(i, instances(i).children.foldLeft(Set(i))((acc, c) => acc ++ m(reactorIds(c.path))))
    }
    Vector.tabulate(instances.size)(m)

  /** Supervisor id watching each watchdog id. */
  val watchedBy: Map[Int, Int] =
    supervisors.zipWithIndex
      .flatMap((s, i) => s.strategy.watched.flatMap(findWatchdog).map(_ -> i))
      .toMap

  val timerOwner: Vector[Path] = timers.map(ownerOf)
  val actionOwner: Vector[Path] = actions.map(ownerOf)
  val watchdogOwner: Vector[Path] = watchdogs.map(ownerOf)
  val portChains: Vector[List[Mode[?]^{}]] = portOwner.map(chainOf)
  val timerChains: Vector[List[Mode[?]^{}]] =
    timers.zip(timerOwner).map((t, o) => elementChain(t.mode, o))
  val actionChains: Vector[List[Mode[?]^{}]] =
    actions.zip(actionOwner).map((a, o) => elementChain(a.mode, o))
  val watchdogChains: Vector[List[Mode[?]^{}]] =
    watchdogs.zip(watchdogOwner).map((w, o) => elementChain(w.mode, o))

  /** The same program with structure version `v`. */
  private[reactors] def at(v: Long): Assembly =
    new Assembly(
      root,
      instances,
      ports,
      timers,
      actions,
      watchdogs,
      supervisors,
      modes,
      edges,
      reactions,
      warnings,
      unusedAllows,
      owners,
      portIds,
      timerIds,
      actionIds,
      watchdogIds,
      reactorIds,
      definitionIds,
      enclaveIds,
      dag,
      contrib,
      log,
      v
    )

@caps.assumeSafe
object Assembly:

  /** Nodes (reactions weigh 1, ports 0) and edges that one reactor adds to the precedence DAG.
    * `relaxed`: priority edges left out because the two reactions may reorder ([[Access]]); they
    * still count for causality loops.
    */
  final case class Contribution(
      nodes: Map[AnyRef, Int],
      edges: Set[(AnyRef, AnyRef)],
      relaxed: Set[(AnyRef, AnyRef)] = Set.empty
  )

  /** Channel pairs of a connection, as assembly pairs them (no checks). */
  private[reactors] def pairs(c: Connection): Vector[(Port[?]^{}, Port[?]^{})] =
    val l = c.left.flatMap(_.channels)
    val r = c.right.flatMap(_.channels)
    if c.iterated then
      if l.isEmpty then Vector.empty else r.indices.map(i => l(i % l.size) -> r(i)).toVector
    else l.zip(r)

  /** Last mutation (by priority) of the nearest ancestor of `p` that has mutations. */
  private def nearestMutation(p: Path, find: Path => Option[Instance]): Option[Reaction[?]] =
    p.parent.flatMap { q =>
      find(q)
        .flatMap(_.members.reactions.filter(_.isMutation).lastOption)
        .orElse(nearestMutation(q, find))
    }

  /** The engine runs a level in parallel: no two reactions of one reactor on one level may
    * interfere ([[Access]]), except reactions of different modes (never active together). Other
    * reactors cannot share state, and ports between them are DAG edges. A violation is a bug of
    * the level assignment.
    */
  private def proveLevelsSeparate(infos: Vector[ReactionInfo]): Unit =
    def exclusive(a: ReactionInfo, b: ReactionInfo): Boolean =
      (a.reaction.mode, b.reaction.mode) match
        case (Some(x), Some(y)) => x ne y
        case _                  => false
    infos.groupBy(ri => (ri.level, ri.owner)).valuesIterator.filter(_.size > 1).foreach { rs =>
      for
        i <- rs.indices
        j <- (i + 1) until rs.size
        if !exclusive(rs(i), rs(j))
      do
        val o = Access.of(rs(i).reaction).overlap(Access.of(rs(j).reaction))
        if o.nonEmpty then
          throw AssemblyError(
            Vector(
              s"internal: ${rs(i).fqn} and ${rs(j).fqn} share level ${rs(i).level} but both use " +
                o.mkString(", ")
            )
          )
    }

  /** The part of the precedence DAG that instance `i` declares: its ports and reactions, edges from
    * the ports a reaction depends on and to the ports it writes, undelayed connections, priority
    * within the reactor (mutations first, unless in different modes), and an edge from the nearest
    * ancestor mutation to each reaction (thesis Algorithm 9, L7).
    */
  private[reactors] def contribution(i: Instance, find: Path => Option[Instance]): Contribution =
    val reactions = i.members.reactions
    val ports = i.members.ports.flatMap(_.channels)
    val nodes: Map[AnyRef, Int] = ports.map(p => (p: AnyRef) -> 0).toMap ++
      reactions.map(x => (x: AnyRef) -> 1)
    val fromReactions = reactions.flatMap { x =>
      x.triggers.flatMap {
        case ps: PortSet[?] => ps.channels.map(p => (p: AnyRef) -> (x: AnyRef))
        case _              => Vector.empty
      } ++ x.sources.flatMap { case ps: PortSet[?] =>
        ps.channels.map(p => (p: AnyRef) -> (x: AnyRef))
      } ++ x.effects.flatMap {
        case ps: PortSet[?] => ps.channels.map(p => (x: AnyRef) -> (p: AnyRef))
        case _              => Vector.empty
      }
    }
    val fromConnections = i.connections.flatMap { c =>
      if c.delay.isEmpty && !c.physical then pairs(c).map((a, b) => (a: AnyRef) -> (b: AnyRef))
      else Vector.empty
    }
    val g = reactions.zipWithIndex.sortBy((x, k) => (if x.isMutation then 0 else 1, k)).map(_._1)
    def differentModes(a: Reaction[?], b: Reaction[?]): Boolean = (a.mode, b.mode) match
      case (Some(x), Some(y)) => x ne y
      case _                  => false
    // Reactions of one reactor run in priority order, unless their accesses are separate (then
    // the order is not observable and they may share a level; a deviation from LF).
    val (priority, relaxed) = (for
      a <- g.indices
      b <- (a + 1) until g.size
      if !differentModes(g(a), g(b))
    yield (g(a), g(b))).partition((x, y) => !Access.mayReorder(x, y))
    def refs(ps: IndexedSeq[(Reaction[?], Reaction[?])]) =
      ps.map((x, y) => (x: AnyRef) -> (y: AnyRef))
    val fromAncestor =
      nearestMutation(i.path, find).toVector.flatMap(m =>
        reactions.map(x => (m: AnyRef) -> (x: AnyRef))
      )
    Contribution(
      nodes,
      (fromReactions ++ fromConnections ++ refs(priority) ++ fromAncestor).toSet,
      refs(relaxed).toSet
    )

  /** Reaction-to-reaction edges: from each reaction, the reactions reachable through ports only.
    * `keep` restricts the nodes walked.
    */
  private[reactors] def contract(
      keep: AnyRef => Boolean,
      edges: Vector[(AnyRef, AnyRef)]
  ): Map[AnyRef, Set[AnyRef]] =
    val succ = edges.filter((a, b) => keep(a) && keep(b)).groupMap(_._1)(_._2)
    def isReaction(n: AnyRef): Boolean = n.isInstanceOf[Reaction[?]]
    succ.keys
      .filter(isReaction)
      .map { r =>
        @annotation.tailrec
        def go(todo: List[AnyRef], seen: Set[AnyRef], out: Set[AnyRef]): Set[AnyRef] = todo match
          case Nil                        => out
          case n :: rest if seen(n)       => go(rest, seen, out)
          case n :: rest if isReaction(n) => go(rest, seen + n, out + n)
          case n :: rest                  =>
            go(succ.getOrElse(n, Vector.empty).toList ++ rest, seen + n, out)
        r -> go(succ(r).toList, Set.empty, Set.empty)
      }
      .toMap

  /** lfc `addDownstreamReactions`: no data edge joins two reactions of one reactor in different
    * modes of it (mutually exclusive). Ports are shared nodes, so for a reader with such a writer
    * each edge `port -> reader` is replaced by edges from the reactions that reach the port through
    * ports only, except the exclusive ones. Returns (edges to remove, edges to add).
    */
  private[reactors] def exclusiveModeEdges(
      edges: Iterable[(AnyRef, AnyRef)],
      ownerOf: Reaction[?] => Int
  ): (Set[(AnyRef, AnyRef)], Set[(AnyRef, AnyRef)]) =
    def exclusive(a: Reaction[?], b: Reaction[?]): Boolean =
      ownerOf(a) == ownerOf(b) && a.mode.isDefined && b.mode.isDefined &&
        !a.mode.exists(_ eq b.mode.get)
    val pred = edges.groupMap(_._2)(_._1)
    // Reactions that reach `p` through ports only.
    def writers(p: AnyRef): Set[Reaction[?]] =
      @annotation.tailrec
      def go(todo: List[AnyRef], seen: Set[AnyRef], out: Set[Reaction[?]]): Set[Reaction[?]] =
        todo match
          case Nil       => out
          case q :: rest =>
            val (rs, ps) = pred.getOrElse(q, Nil).toList.partition(_.isInstanceOf[Reaction[?]])
            val fresh = ps.filterNot(seen.contains)
            go(fresh ++ rest, seen ++ fresh, out ++ rs.map(_.asInstanceOf[Reaction[?]]))
      go(List(p), Set(p), Set.empty)
    val pairs = pred.toVector.flatMap {
      case (x: Reaction[?], ps) if x.mode.isDefined =>
        val ins = ps.filterNot(_.isInstanceOf[Reaction[?]]).map(p => p -> writers(p))
        if ins.exists(_._2.exists(exclusive(_, x))) then
          ins.map((p, ws) =>
            (p -> x, ws.filterNot(exclusive(_, x)).map(w => (w: AnyRef) -> (x: AnyRef)))
          )
        else Vector.empty
      case _ => Vector.empty
    }
    (pairs.map(_._1).toSet, pairs.flatMap(_._2).toSet)

  /** Inferred deadline of each reaction: the minimum of its own and all downstream deadlines. */
  private def inferDeadlines(dag: Dag[AnyRef]): Map[AnyRef, Option[Duration]] =
    def own(n: AnyRef): Option[Duration] = n match
      case x: Reaction[?] => x.deadline.map(_.delay)
      case _              => None
    // Iterative post-order: chains of dynamically created reactors can be long.
    @annotation.tailrec
    def go(
        stack: List[(AnyRef, Boolean)],
        memo: Map[AnyRef, Option[Duration]]
    ): Map[AnyRef, Option[Duration]] = stack match
      case Nil                                => memo
      case (n, _) :: rest if memo.contains(n) => go(rest, memo)
      case (n, expanded) :: rest              =>
        val next = dag.succ.getOrElse(n, Set.empty)
        if expanded then
          go(rest, memo.updated(n, (own(n).toList ++ next.flatMap(memo(_))).minOption))
        else go(next.toList.filterNot(memo.contains).map(_ -> false) ++ ((n, true) :: rest), memo)
    dag.nodes.foldLeft(Map.empty[AnyRef, Option[Duration]])((m, root) => go(List(root -> false), m))

  /** Elaborates and builds the program rooted at `main`. Throws [[AssemblyError]]. A warning fails
    * it unless its connection allows the kind; an allow that suppresses nothing fails it too.
    */
  def of(main: Reactor^): Assembly = checked(lenient(main))

  /** As [[of]], but warnings and unused allows do not fail: they are in the result, for tools and
    * for tests of a warning itself.
    */
  def lenient(main: Reactor^): Assembly =
    Elaborate(main) match
      case Left(e)     => throw e
      case Right(root) => ofInstance(root)

  /** Builds the program of an elaborated tree, leniently (see [[lenient]]). */
  def ofInstance(root: Instance): Assembly =
    if root.path != Path.main then throw AssemblyError(Vector(s"$root is not a top-level instance"))
    val log = StructureLog(root)
    build(root, None, log, log.version)

  private def checked(a: Assembly): Assembly =
    if a.problems.nonEmpty then throw AssemblyError(a.problems)
    a

  /** Assembles the program again after mutations changed instances `touched` (their connections,
    * children or supervised children): `root` is the new tree. Levels are recomputed only
    * downstream of the change ([[Dag.update]]).
    */
  private[reactors] def reassemble(old: Assembly, root: Instance, touched: Set[Path]): Assembly =
    val n = checked(build(root, Some(old -> touched), old.log, old.structureVersion))
    // Frames name links by edge id: the federation's own connections come first, so a mutation
    // inside a federate does not renumber them.
    def ids(a: Assembly) = a.links.map(e => (e.id, a.ports(e.src), a.ports(e.dst)))
    if ids(n) != ids(old) then
      throw AssemblyError(Vector("a mutation changed the federation's links"))
    n

  private def build(
      root: Instance,
      prev: Option[(Assembly, Set[Path])],
      log: StructureLog^,
      version: Long
  ): Assembly =
    // Each check returns its errors; they are joined in check order before the graph is built.
    val insts = root.all
    val reactorIds = insts.map(_.path).zipWithIndex.toMap
    val definitionIds: Map[Reactor^{}, Int] = insts.map(_.definition).zipWithIndex.toMap
    def find(p: Path): Option[Instance] = reactorIds.get(p).map(insts)
    def pathOf(i: Int): Path = insts(i).path
    def isEnclave(i: Int): Boolean = insts(i).isEnclave && i != 0

    // Owners: every element an instance lists, its port channels and its builtins.
    val owners: Map[AnyRef, Int] = insts.zipWithIndex.flatMap { (inst, i) =>
      val d = inst.definition
      val builtins: Vector[AnyRef^{}] = Vector(d.startup, d.shutdown, d.reset).map(Untracked(_))
      (Elaborate.owned(inst) ++ inst.members.ports.flatMap(_.channels) ++ builtins).map(_ -> i)
    }.toMap

    // Enclaves: an enclave root and its descendants, up to nested enclave roots.
    val roots = insts.indices.filter(isEnclave).toVector
    // `insts` is in pre-order: a parent comes before its children.
    def parentId(i: Int): Option[Int] = pathOf(i).parent.flatMap(reactorIds.get)
    val enclaveIds: Vector[Int] = insts.indices.foldLeft(Vector.empty[Int]) { (b, i) =>
      b :+ (if isEnclave(i) then roots.indexOf(i) + 1 else parentId(i).fold(0)(b(_)))
    }
    val chainArr: Vector[List[Mode[?]^{}]] =
      insts.indices.foldLeft(Vector.empty[List[Mode[?]^{}]]) { (b, i) =>
        b :+ (insts(i).placement.parentMode.toList ++ parentId(i).fold(List.empty[Mode[?]^{}])(b(_)))
      }
    val enclaveModeErrors =
      roots.filter(chainArr(_).nonEmpty).map(i => s"enclave ${pathOf(i)} cannot be inside a mode")

    val ports: Vector[Port[?]^{}] = insts.flatMap(_.members.ports.flatMap(_.channels))
    val timers = insts.flatMap(_.members.timers)
    val actions: Vector[Action[?]^{}] = insts.flatMap(i =>
      i.members.actions ++ i.members.supervisors.map(s => Untracked(s.faults))
    )
    val watchdogs = insts.flatMap(_.members.watchdogs)
    val supervisors = insts.flatMap(_.members.supervisors)
    val modes = insts.flatMap(_.members.modes)
    val connections = insts.zipWithIndex.flatMap((inst, i) => inst.connections.map(_ -> i))
    val reactionList = insts.zipWithIndex.flatMap((inst, i) =>
      inst.members.reactions.zipWithIndex.map((r, k) => (r, i, k))
    )
    val portIds = ports.zipWithIndex.toMap
    val timerIds = timers.zipWithIndex.toMap
    val actionIds = actions.zipWithIndex.toMap
    val watchdogIds = watchdogs.zipWithIndex.toMap
    def ownerOfPort(p: Port[?]^{}): Option[Int] = owners.get(p)

    // Modes: exactly one initial mode per modal reactor.
    val initialModeErrors = insts.flatMap { inst =>
      val ms = inst.members.modes
      Option.when(ms.nonEmpty && ms.count(_.initial) != 1)(
        s"${inst.path} must have exactly one initial mode, has ${ms.count(_.initial)}"
      )
    }

    def unknown(p: Port[?]^{}): Option[String] =
      Option.unless(portIds.contains(p))(s"port $p is not listed by a reactor of this program")

    // Connections, paired channel by channel.
    val pairedAll = connections.map { (c, co) =>
      val owner = pathOf(co)
      val l = c.left.flatMap(_.channels)
      val r = c.right.flatMap(_.channels)
      val (pairs, warning) =
        if c.iterated then
          // As lfc (`ReactorInstance.connectPortInstances`): warn, repeat the left side, the last
          // repetition may be partial.
          val w = Option.when(l.isEmpty || r.size % l.size != 0)(
            AssemblyWarning(
              Warning.WidthNotMultiple,
              s"connection in $owner: right width ${r.size} is not a multiple of left width ${l.size}",
              c,
              owner
            )
          )
          val ps = if l.isEmpty then Vector.empty else r.indices.map(i => l(i % l.size) -> r(i))
          (ps.toVector, w)
        else
          val w = Option.when(l.size != r.size)(
            AssemblyWarning(
              Warning.WidthMismatch,
              s"connection in $owner: left width ${l.size} != right width ${r.size}",
              c,
              owner
            )
          )
          (l.zip(r), w)
      (c, co, pairs, warning)
    }
    val warnings = pairedAll.flatMap(_._4)
    val (edges, edgeErrors) = pairedAll
      .flatMap((c, co, pairs, _) => pairs.map((s, d) => (c, co, s, d)))
      .foldLeft((Vector.empty[ChannelEdge], Vector.empty[String])) {
        case ((es, errs), (c, co, s, d)) =>
          val owner = pathOf(co)
          val so = ownerOfPort(s)
          val dob = ownerOfPort(d)
          val srcOk = so
            .exists(o => (o == co && s.isInput) || (pathOf(o).parent.contains(owner) && !s.isInput))
          val dstOk = dob
            .exists(o => (o == co && !d.isInput) || (pathOf(o).parent.contains(owner) && d.isInput))
          if so.isEmpty || dob.isEmpty then (es, errs ++ unknown(s).orElse(unknown(d)))
          else
            val bad =
              Option.unless(srcOk)(
                s"connection in $owner: ${pathOf(so.get)}.$s cannot be a source here"
              ) ++ Option.unless(dstOk)(
                s"connection in $owner: ${pathOf(dob.get)}.$d cannot be a destination here"
              )
            val edge = Option.when(srcOk && dstOk)(
              ChannelEdge(
                es.size,
                portIds(s),
                portIds(d),
                c.delay,
                c.physical,
                c.mode.toList ++ chainArr(co),
                c,
                owner
              )
            )
            (es ++ edge, errs ++ bad)
      }

    def rname(r: Reaction[?], o: Int, k: Int): String =
      s"${pathOf(o)}.${r.label.getOrElse(s"reaction_${k + 1}")}"
    def pfqn(p: Port[?]^{}): String = ownerOfPort(p).fold(p.name)(o => s"${pathOf(o)}.${p.name}")

    // Reaction references.
    def readable(o: Int, p: Port[?]^{}): Boolean =
      ownerOfPort(p).exists(po =>
        (po == o && p.isInput) || (pathOf(po).parent.contains(pathOf(o)) && !p.isInput)
      )
    def writable(o: Int, p: Port[?]^{}): Boolean =
      ownerOfPort(p).exists(po =>
        (po == o && !p.isInput) || (pathOf(po).parent.contains(pathOf(o)) && p.isInput)
      )

    /** The elements of `es` that belong to reactor `o`, and an error for each other one. Not
      * generic: `E^{}` of a type parameter bounded by a capability keeps its root (S2-4).
      */
    def ownErrors(name: String, o: Int, es: Vector[AnyRef^{}], what: String): Vector[String] =
      es.flatMap { e =>
        owners.get(e) match
          case Some(x) if x == o => None
          case Some(x) => Some(s"$name: $what ${pathOf(x)}.$e does not belong to ${pathOf(o)}")
          case None    => Some(s"$name: $what $e is not listed by ${pathOf(o)}")
      }

    // A watchdog handler may only schedule actions of its own reactor.
    val watchdogErrors = watchdogs.flatMap { w =>
      val o = owners(w)
      w.effects
        .filterNot {
          case a: Action[?] => owners.get(a).contains(o)
          case _            => false
        }
        .map(e => s"watchdog ${pathOf(o)}.$w: effect $e is not an action of ${pathOf(o)}")
    }

    // Supervisors: direct children, each supervised once, in the owner's enclave.
    def inside(r: Int, top: Int): Boolean = pathOf(top).contains(pathOf(r))
    val (_, supervisorErrors) = supervisors
      .foldLeft((Map.empty[Int, String], Vector.empty[String])) { case ((once, errs), s) =>
        val o = owners(s)
        val sname = s"${pathOf(o)}.$s"
        val empty = Option.when(s.children.isEmpty)(s"supervisor $sname has no children")
        // A deleted child is no longer supervised.
        val alive = insts(o).supervisedBy(s).flatMap(definitionIds.get)
        val (next, childErrors) = alive.foldLeft((once, Vector.empty[String])) {
          case ((seen, es), c) =>
            val placement =
              if !pathOf(c).parent.contains(pathOf(o)) then
                Some(s"supervisor $sname: ${pathOf(c)} is not a child of ${pathOf(o)}")
              else if enclaveIds(c) != enclaveIds(o) then
                Some(s"supervisor $sname: ${pathOf(c)} is an enclave; supervise inside the enclave")
              else if roots.exists(x => x != c && inside(x, c)) then
                Some(
                  s"supervisor $sname: ${pathOf(c)} contains an enclave; supervise inside the enclave"
                )
              else None
            seen.get(c) match
              case Some(other) =>
                (seen, es ++ placement :+ s"${pathOf(c)} has two supervisors: $other and $sname")
              case None => (seen.updated(c, sname), es ++ placement)
        }
        val watchErrors = s.strategy.watched
          .filter(watchdogIds.contains)
          .filterNot(w => alive.exists(inside(owners(w), _)))
          .map(w =>
            s"supervisor $sname watches ${pathOf(owners(w))}.$w, which is not in a supervised child"
          )
        val directives = s.strategy.default +: s.strategy.rules.map(_._2)
        val switchErrors = directives.collect {
          case Directive.Switch(t) if !owners.get(Untracked(t.mode)).contains(o) =>
            s"supervisor $sname switches to ${t.mode}, which is not a mode of ${pathOf(o)}"
        }
        val negative =
          Option.when(s.strategy.maxRestarts < 0)(s"supervisor $sname: maxRestarts is negative")
        (next, errs ++ empty ++ childErrors ++ watchErrors ++ switchErrors ++ negative)
      }

    final case class Pre(
        reaction: Reaction[?],
        owner: Int,
        index: Int,
        order: Int,
        chain: List[Mode[?]^{}],
        trigPorts: Vector[Int],
        readPorts: Set[Int],
        writePorts: Set[Int],
        trigTimers: Vector[Int],
        trigActions: Vector[Int],
        effActions: Set[Int],
        builtins: Vector[BuiltinKind],
        effModes: Set[Mode[?]^{}],
        trigWatchdogs: Vector[Int],
        effWatchdogs: Set[Int]
    ):
      def fqn: String = rname(reaction, owner, index)
    val presChecked = reactionList.zipWithIndex.map { case ((r, o, k), order) =>
      val name = rname(r, o, k)
      // The ports a reaction may use, and an error for each other one.
      def usable(ps: Vector[Port[?]^{}], ok: Port[?]^{} => Boolean, what: String) =
        (
          ps.filter(ok),
          ps.filterNot(ok).map(p => unknown(p).getOrElse(s"$name: port ${pfqn(p)} cannot $what"))
        )
      def channels(refs: Vector[AnyRef^{}]): Vector[Port[?]^{}] =
        refs.collect { case ps: PortSet[?] => Untracked.all(ps.channels) }.flatten
      val (trigPorts, e1) =
        usable(channels(r.triggers), readable(o, _), "trigger this reaction")
      val (usePorts, e2) =
        usable(channels(r.sources), readable(o, _), "be a source of this reaction")
      val (effPorts, e3) =
        usable(channels(r.effects), writable(o, _), "be an effect of this reaction")
      def mine(e: AnyRef^{}): Boolean = owners.get(e).contains(o)
      val t0: Vector[Timer^{}] = Untracked.all(r.triggers.collect { case t: Timer => t })
      val a0: Vector[Action[?]^{}] = Untracked.all(r.triggers.collect { case a: Action[?] => a })
      val w0: Vector[Watchdog^{}] = Untracked.all(r.triggers.collect { case w: Watchdog => w })
      val b0: Vector[Builtin^{}] = Untracked.all(r.triggers.collect { case b: Builtin => b })
      val ea0: Vector[Action[?]^{}] = Untracked.all(r.effects.collect { case a: Action[?] => a })
      val ew0: Vector[Watchdog^{}] = Untracked.all(r.effects.collect { case w: Watchdog => w })
      val em0: Vector[Mode[?]^{}] =
        Untracked.all(r.effects.collect { case ModeTransition(m, _) => m })
      val (tt, e4) = (t0.filter(mine), ownErrors(name, o, t0, "timer"))
      val (ta, e5) = (a0.filter(mine), ownErrors(name, o, a0, "action"))
      val (tw, e6) = (w0.filter(mine), ownErrors(name, o, w0, "watchdog"))
      val (bi, e7) = (b0.filter(mine), ownErrors(name, o, b0, "builtin"))
      val (ea, e8) = (ea0.filter(mine), ownErrors(name, o, ea0, "action"))
      val (ew, e9) = (ew0.filter(mine), ownErrors(name, o, ew0, "watchdog"))
      val (em, e10) = (em0.filter(mine), ownErrors(name, o, em0, "mode"))
      val errs = e1 ++ e2 ++ e3 ++ e4 ++ e5 ++ e6 ++ e7 ++ e8 ++ e9 ++ e10
      val tp = trigPorts.map(portIds)
      val wp = effPorts.map(portIds).toSet
      Pre(
        r,
        o,
        k,
        order,
        r.mode.toList ++ chainArr(o),
        tp.distinct,
        tp.toSet ++ usePorts.map(portIds) ++ wp,
        wp,
        tt.map(timerIds).distinct,
        ta.map(actionIds).distinct,
        ea.map(actionIds).toSet,
        bi.map(_.kind).distinct,
        em.toSet,
        tw.map(watchdogIds).distinct,
        ew.map(watchdogIds).toSet
      ) -> errs
    }
    val pres = presChecked.map(_._1)
    val reactionErrors = presChecked.flatMap(_._2)

    // One source per destination channel: a connection or the reactions of one reactor. Sources in
    // different modes of one reactor exclude each other (LFValidator: one per mode).
    def exclusive(a: List[Mode[?]^{}], b: List[Mode[?]^{}]): Boolean =
      a.exists(m => b.exists(n => owners.get(m) == owners.get(n) && (m ne n)))
    val fromEdges: Map[Int, Vector[Vector[List[Mode[?]^{}]]]] =
      edges.groupMap(_.dst)(e => Vector(e.chain))
    val fromReactions: Map[Int, Vector[Vector[List[Mode[?]^{}]]]] =
      pres
        .flatMap(p => p.writePorts.map(w => (w, p.owner, p.chain)))
        .groupBy((w, o, _) => (w, o))
        .toVector
        .sortBy((k, _) => k)
        .groupMap(_._1._1)(_._2.map(_._3))
    val sourceErrors = ports.indices.toVector.flatMap { i =>
      val srcs = fromEdges.getOrElse(i, Vector.empty) ++ fromReactions.getOrElse(i, Vector.empty)
      val clash = srcs.indices.exists(a =>
        (a + 1 until srcs.size).exists(b =>
          srcs(a).exists(x => srcs(b).exists(y => !exclusive(x, y)))
        )
      )
      Option.when(clash)(
        s"port ${pfqn(ports(i))} has ${srcs.size} sources; at most one is allowed"
      )
    }

    // Enclaves: reactions only touch ports of their own enclave; connections between enclaves
    // are outside modes and have no zero-delay cycle.
    def enclOfPort(q: Int): Int = enclaveIds(owners(ports(q)))
    val enclavePortErrors = pres.flatMap { p =>
      val e = enclaveIds(p.owner)
      (p.readPorts ++ p.writePorts).toVector
        .filter(enclOfPort(_) != e)
        .map(q => s"${p.fqn}: port ${pfqn(ports(q))} is in another enclave; use a connection")
    }
    def crossing(e: ChannelEdge): Boolean = enclOfPort(e.src) != enclOfPort(e.dst)
    val enclaveEdgeErrors = edges
      .filter(e => crossing(e) && e.chain.nonEmpty)
      .map(e =>
        s"connection ${pfqn(ports(e.src))} -> ${pfqn(ports(e.dst))} " +
          "between enclaves cannot be inside a mode"
      )
    val zeroDelay: Map[Int, Set[Int]] = edges
      .flatMap { e =>
        // Links may form zero-delay cycles: federates start a tag provisionally (PTAG).
        Option.when(crossing(e) && e.delay.isEmpty && !e.physical && e.link.isEmpty)(
          enclOfPort(e.src) -> enclOfPort(e.dst)
        )
      }
      .groupMap(_._1)(_._2)
      .view
      .mapValues(_.toSet)
      .toMap

    // Federation: only federates and links at the top; links exactly between federates.
    def federateRoot(i: Int): Option[Path] =
      Option.when(pathOf(i).segments.size > 1)(Path(pathOf(i).segments.take(2)))
    val isFederation = root.definition match
      case _: Federation => true
      case _             => false
    val federationErrors =
      if !isFederation then Vector.empty
      else
        val m = root.members
        val notFederates = root.children
          .filter(_.federateSpec.isEmpty)
          .map(c => s"${c.path} in a federation must be a federate")
        val notLinks = root.connections
          .filter(_.link.isEmpty)
          .map(_ =>
            s"connection in federation ${root.path}: use `link` (codec and timing contract)"
          )
        val other = Vector(
          "ports" -> m.ports.size,
          "timers" -> m.timers.size,
          "actions" -> m.actions.size,
          "watchdogs" -> m.watchdogs.size,
          "modes" -> m.modes.size,
          "reactions" -> m.reactions.size,
          "supervisors" -> m.supervisors.size
        )
        notFederates ++ notLinks ++ other.collect {
          case (k, n) if n > 0 =>
            s"federation ${root.path} may contain only federates and links, not $k"
        }
    val nestedFederationErrors = insts.zipWithIndex.collect {
      case (inst, i) if i != 0 && inst.definition.isInstanceOf[Federation^{}] =>
        s"federation ${inst.path} must be the top-level reactor"
    }
    val linkErrors = edges.flatMap { e =>
      val (a, b) = (federateRoot(owners(ports(e.src))), federateRoot(owners(ports(e.dst))))
      val crosses = isFederation && a != b
      Option.when(e.link.isDefined && !crosses)(
        s"link ${pfqn(ports(e.src))} -> ${pfqn(ports(e.dst))} must connect two different federates"
      )
    }
    def reaches(from: Int, to: Int): Boolean =
      @annotation.tailrec
      def go(todo: List[Int], seen: Set[Int]): Boolean = todo match
        case Nil       => false
        case n :: rest =>
          val next = zeroDelay.getOrElse(n, Set.empty)
          if next.contains(to) then true
          else
            val fresh = next.filterNot(seen.contains)
            go(fresh.toList ++ rest, seen ++ fresh)
      go(List(from), Set(from))
    val cycleErrors = zeroDelay.keys.toVector.sorted.filter(s => reaches(s, s)).map { s =>
      s"zero-delay cycle between enclaves through ${
          if s == 0 then root.path else pathOf(roots(s - 1))
        }; add `after`"
    }

    val errs = enclaveModeErrors ++ initialModeErrors ++ edgeErrors ++ watchdogErrors ++
      supervisorErrors ++ reactionErrors ++ sourceErrors ++ enclavePortErrors ++
      enclaveEdgeErrors ++ federationErrors ++ nestedFederationErrors ++ linkErrors ++ cycleErrors
    if errs.nonEmpty then throw AssemblyError(errs)

    // Precedence graph: reactions (weight 1) and ports (weight 0) in one DAG. Each reactor
    // contributes its own nodes and edges, so a mutation only recomputes the touched reactors.
    val contrib: Map[Path, Contribution] = insts.map { inst =>
      val reuse = prev.flatMap { (old, touched) =>
        if touched.contains(inst.path) then None
        else
          old.contrib.get(inst.path).filter { _ =>
            old.reactorIds.get(inst.path).exists { oi =>
              val o = old.instances(oi)
              (o.members eq inst.members) && o.connections == inst.connections
            }
          }
      }
      inst.path -> reuse.getOrElse(contribution(inst, find))
    }.toMap
    val reactionOwner: Map[Reaction[?], Int] = pres.map(p => p.reaction -> p.owner).toMap
    lazy val baseEdges = contrib.valuesIterator.flatMap(_.edges).toVector
    def exclusiveEdges(
        m: Vector[Mode[?]^{}],
        es: => Vector[(AnyRef, AnyRef)],
        ow: Reaction[?] => Int
    ) =
      if m.isEmpty then (Set.empty, Set.empty) else exclusiveModeEdges(es, ow)
    val (exclRemove, exclAdd) = exclusiveEdges(modes, baseEdges, reactionOwner)
    lazy val allEdges =
      if exclRemove.isEmpty then baseEdges
      else baseEdges.filterNot(exclRemove.contains) ++ exclAdd
    // Contributions do not hold the replaced edges: rebuild when either assembly has any.
    val incremental = prev.filter { (old, _) =>
      exclRemove.isEmpty &&
      exclusiveEdges(
        old.modes,
        old.contrib.valuesIterator.flatMap(_.edges).toVector,
        r => old.ownerId(r)
      )._1.isEmpty
    }
    val dagResult = incremental match
      case None =>
        Dag.build(contrib.valuesIterator.flatMap(_.nodes).toMap, allEdges)
      case Some((old, _)) =>
        val gone = old.reactors.filterNot(reactorIds.contains)
        val changed = insts.map(_.path).filter(r => !old.contrib.get(r).exists(_ eq contrib(r)))
        val delta = DagDelta[AnyRef](
          removeNodes = (gone.flatMap(old.contrib(_).nodes.keys) ++
            changed.flatMap(r =>
              old.contrib.get(r).fold(Set.empty)(_.nodes.keySet -- contrib(r).nodes.keySet)
            )).toSet,
          addNodes = changed.flatMap(r => contrib(r).nodes).toMap,
          removeEdges = changed.flatMap { r =>
            old.contrib.get(r).fold(Set.empty)(_.edges -- contrib(r).edges)
          }.toSet,
          addEdges = changed.flatMap { r =>
            contrib(r).edges -- old.contrib.get(r).fold(Set.empty)(_.edges)
          }.toSet
        )
        old.dag.update(delta)
    def loop(left: Set[AnyRef], es: Vector[(AnyRef, AnyRef)]): Nothing =
      val leftR = pres.filter(p => left.contains(p.reaction))
      val order = leftR.map(p => (p.reaction: AnyRef) -> p.order).toMap
      val succR = contract(left.contains, es)
      val cyc = findCycle(
        leftR.map(_.order).toSet,
        i => succR.getOrElse(pres(i).reaction, Set.empty).flatMap(order.get)
      )
      throw AssemblyError(Vector(s"causality loop: ${cyc.map(pres(_).fqn).mkString(" -> ")}"))
    val dag = dagResult match
      case Right(d)   => d
      case Left(left) => loop(left.toSet, allEdges)
    // The full priority order of LF (lfc rejects a loop through it), with the relaxed edges.
    val relaxedEdges = contrib.valuesIterator.flatMap(_.relaxed).toVector
    if relaxedEdges.nonEmpty then
      val full = allEdges ++ relaxedEdges
      Dag
        .build(contrib.valuesIterator.flatMap(_.nodes).toMap, full)
        .left
        .foreach(l => loop(l.toSet, full))

    // Deadline inference: minimum over downstream reactions.
    val inferredBy = inferDeadlines(dag)

    val n = pres.size
    val sorted = (0 until n).sortBy(i => (dag.level(pres(i).reaction), i)).toVector
    val rid = sorted.zipWithIndex.sortBy(_._1).map(_._2)
    val infos = sorted.map { i =>
      val p = pres(i)
      ReactionInfo(
        rid(i),
        p.reaction,
        p.owner,
        p.index,
        p.fqn,
        dag.level(p.reaction),
        p.chain,
        p.trigPorts,
        p.readPorts,
        p.writePorts,
        p.trigTimers,
        p.trigActions,
        p.effActions,
        p.builtins,
        p.effModes,
        inferredBy(p.reaction),
        p.trigWatchdogs,
        p.effWatchdogs
      )
    }

    if relaxedEdges.nonEmpty then proveLevelsSeparate(infos)

    // An allow is used when a connection of its statement gives the warning: the statement is the
    // owner's class and the connection's place among the owner's connections, so the instances
    // of one class (bank members) share it.
    val ws = warnings
    def site(c: Connection, owner: Path): (Class[?], String, Int) =
      val inst = insts(reactorIds(owner))
      (inst.definition.getClass, inst.definition.className, inst.connections.indexWhere(_ eq c))
    val used = ws.filter(_.allowed).map(w => (site(w.connection, w.owner), w.kind)).toSet
    val allowing = connections.filter(_._1.allow.nonEmpty).map((c, o) => (c, pathOf(o)))
    val bySite = allowing.groupBy(site)
    val unused = allowing.flatMap { (c, o) =>
      val s = site(c, o)
      c.allow.toVector
        .sortBy(_.ordinal)
        .filterNot(k => used((s, k)))
        .filter(_ => bySite(s).headOption.exists(_._1 eq c))
        .map(UnusedAllow(_, c, o))
    }

    new Assembly(
      root,
      insts,
      ports,
      timers,
      actions,
      watchdogs,
      supervisors,
      modes,
      edges,
      infos,
      ws,
      unused,
      owners,
      portIds,
      timerIds,
      actionIds,
      watchdogIds,
      reactorIds,
      definitionIds,
      enclaveIds,
      dag,
      contrib,
      log,
      version
    )

  /** Every node left after Kahn has a left predecessor, so walking backwards finds a cycle. */
  private def findCycle(nodes: Set[Int], succ: Int => Set[Int]): Vector[Int] =
    def pred(j: Int): Int = nodes.filter(i => succ(i).contains(j)).min
    @annotation.tailrec
    def walk(cur: Int, seen: Vector[Int]): Vector[Int] =
      val at = seen.indexOf(cur)
      if at >= 0 then (seen.drop(at) :+ cur).reverse
      else walk(pred(cur), seen :+ cur)
    walk(nodes.min, Vector.empty)
