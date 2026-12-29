package reactors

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
    chain: List[Mode[?]],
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
    chain: List[Mode[?]],
    triggerPorts: Vector[Int],
    readPorts: Set[Int],
    writePorts: Set[Int],
    triggerTimers: Vector[Int],
    triggerActions: Vector[Int],
    effectActions: Set[Int],
    triggerBuiltins: Vector[BuiltinKind],
    effectModes: Set[Mode[?]],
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
    val ports: Vector[Port[?]],
    val timers: Vector[Timer],
    val actions: Vector[Action[?]],
    val watchdogs: Vector[Watchdog],
    val supervisors: Vector[Supervisor],
    val modes: Vector[Mode[?]],
    val edges: Vector[ChannelEdge],
    val reactions: Vector[ReactionInfo],
    /** Every warning, also allowed ones (see [[AssemblyWarning.allowed]]). */
    val warnings: Vector[AssemblyWarning],
    val unusedAllows: Vector[UnusedAllow],
    owners: Map[AnyRef, Int],
    portIds: Map[Port[?], Int],
    timerIds: Map[Timer, Int],
    actionIds: Map[Action[?], Int],
    watchdogIds: Map[Watchdog, Int],
    private[reactors] val reactorIds: Map[Path, Int],
    definitionIds: Map[Reactor, Int],
    enclaveIds: Vector[Int],
    private[reactors] val dag: Dag[AnyRef],
    private[reactors] val contrib: Map[Path, Assembly.Contribution],
    private[reactors] val log: StructureLog,
    /** Version of [[log]] that this assembly reflects. */
    private[reactors] val structureVersion: Long
):
  /** The top-level definition. */
  def main: Reactor = root.definition

  /** Paths of the instances, by reactor id. */
  val reactors: Vector[Path] = instances.map(_.path)

  def portId(p: Port[?]): Int = portIds(p)
  def timerId(t: Timer): Int = timerIds(t)
  def actionId(a: Action[?]): Int = actionIds(a)
  def watchdogId(w: Watchdog): Int = watchdogIds(w)
  def reactorId(r: Path): Int = reactorIds(r)
  def hasPort(p: Port[?]): Boolean = portIds.contains(p)
  private[reactors] def findPort(p: Port[?]): Option[Int] = portIds.get(p)
  private[reactors] def findTimer(t: Timer): Option[Int] = timerIds.get(t)
  private[reactors] def findAction(a: Action[?]): Option[Int] = actionIds.get(a)
  private[reactors] def hasReactor(r: Path): Boolean = reactorIds.contains(r)
  private[reactors] def findWatchdog(w: Watchdog): Option[Int] = watchdogIds.get(w)

  /** The instance at `p`. */
  def instance(p: Path): Instance = instances(reactorIds(p))

  /** Id of the instance of a definition. */
  private[reactors] def findDefinition(r: Reactor): Option[Int] = definitionIds.get(r)

  /** Path of the instance that lists element `e` (a port channel, timer, action, watchdog, mode,
    * supervisor, reaction or builtin).
    */
  def ownerOf(e: AnyRef): Path = reactors(owners(e))
  def findOwner(e: AnyRef): Option[Path] = owners.get(e).map(reactors)
  private[reactors] def ownerId(e: AnyRef): Int = owners(e)

  /** Fully qualified name of an element: owner path and element name. */
  def fqn(e: Element): String = s"${ownerOf(e).fqn}.${e.name}"

  val portOwner: Vector[Path] = ports.map(ownerOf)
  def portFqn(p: Int): String = s"${portOwner(p).fqn}.${ports(p).name}"

  /** Enclave of each port. */
  val portEnclave: Vector[Int] = ports.map(p => enclaveIds(owners(p)))

  private lazy val edgeIds: Map[(Port[?], Port[?]), ChannelEdge] =
    edges.map(e => (ports(e.src), ports(e.dst)) -> e).toMap

  /** The edge from channel `src` to channel `dst`, if any. */
  private[reactors] def edgeBetween(src: Port[?], dst: Port[?]): Option[ChannelEdge] =
    edgeIds.get((src, dst))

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
  lazy val federation: Option[Federation] = main match
    case f: Federation => Some(f)
    case _             => None

  /** Federate instances in instance order. */
  lazy val federates: Vector[Instance] =
    federation.fold(Vector.empty)(_ => root.children.filter(_.federateSpec.isDefined))

  /** Federate of each enclave; -1 for the federation itself (enclave 0) or without federation. */
  lazy val federateOfEnclave: Vector[Int] =
    val m = Array.fill(enclaveCount)(-1)
    if federation.isDefined then
      reactors.foreach { r =>
        if r.segments.size > 1 then
          val top = Path(r.segments.take(2))
          m(enclaveOf(r)) = federates.indexWhere(_.path == top)
      }
    m.toVector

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
  def chainOf(r: Path): List[Mode[?]] = chains(reactorIds(r))

  private val chains: Vector[List[Mode[?]]] =
    val b = Array.fill(instances.size)(List.empty[Mode[?]])
    instances.indices.foreach { i =>
      val inst = instances(i)
      b(i) = inst.placement.parentMode.toList ++
        inst.path.parent.flatMap(reactorIds.get).fold(List.empty[Mode[?]])(b(_))
    }
    b.toVector

  /** Modes that enclose an element: its own mode, then those of its reactor. */
  def elementChain(mode: Option[Mode[?]], owner: Path): List[Mode[?]] =
    mode.toList ++ chainOf(owner)

  /** Reaction ids triggered by a port. */
  val portReaders: Vector[Vector[Int]] =
    val b = Vector.fill(ports.size)(Vector.newBuilder[Int])
    reactions.foreach(ri => ri.triggerPorts.foreach(p => b(p) += ri.rid))
    b.map(_.result())

  val timerReaders: Vector[Vector[Int]] =
    val b = Vector.fill(timers.size)(Vector.newBuilder[Int])
    reactions.foreach(ri => ri.triggerTimers.foreach(t => b(t) += ri.rid))
    b.map(_.result())

  val actionReaders: Vector[Vector[Int]] =
    val b = Vector.fill(actions.size)(Vector.newBuilder[Int])
    reactions.foreach(ri => ri.triggerActions.foreach(a => b(a) += ri.rid))
    b.map(_.result())

  val watchdogReaders: Vector[Vector[Int]] =
    val b = Vector.fill(watchdogs.size)(Vector.newBuilder[Int])
    reactions.foreach(ri => ri.triggerWatchdogs.foreach(w => b(w) += ri.rid))
    b.map(_.result())

  val outEdges: Vector[Vector[ChannelEdge]] =
    val b = Vector.fill(ports.size)(Vector.newBuilder[ChannelEdge])
    edges.foreach(e => b(e.src) += e)
    b.map(_.result())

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
    val b = Array.fill(instances.size)(Set.empty[Int])
    instances.indices.reverse.foreach { i =>
      b(i) = instances(i).children.foldLeft(Set(i))((acc, c) => acc ++ b(reactorIds(c.path)))
    }
    b.toVector

  /** Supervisor id watching each watchdog id. */
  val watchedBy: Map[Int, Int] =
    supervisors.zipWithIndex
      .flatMap((s, i) => s.strategy.watched.flatMap(findWatchdog).map(_ -> i))
      .toMap

  val timerOwner: Vector[Path] = timers.map(ownerOf)
  val actionOwner: Vector[Path] = actions.map(ownerOf)
  val watchdogOwner: Vector[Path] = watchdogs.map(ownerOf)
  val portChains: Vector[List[Mode[?]]] = portOwner.map(chainOf)
  val timerChains: Vector[List[Mode[?]]] =
    timers.zip(timerOwner).map((t, o) => elementChain(t.mode, o))
  val actionChains: Vector[List[Mode[?]]] =
    actions.zip(actionOwner).map((a, o) => elementChain(a.mode, o))
  val watchdogChains: Vector[List[Mode[?]]] =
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

object Assembly:

  /** Nodes (reactions weigh 1, ports 0) and edges that one reactor adds to the precedence DAG. */
  final case class Contribution(nodes: Map[AnyRef, Int], edges: Set[(AnyRef, AnyRef)])

  /** Channel pairs of a connection, as assembly pairs them (no checks). */
  private[reactors] def pairs(c: Connection): Vector[(Port[?], Port[?])] =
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
    val priority = for
      a <- g.indices
      b <- (a + 1) until g.size
      if !differentModes(g(a), g(b))
    yield (g(a): AnyRef) -> (g(b): AnyRef)
    val fromAncestor =
      nearestMutation(i.path, find).toVector.flatMap(m =>
        reactions.map(x => (m: AnyRef) -> (x: AnyRef))
      )
    Contribution(nodes, (fromReactions ++ fromConnections ++ priority ++ fromAncestor).toSet)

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
  def of(main: Reactor): Assembly = checked(lenient(main))

  /** As [[of]], but warnings and unused allows do not fail: they are in the result, for tools and
    * for tests of a warning itself.
    */
  def lenient(main: Reactor): Assembly =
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
      log: StructureLog,
      version: Long
  ): Assembly =
    val errors = Vector.newBuilder[String]
    val warnings = Vector.newBuilder[AssemblyWarning]

    val insts = root.all
    val reactorIds = insts.map(_.path).zipWithIndex.toMap
    val definitionIds = insts.map(_.definition).zipWithIndex.toMap
    def find(p: Path): Option[Instance] = reactorIds.get(p).map(insts)
    def pathOf(i: Int): Path = insts(i).path
    def isEnclave(i: Int): Boolean = insts(i).isEnclave && i != 0

    // Owners: every element an instance lists, its port channels and its builtins.
    val owners: Map[AnyRef, Int] = insts.zipWithIndex.flatMap { (inst, i) =>
      val d = inst.definition
      (Elaborate.owned(inst) ++ inst.members.ports.flatMap(_.channels) ++
        Vector(d.startup, d.shutdown, d.reset)).map(_ -> i)
    }.toMap

    // Enclaves: an enclave root and its descendants, up to nested enclave roots.
    val roots = insts.indices.filter(isEnclave).toVector
    val enclaveIds: Vector[Int] =
      val b = Array.fill(insts.size)(0)
      insts.indices.foreach { i =>
        b(i) =
          if isEnclave(i) then roots.indexOf(i) + 1
          else pathOf(i).parent.flatMap(reactorIds.get).fold(0)(b(_))
      }
      b.toVector
    val chainArr: Vector[List[Mode[?]]] =
      val b = Array.fill(insts.size)(List.empty[Mode[?]])
      insts.indices.foreach { i =>
        b(i) = insts(i).placement.parentMode.toList ++
          pathOf(i).parent.flatMap(reactorIds.get).fold(List.empty[Mode[?]])(b(_))
      }
      b.toVector
    roots.foreach { i =>
      if chainArr(i).nonEmpty then errors += s"enclave ${pathOf(i)} cannot be inside a mode"
    }

    val ports: Vector[Port[?]] = insts.flatMap(_.members.ports.flatMap(_.channels))
    val timers = insts.flatMap(_.members.timers)
    val actions = insts.flatMap(i => i.members.actions ++ i.members.supervisors.map(_.faults))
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
    def ownerOfPort(p: Port[?]): Option[Int] = owners.get(p)

    // Modes: exactly one initial mode per modal reactor.
    insts.foreach { inst =>
      val ms = inst.members.modes
      if ms.nonEmpty && ms.count(_.initial) != 1 then
        errors += s"${inst.path} must have exactly one initial mode, has ${ms.count(_.initial)}"
    }

    def known(p: Port[?]): Boolean =
      if portIds.contains(p) then true
      else
        errors += s"port $p is not listed by a reactor of this program"
        false

    // Connections, paired channel by channel.
    val edgeBuf = Vector.newBuilder[ChannelEdge]
    val pairedAll = connections.map { (c, co) =>
      val owner = pathOf(co)
      val l = c.left.flatMap(_.channels)
      val r = c.right.flatMap(_.channels)
      val pairs =
        if c.iterated then
          // As lfc (`ReactorInstance.connectPortInstances`): warn, repeat the left side, the last
          // repetition may be partial.
          if l.isEmpty || r.size % l.size != 0 then
            warnings += AssemblyWarning(
              Warning.WidthNotMultiple,
              s"connection in $owner: right width ${r.size} is not a multiple of left width ${l.size}",
              c,
              owner
            )
          if l.isEmpty then Vector.empty
          else r.indices.map(i => l(i % l.size) -> r(i)).toVector
        else
          if l.size != r.size then
            warnings += AssemblyWarning(
              Warning.WidthMismatch,
              s"connection in $owner: left width ${l.size} != right width ${r.size}",
              c,
              owner
            )
          l.zip(r)
      (c, co, pairs)
    }
    pairedAll
      .flatMap((c, co, pairs) => pairs.map((s, d) => (c, co, s, d)))
      .foldLeft(0) { case (edgeId, (c, co, s, d)) =>
        val owner = pathOf(co)
        val so = ownerOfPort(s)
        val dob = ownerOfPort(d)
        val srcOk =
          so.exists(o => (o == co && s.isInput) || (pathOf(o).parent.contains(owner) && !s.isInput))
        val dstOk = dob
          .exists(o => (o == co && !d.isInput) || (pathOf(o).parent.contains(owner) && d.isInput))
        if so.isEmpty || dob.isEmpty then
          val _ = known(s) && known(d)
          edgeId
        else
          if !srcOk then
            errors += s"connection in $owner: ${pathOf(so.get)}.$s cannot be a source here"
          if !dstOk then
            errors += s"connection in $owner: ${pathOf(dob.get)}.$d cannot be a destination here"
          if srcOk && dstOk then
            edgeBuf += ChannelEdge(
              edgeId,
              portIds(s),
              portIds(d),
              c.delay,
              c.physical,
              c.mode.toList ++ chainArr(co),
              c,
              owner
            )
            edgeId + 1
          else edgeId
      }
    val edges = edgeBuf.result()

    def rname(r: Reaction[?], o: Int, k: Int): String =
      s"${pathOf(o)}.${r.label.getOrElse(s"reaction_${k + 1}")}"
    def pfqn(p: Port[?]): String = ownerOfPort(p).fold(p.name)(o => s"${pathOf(o)}.${p.name}")

    // Reaction references.
    def readable(o: Int, p: Port[?]): Boolean =
      ownerOfPort(p).exists(po =>
        (po == o && p.isInput) || (pathOf(po).parent.contains(pathOf(o)) && !p.isInput)
      )
    def writable(o: Int, p: Port[?]): Boolean =
      ownerOfPort(p).exists(po =>
        (po == o && !p.isInput) || (pathOf(po).parent.contains(pathOf(o)) && p.isInput)
      )
    def own(name: String, o: Int, e: AnyRef, what: String): Boolean =
      owners.get(e) match
        case Some(x) if x == o => true
        case Some(x)           =>
          errors += s"$name: $what ${pathOf(x)}.$e does not belong to ${pathOf(o)}"
          false
        case None =>
          errors += s"$name: $what $e is not listed by ${pathOf(o)}"
          false

    // A watchdog handler may only schedule actions of its own reactor.
    watchdogs.foreach { w =>
      val o = owners(w)
      w.effects.foreach {
        case a: Action[?] if owners.get(a).contains(o) => ()
        case e => errors += s"watchdog ${pathOf(o)}.$w: effect $e is not an action of ${pathOf(o)}"
      }
    }

    // Supervisors: direct children, each supervised once, in the owner's enclave.
    def inside(r: Int, top: Int): Boolean = pathOf(top).contains(pathOf(r))
    val _ = supervisors
      .foldLeft(Map.empty[Int, String]) { (once, s) =>
        val o = owners(s)
        val sname = s"${pathOf(o)}.$s"
        if s.children.isEmpty then errors += s"supervisor $sname has no children"
        // A deleted child is no longer supervised.
        val alive = insts(o).supervisedBy(s).flatMap(definitionIds.get)
        val next = alive.foldLeft(once) { (seen, c) =>
          if !pathOf(c).parent.contains(pathOf(o)) then
            errors += s"supervisor $sname: ${pathOf(c)} is not a child of ${pathOf(o)}"
          else if enclaveIds(c) != enclaveIds(o) then
            errors += s"supervisor $sname: ${pathOf(c)} is an enclave; supervise inside the enclave"
          else if roots.exists(x => x != c && inside(x, c)) then
            errors += s"supervisor $sname: ${pathOf(c)} contains an enclave; supervise inside the enclave"
          seen.get(c) match
            case Some(other) =>
              errors += s"${pathOf(c)} has two supervisors: $other and $sname"
              seen
            case None => seen.updated(c, sname)
        }
        s.strategy.watched.filter(watchdogIds.contains).foreach { w =>
          if !alive.exists(inside(owners(w), _)) then
            errors += s"supervisor $sname watches ${pathOf(owners(w))}.$w, which is not in a supervised child"
        }
        val directives = s.strategy.default +: s.strategy.rules.map(_._2)
        directives.foreach {
          case Directive.Switch(t) if !owners.get(t.mode).contains(o) =>
            errors += s"supervisor $sname switches to ${t.mode}, which is not a mode of ${pathOf(o)}"
          case _ => ()
        }
        if s.strategy.maxRestarts < 0 then errors += s"supervisor $sname: maxRestarts is negative"
        next
      }

    final case class Pre(
        reaction: Reaction[?],
        owner: Int,
        index: Int,
        order: Int,
        chain: List[Mode[?]],
        trigPorts: Vector[Int],
        readPorts: Set[Int],
        writePorts: Set[Int],
        trigTimers: Vector[Int],
        trigActions: Vector[Int],
        effActions: Set[Int],
        builtins: Vector[BuiltinKind],
        effModes: Set[Mode[?]],
        trigWatchdogs: Vector[Int],
        effWatchdogs: Set[Int]
    ):
      def fqn: String = rname(reaction, owner, index)
    val pres = reactionList.zipWithIndex.map { case ((r, o, k), order) =>
      val name = rname(r, o, k)
      val trigPorts =
        r.triggers.collect { case ps: PortSet[?] => ps.channels }.flatten.filter { p =>
          if !readable(o, p) then
            if known(p) then errors += s"$name: port ${pfqn(p)} cannot trigger this reaction"
            false
          else true
        }
      val usePorts = r.sources.collect { case ps: PortSet[?] => ps.channels }.flatten.filter { p =>
        if !readable(o, p) then
          if known(p) then errors += s"$name: port ${pfqn(p)} cannot be a source of this reaction"
          false
        else true
      }
      val effPorts = r.effects.collect { case ps: PortSet[?] => ps.channels }.flatten.filter { p =>
        if !writable(o, p) then
          if known(p) then errors += s"$name: port ${pfqn(p)} cannot be an effect of this reaction"
          false
        else true
      }
      val tt = r.triggers.collect { case t: Timer if own(name, o, t, "timer") => timerIds(t) }
      val ta = r.triggers.collect { case a: Action[?] if own(name, o, a, "action") => actionIds(a) }
      val tw =
        r.triggers.collect { case w: Watchdog if own(name, o, w, "watchdog") => watchdogIds(w) }
      val bi = r.triggers.collect { case b: Builtin if own(name, o, b, "builtin") => b.kind }
      val ea = r.effects.collect { case a: Action[?] if own(name, o, a, "action") => actionIds(a) }
      val ew = r.effects.collect {
        case w: Watchdog if own(name, o, w, "watchdog") => watchdogIds(w)
      }
      val em = r.effects.collect { case ModeTransition(m, _) if own(name, o, m, "mode") => m }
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
        tt.distinct,
        ta.distinct,
        ea.toSet,
        bi.distinct,
        em.toSet,
        tw.distinct,
        ew.toSet
      )
    }

    // One source per destination channel: a connection or the reactions of one reactor. Sources in
    // different modes of one reactor exclude each other (LFValidator: one per mode).
    def exclusive(a: List[Mode[?]], b: List[Mode[?]]): Boolean =
      a.exists(m => b.exists(n => owners.get(m) == owners.get(n) && (m ne n)))
    val fromEdges: Map[Int, Vector[Vector[List[Mode[?]]]]] =
      edges.groupMap(_.dst)(e => Vector(e.chain))
    val fromReactions: Map[Int, Vector[Vector[List[Mode[?]]]]] =
      pres
        .flatMap(p => p.writePorts.map(w => (w, p.owner, p.chain)))
        .groupBy((w, o, _) => (w, o))
        .toVector
        .sortBy((k, _) => k)
        .groupMap(_._1._1)(_._2.map(_._3))
    ports.indices.foreach { i =>
      val srcs = fromEdges.getOrElse(i, Vector.empty) ++ fromReactions.getOrElse(i, Vector.empty)
      val clash = srcs.indices.exists(a =>
        (a + 1 until srcs.size).exists(b =>
          srcs(a).exists(x => srcs(b).exists(y => !exclusive(x, y)))
        )
      )
      if clash then
        errors += s"port ${pfqn(ports(i))} has ${srcs.size} sources; at most one is allowed"
    }

    // Enclaves: reactions only touch ports of their own enclave; connections between enclaves
    // are outside modes and have no zero-delay cycle.
    def enclOfPort(q: Int): Int = enclaveIds(owners(ports(q)))
    pres.foreach { p =>
      val e = enclaveIds(p.owner)
      (p.readPorts ++ p.writePorts).foreach { q =>
        if enclOfPort(q) != e then
          errors += s"${p.fqn}: port ${pfqn(ports(q))} is in another enclave; use a connection"
      }
    }
    val zeroDelay: Map[Int, Set[Int]] = edges
      .flatMap { e =>
        val (s, d) = (enclOfPort(e.src), enclOfPort(e.dst))
        if s != d then
          if e.chain.nonEmpty then
            errors += s"connection ${pfqn(ports(e.src))} -> ${pfqn(ports(e.dst))} " +
              "between enclaves cannot be inside a mode"
          // Links may form zero-delay cycles: federates start a tag provisionally (PTAG).
          Option.when(e.delay.isEmpty && !e.physical && e.link.isEmpty)(s -> d)
        else None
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
    if isFederation then
      val m = root.members
      root.children.foreach(c =>
        if c.federateSpec.isEmpty then errors += s"${c.path} in a federation must be a federate"
      )
      root.connections.foreach(c =>
        if c.link.isEmpty then
          errors += s"connection in federation ${root.path}: use `link` (codec and timing contract)"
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
      other.foreach((k, n) =>
        if n > 0 then
          errors += s"federation ${root.path} may contain only federates and links, not $k"
      )
    insts.zipWithIndex.foreach {
      case (inst, i) if i != 0 && inst.definition.isInstanceOf[Federation] =>
        errors += s"federation ${inst.path} must be the top-level reactor"
      case _ => ()
    }
    edges.foreach { e =>
      val (a, b) = (federateRoot(owners(ports(e.src))), federateRoot(owners(ports(e.dst))))
      val crosses = isFederation && a != b
      if e.link.isDefined && !crosses then
        errors += s"link ${pfqn(ports(e.src))} -> ${pfqn(ports(e.dst))} must connect two different federates"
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
    zeroDelay.keys.toVector.sorted.foreach { s =>
      if reaches(s, s) then
        errors += s"zero-delay cycle between enclaves through ${
            if s == 0 then root.path else pathOf(roots(s - 1))
          }; add `after`"
    }

    val errs = errors.result()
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
        m: Vector[Mode[?]],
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
    val dag = dagResult match
      case Right(d)   => d
      case Left(left) =>
        val leftR = pres.filter(p => left.contains(p.reaction))
        val order = leftR.map(p => (p.reaction: AnyRef) -> p.order).toMap
        val succR = contract(left.contains, allEdges)
        val cyc = findCycle(
          leftR.map(_.order).toSet,
          i => succR.getOrElse(pres(i).reaction, Set.empty).flatMap(order.get)
        )
        throw AssemblyError(
          Vector(s"causality loop: ${cyc.map(pres(_).fqn).mkString(" -> ")}")
        )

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

    // An allow is used when a connection of its statement gives the warning: the statement is the
    // owner's class and the connection's place among the owner's connections, so the instances
    // of one class (bank members) share it.
    val ws = warnings.result()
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
