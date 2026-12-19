package reactors

import scala.collection.mutable

/** Problems found while assembling a reactor program. */
final case class AssemblyError(errors: Vector[String])
    extends RuntimeException(errors.mkString("assembly failed:\n  ", "\n  ", ""))

/** A channel-level connection after pairing. */
final case class ChannelEdge(
    id: Int,
    src: Int,
    dst: Int,
    delay: Option[Duration],
    physical: Boolean,
    chain: List[Mode],
    connection: Connection
):
  def isDelayed: Boolean = delay.isDefined || physical

  /** A connection between federates (see [[Federation.link]]). */
  def link: Option[LinkSpec] = connection.link

  /** Receiver tag of a message sent at sender tag `t`. */
  def shift(t: Tag): Tag = delay.fold(t)(t.delay)

/** Facts about one reaction instance after assembly. */
final case class ReactionInfo(
    rid: Int,
    reaction: Reaction,
    level: Int,
    chain: List[Mode],
    triggerPorts: Vector[Int],
    readPorts: Set[Int],
    writePorts: Set[Int],
    triggerTimers: Vector[Int],
    triggerActions: Vector[Int],
    effectActions: Set[Int],
    triggerBuiltins: Vector[BuiltinKind],
    effectModes: Set[Mode],
    inferredDeadline: Option[Duration],
    triggerWatchdogs: Vector[Int] = Vector.empty,
    effectWatchdogs: Set[Int] = Set.empty
)

/** The frozen program: reactors, channels, connections, reactions sorted by level, and the
  * precedence graph. Build it with [[Assembly.of]]. Assembly seals all reactors.
  */
final class Assembly private (
    val main: Reactor,
    val reactors: Vector[Reactor],
    val ports: Vector[Port[?]],
    val timers: Vector[Timer],
    val actions: Vector[Action[?]],
    val watchdogs: Vector[Watchdog],
    val supervisors: Vector[Supervisor],
    val states: Vector[State[?]],
    val modes: Vector[Mode],
    val edges: Vector[ChannelEdge],
    val reactions: Vector[ReactionInfo],
    /** Every warning, also allowed ones (see [[AssemblyWarning.allowed]]). */
    val warnings: Vector[AssemblyWarning],
    val unusedAllows: Vector[UnusedAllow],
    portIds: Map[Port[?], Int],
    timerIds: Map[Timer, Int],
    actionIds: Map[Action[?], Int],
    watchdogIds: Map[Watchdog, Int],
    stateIds: Map[State[?], Int],
    reactorIds: Map[Reactor, Int],
    enclaveIds: Vector[Int],
    private[reactors] val dag: Dag[AnyRef],
    private[reactors] val contrib: Map[Reactor, Assembly.Contribution]
):
  def portId(p: Port[?]): Int = portIds(p)
  def timerId(t: Timer): Int = timerIds(t)
  def actionId(a: Action[?]): Int = actionIds(a)
  def watchdogId(w: Watchdog): Int = watchdogIds(w)
  def stateId(s: State[?]): Int = stateIds(s)
  def reactorId(r: Reactor): Int = reactorIds(r)
  def hasPort(p: Port[?]): Boolean = portIds.contains(p)
  private[reactors] def findPort(p: Port[?]): Option[Int] = portIds.get(p)
  private[reactors] def findTimer(t: Timer): Option[Int] = timerIds.get(t)
  private[reactors] def findAction(a: Action[?]): Option[Int] = actionIds.get(a)
  private[reactors] def findState(s: State[?]): Option[Int] = stateIds.get(s)
  private[reactors] def hasReactor(r: Reactor): Boolean = reactorIds.contains(r)
  private[reactors] def findWatchdog(w: Watchdog): Option[Int] = watchdogIds.get(w)

  /** Version of [[Reactor.structureLog]] that this assembly reflects. */
  @volatile private[reactors] var structureVersion: Long = 0L

  private lazy val edgeIds: Map[(Port[?], Port[?]), ChannelEdge] =
    edges.map(e => (ports(e.src), ports(e.dst)) -> e).toMap

  /** The edge from channel `src` to channel `dst`, if any. */
  private[reactors] def edgeBetween(src: Port[?], dst: Port[?]): Option[ChannelEdge] =
    edgeIds.get((src, dst))

  /** Enclave of a reactor: 0 is the main enclave, then enclave roots in instance order. */
  def enclaveOf(r: Reactor): Int = enclaveIds(reactorIds(r))
  val enclaveCount: Int = enclaveIds.maxOption.getOrElse(0) + 1

  /** Edges between enclaves: (source enclave, destination enclave, edge). */
  val crossEdges: Vector[(Int, Int, ChannelEdge)] = edges.flatMap { e =>
    val s = enclaveOf(ports(e.src).owner)
    val d = enclaveOf(ports(e.dst).owner)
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

  /** [[precedence]] plus the relaxed priority edges (two separate static reactions of one reactor
    * that may reorder, see [[Footprint]]): the full order of LF. Levels ignore the relaxed edges;
    * the causality-loop check does not.
    */
  lazy val priorityOrder: Vector[(Int, Int)] =
    val ids = reactions.map(ri => (ri.reaction: AnyRef) -> ri.rid).toMap
    val relaxed =
      contrib.valuesIterator.flatMap(_.relaxed).flatMap((a, b) => ids.get(a).zip(ids.get(b)))
    (precedence ++ relaxed).distinct.sorted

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

  /** Federate roots in instance order. */
  lazy val federates: Vector[Reactor] = federation.fold(Vector.empty)(_ =>
    reactors.filter(r => r.federateSpec.isDefined && r.parent.exists(_ eq main))
  )

  /** Federate of each enclave; -1 for the federation itself (enclave 0) or without federation. */
  lazy val federateOfEnclave: Vector[Int] =
    val m = Array.fill(enclaveCount)(-1)
    reactors.foreach { r =>
      def root(x: Reactor): Option[Reactor] =
        if x.parent.exists(_ eq main) && federation.isDefined then Some(x)
        else x.parent.flatMap(root)
      root(r).foreach(f => m(enclaveOf(r)) = federates.indexWhere(_ eq f))
    }
    m.toVector

  def federateOf(r: Reactor): Int = federateOfEnclave(enclaveOf(r))

  /** Connections between federates. */
  lazy val links: Vector[ChannelEdge] = edges.filter(_.link.isDefined)

  private def undelayedOut(p: Int): Vector[Int] = outEdges(p).filterNot(_.isDelayed).map(_.dst)

  /** Ports that one value written to `p` reaches in the same tag. */
  private def reach(p: Int): Set[Int] =
    val seen = mutable.Set(p)
    val stack = mutable.Stack(p)
    while stack.nonEmpty do
      undelayedOut(stack.pop()).foreach(q => if seen.add(q) then stack.push(q))
    seen.toSet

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
      val seen = mutable.Set(e.src)
      val stack = mutable.Stack(e.src)
      var fed = false
      while stack.nonEmpty do
        val q = stack.pop()
        inEdges.getOrElse(q, Vector.empty).foreach { s =>
          if edges.exists(x => x.src == s && x.dst == q && x.link.isDefined) then fed = true
          if seen.add(s) then stack.push(s)
        }
      val lvl = seen.toVector.flatMap(writers.getOrElse(_, Vector.empty)).maxOption.fold(0)(_ + 1)
      e.id -> Option.unless(fed)(lvl)
    }.toMap

  /** Modes that enclose a reactor instance, innermost first. */
  def chainOf(r: Reactor): List[Mode] = Assembly.reactorChain(r)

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

  /** Reactor ids of the children of each supervisor, in start order (declared, then added by
    * mutations); children that a mutation deleted are left out.
    */
  val supervisorChildren: Vector[Vector[Int]] =
    supervisors.map(_.supervised.flatMap(reactorIds.get))

  /** Supervisor id of each supervised child, by reactor id. */
  val supervisedBy: Map[Int, Int] =
    supervisorChildren.zipWithIndex.flatMap((cs, i) => cs.map(_ -> i)).toMap

  /** Nearest supervisor that covers each reactor: (supervisor id, reactor id of its supervised
    * child that contains the reactor).
    */
  val cover: Vector[Option[(Int, Int)]] = reactors.map { r =>
    // Within the reactor's enclave: an enclave root ends the walk.
    Iterator
      .iterate(Option(r))(x => x.filterNot(y => y.isEnclave && (y ne main)).flatMap(_.parent))
      .takeWhile(_.isDefined)
      .flatten
      .map(reactorId)
      .collectFirst { case id if supervisedBy.contains(id) => (supervisedBy(id), id) }
  }

  /** Reactor ids of the subtree of each reactor, itself included. */
  val subtree: Vector[Set[Int]] =
    val b = Array.fill(reactors.size)(Set.empty[Int])
    reactors.foreach { r =>
      val id = reactorId(r)
      Iterator
        .iterate(Option(r))(_.flatMap(_.parent))
        .takeWhile(_.isDefined)
        .flatten
        .foreach(a => b(reactorId(a)) += id)
    }
    b.toVector

  /** Supervisor id watching each watchdog id. */
  val watchedBy: Map[Int, Int] =
    supervisors.zipWithIndex
      .flatMap((s, i) => s.strategy.watched.flatMap(findWatchdog).map(_ -> i))
      .toMap

  val portChains: Vector[List[Mode]] = ports.map(p => Assembly.reactorChain(p.owner))
  val timerChains: Vector[List[Mode]] = timers.map(Assembly.elementChain)
  val actionChains: Vector[List[Mode]] = actions.map(Assembly.elementChain)
  val watchdogChains: Vector[List[Mode]] = watchdogs.map(Assembly.elementChain)
  val stateChains: Vector[List[Mode]] = states.map(Assembly.elementChain)

object Assembly:

  def reactorChain(r: Reactor): List[Mode] =
    r.parentMode.toList ++ r.parent.fold(List.empty[Mode])(reactorChain)

  def elementChain(e: Element): List[Mode] = e.mode.toList ++ reactorChain(e.owner)

  /** Nodes (reactions weigh 1, ports 0) and edges that one reactor adds to the precedence DAG.
    * `relaxed`: priority edges left out because the two reactions may reorder (see [[Footprint]]);
    * they still count for causality loops, as in lfc.
    */
  final case class Contribution(
      nodes: Map[AnyRef, Int],
      edges: Set[(AnyRef, AnyRef)],
      relaxed: Set[(AnyRef, AnyRef)] = Set.empty
  )

  /** Last mutation (by priority) of the nearest ancestor of `r` that has mutations. */
  private def nearestMutation(r: Reactor): Option[Reaction] =
    r.parent.flatMap { p =>
      p.decls
        .collect { case Decl.ReactionDecl(x) if x.isMutation => x }
        .maxByOption(_.index)
        .orElse(nearestMutation(p))
    }

  /** Channel pairs of a connection, as assembly pairs them (no checks). */
  private[reactors] def pairs(c: Connection): Vector[(Port[?], Port[?])] =
    val l = c.left.flatMap(_.channels)
    val r = c.right.flatMap(_.channels)
    if c.iterated then
      if l.isEmpty then Vector.empty else r.indices.map(i => l(i % l.size) -> r(i)).toVector
    else l.zip(r)

  /** The part of the precedence DAG that `r` declares: its ports and reactions, edges from the
    * ports a reaction depends on and to the ports it writes, undelayed connections, priority within
    * the reactor (mutations first, unless in different modes), and an edge from the nearest
    * ancestor mutation to each reaction (thesis Algorithm 9, L7).
    */
  private[reactors] def contribution(r: Reactor): Contribution =
    val reactions = r.decls.collect { case Decl.ReactionDecl(x) => x }
    val ports = r.decls.flatMap {
      case Decl.PortDecl(p) => p.channels
      case _                => Vector.empty
    }
    val nodes: Map[AnyRef, Int] = ports.map(p => (p: AnyRef) -> 0).toMap ++
      reactions.map(x => (x: AnyRef) -> 1)
    val e = Set.newBuilder[(AnyRef, AnyRef)]
    reactions.foreach { x =>
      x.triggers.foreach {
        case ps: PortSet[?] => ps.channels.foreach(p => e += (p -> x))
        case _              => ()
      }
      x.sources.foreach { case ps: PortSet[?] => ps.channels.foreach(p => e += (p -> x)) }
      x.effects.foreach {
        case ps: PortSet[?] => ps.channels.foreach(p => e += (x -> p))
        case _              => ()
      }
    }
    r.decls.foreach {
      case Decl.ConnectionDecl(c) if c.delay.isEmpty && !c.physical =>
        pairs(c).foreach((a, b) => e += (a -> b))
      case _ => ()
    }
    val g = reactions.sortBy(x => (if x.isMutation then 0 else 1, x.index))
    def differentModes(a: Reaction, b: Reaction): Boolean = (a.mode, b.mode) match
      case (Some(x), Some(y)) => x ne y
      case _                  => false
    // Reactions of one reactor run in declaration order, unless their footprints are separate
    // (then the order is not observable and they may share a level). A left-out edge still
    // counts for causality loops.
    val relaxed = Set.newBuilder[(AnyRef, AnyRef)]
    for
      i <- g.indices
      j <- (i + 1) until g.size
      if !differentModes(g(i), g(j))
    do
      if Footprint.mayReorder(g(i), g(j)) then relaxed += (g(i) -> g(j))
      else e += (g(i) -> g(j))
    nearestMutation(r).foreach(m => reactions.foreach(x => e += (m -> x)))
    Contribution(nodes, e.result(), relaxed.result())

  /** The engine runs a level in parallel: no two reactions of one level may interfere (see
    * [[Footprint]]), except reactions of different modes of one reactor (never active together). A
    * violation is a bug of the level assignment.
    */
  private def proveLevelsSeparate(infos: Vector[ReactionInfo]): Unit =
    def exclusive(a: ReactionInfo, b: ReactionInfo): Boolean =
      a.chain.exists(ma => b.chain.exists(mb => (ma.owner eq mb.owner) && (ma ne mb)))
    infos.groupBy(_.level).valuesIterator.foreach { rs =>
      val fps = rs.map(ri => ri -> Footprint.of(ri.reaction))
      val writers = mutable.HashMap.empty[AnyRef, List[ReactionInfo]]
      fps.foreach((ri, f) => f.writes.foreach(w => writers(w) = ri :: writers.getOrElse(w, Nil)))
      fps.foreach { (ri, f) =>
        (f.reads ++ f.writes).foreach { x =>
          writers.getOrElse(x, Nil).find(o => (o ne ri) && !exclusive(o, ri)).foreach { o =>
            throw AssemblyError(
              Vector(
                s"internal: ${o.reaction} and ${ri.reaction} share level ${ri.level} but both use $x"
              )
            )
          }
        }
      }
    }

  /** Reaction-to-reaction edges: from each reaction, the reactions reachable through ports only.
    * `keep` restricts the nodes walked.
    */
  private[reactors] def contract(
      keep: AnyRef => Boolean,
      edges: Vector[(AnyRef, AnyRef)]
  ): Map[AnyRef, Set[AnyRef]] =
    val succ = edges.filter((a, b) => keep(a) && keep(b)).groupMap(_._1)(_._2)
    def isReaction(n: AnyRef): Boolean = n.isInstanceOf[Reaction]
    succ.keys
      .filter(isReaction)
      .map { r =>
        val out = Set.newBuilder[AnyRef]
        val seen = mutable.Set.empty[AnyRef]
        val stack = mutable.Stack.from(succ(r))
        while stack.nonEmpty do
          val n = stack.pop()
          if seen.add(n) then
            if isReaction(n) then out += n
            else succ.getOrElse(n, Vector.empty).foreach(stack.push)
        r -> out.result()
      }
      .toMap

  /** lfc `addDownstreamReactions`: no data edge joins two reactions of one reactor in different
    * modes of it (mutually exclusive). Ports are shared nodes, so for a reader with such a writer
    * each edge `port -> reader` is replaced by edges from the reactions that reach the port through
    * ports only, except the exclusive ones. Returns (edges to remove, edges to add).
    */
  private[reactors] def exclusiveModeEdges(
      edges: Iterable[(AnyRef, AnyRef)]
  ): (Set[(AnyRef, AnyRef)], Set[(AnyRef, AnyRef)]) =
    def exclusive(a: Reaction, b: Reaction): Boolean =
      (a.owner eq b.owner) && a.mode.isDefined && b.mode.isDefined && !a.mode.contains(b.mode.get)
    val pred = edges.groupMap(_._2)(_._1)
    // Reactions that reach `p` through ports only.
    def writers(p: AnyRef): Set[Reaction] =
      val out = Set.newBuilder[Reaction]
      val seen = mutable.Set(p)
      val stack = mutable.Stack(p)
      while stack.nonEmpty do
        pred.getOrElse(stack.pop(), Nil).foreach {
          case r: Reaction => out += r
          case q           => if seen.add(q) then stack.push(q)
        }
      out.result()
    val remove = Set.newBuilder[(AnyRef, AnyRef)]
    val add = Set.newBuilder[(AnyRef, AnyRef)]
    pred.foreach {
      case (x: Reaction, ps) if x.mode.isDefined =>
        val ins = ps.filterNot(_.isInstanceOf[Reaction]).map(p => p -> writers(p))
        if ins.exists(_._2.exists(exclusive(_, x))) then
          ins.foreach { (p, ws) =>
            remove += (p -> x)
            ws.filterNot(exclusive(_, x)).foreach(w => add += (w -> x))
          }
      case _ => ()
    }
    (remove.result(), add.result())

  /** Inferred deadline of each reaction: the minimum of its own and all downstream deadlines. */
  private def inferDeadlines(dag: Dag[AnyRef]): Map[AnyRef, Option[Duration]] =
    val memo = mutable.Map.empty[AnyRef, Option[Duration]]
    def own(n: AnyRef): Option[Duration] = n match
      case x: Reaction => x.deadline.map(_.delay)
      case _           => None
    dag.nodes.foreach { root =>
      // Iterative post-order: chains of dynamically created reactors can be long.
      val stack = mutable.Stack((root, false))
      while stack.nonEmpty do
        val (n, expanded) = stack.pop()
        if !memo.contains(n) then
          val next = dag.succ.getOrElse(n, Set.empty)
          if expanded then memo(n) = (own(n).toList ++ next.flatMap(memo(_))).minOption
          else
            stack.push((n, true))
            next.foreach(m => if !memo.contains(m) then stack.push((m, false)))
    }
    memo.toMap

  /** Builds and checks the program rooted at `main`. Throws [[AssemblyError]]. A warning fails it
    * unless its connection allows the kind; an allow that suppresses nothing fails it too.
    */
  def of(main: Reactor): Assembly = checked(lenient(main))

  /** As [[of]], but warnings and unused allows do not fail: they are in the result, for tools and
    * for tests of a warning itself.
    */
  def lenient(main: Reactor): Assembly =
    main.structureLog.synchronized {
      val a = build(main, None)
      a.structureVersion = main.structureLog.version
      a
    }

  private def checked(a: Assembly): Assembly =
    if a.problems.nonEmpty then throw AssemblyError(a.problems)
    a

  /** Assembles `main` again after mutations changed the declarations of `touched` reactors. Levels
    * are recomputed only downstream of the change ([[Dag.update]]).
    */
  private[reactors] def reassemble(old: Assembly, touched: Set[Reactor]): Assembly =
    val n = checked(build(old.main, Some(old -> touched)))
    // Frames name links by edge id: the federation's own connections come first, so a mutation
    // inside a federate does not renumber them.
    def ids(a: Assembly) = a.links.map(e => (e.id, a.ports(e.src), a.ports(e.dst)))
    if ids(n) != ids(old) then
      throw AssemblyError(Vector("a mutation changed the federation's links"))
    n

  private def build(main: Reactor, prev: Option[(Assembly, Set[Reactor])]): Assembly =
    if main.parent.isDefined then throw AssemblyError(Vector(s"$main is not a top-level reactor"))
    val errors = Vector.newBuilder[String]
    val warnings = Vector.newBuilder[AssemblyWarning]

    val reactors = Vector.newBuilder[Reactor]
    def walk(r: Reactor): Unit =
      reactors += r
      r.decls.foreach {
        case Decl.ChildDecl(_, _, ms, _) => ms.foreach(walk)
        case _                           => ()
      }
    walk(main)
    val rs = reactors.result()
    rs.foreach(_.seal())
    val reactorIds = rs.zipWithIndex.toMap

    // Enclaves: an enclave root and its descendants, up to nested enclave roots.
    val roots = rs.filter(r => r.isEnclave && (r ne main))
    val enclaveIds = rs.map { r =>
      def find(x: Reactor): Int =
        if x.isEnclave && (x ne main) then roots.indexWhere(_ eq x) + 1
        else x.parent.fold(0)(find)
      find(r)
    }
    roots.foreach { r =>
      if reactorChain(r).nonEmpty then errors += s"enclave $r cannot be inside a mode"
    }

    def collect[A](f: PartialFunction[Decl, Vector[A]]): Vector[A] =
      rs.flatMap(_.decls.flatMap(d => f.lift(d).getOrElse(Vector.empty)))
    val ports: Vector[Port[?]] = collect { case Decl.PortDecl(p) =>
      p.channels.map(c => c: Port[?])
    }
    val timers = collect { case Decl.TimerDecl(t) => Vector(t) }
    val actions = collect {
      case Decl.ActionDecl(a)     => Vector(a)
      case Decl.SupervisorDecl(s) => Vector(s.faults)
    }
    val watchdogs = collect { case Decl.WatchdogDecl(w) => Vector(w) }
    val supervisors = collect { case Decl.SupervisorDecl(s) => Vector(s) }
    val states = collect { case Decl.StateDecl(s) => Vector(s) }
    val modes = collect { case Decl.ModeDecl(m) => Vector(m) }
    val connections = collect { case Decl.ConnectionDecl(c) => Vector(c) }
    val reactionList = collect { case Decl.ReactionDecl(r) => Vector(r) }
    val portIds = ports.zipWithIndex.toMap
    val timerIds = timers.zipWithIndex.toMap
    val actionIds = actions.zipWithIndex.toMap
    val watchdogIds = watchdogs.zipWithIndex.toMap
    val stateIds = states.zipWithIndex.toMap

    // Modes: exactly one initial mode per modal reactor.
    rs.foreach { r =>
      val ms = modes.filter(_.owner eq r)
      if ms.nonEmpty && ms.count(_.initial) != 1 then
        errors += s"$r must have exactly one initial mode, has ${ms.count(_.initial)}"
    }

    def known(p: Port[?]): Boolean =
      if portIds.contains(p) then true
      else
        errors += s"port $p is not part of this program"
        false

    // Connections, paired channel by channel.
    val edgeBuf = Vector.newBuilder[ChannelEdge]
    var edgeId = 0
    connections.foreach { c =>
      val l = c.left.flatMap(_.channels)
      val r = c.right.flatMap(_.channels)
      val pairs =
        if c.iterated then
          // As lfc (`ReactorInstance.connectPortInstances`): warn, repeat the left side, the last
          // repetition may be partial.
          if l.isEmpty || r.size % l.size != 0 then
            warnings += AssemblyWarning(
              Warning.WidthNotMultiple,
              s"connection in ${c.owner}: right width ${r.size} is not a multiple of left width ${l.size}",
              c
            )
          if l.isEmpty then Vector.empty
          else r.indices.map(i => l(i % l.size) -> r(i)).toVector
        else
          if l.size != r.size then
            warnings += AssemblyWarning(
              Warning.WidthMismatch,
              s"connection in ${c.owner}: left width ${l.size} != right width ${r.size}",
              c
            )
          l.zip(r)
      pairs.foreach { (s, d) =>
        val srcOk = ((s.owner eq c.owner) && s.isInput) ||
          (s.owner.parent.exists(_ eq c.owner) && !s.isInput)
        val dstOk = ((d.owner eq c.owner) && !d.isInput) ||
          (d.owner.parent.exists(_ eq c.owner) && d.isInput)
        if !srcOk then errors += s"connection in ${c.owner}: $s cannot be a source here"
        if !dstOk then errors += s"connection in ${c.owner}: $d cannot be a destination here"
        if srcOk && dstOk && known(s) && known(d) then
          edgeBuf += ChannelEdge(
            edgeId,
            portIds(s),
            portIds(d),
            c.delay,
            c.physical,
            c.mode.toList ++ reactorChain(c.owner),
            c
          )
          edgeId += 1
      }
    }
    val edges = edgeBuf.result()

    // Reaction references.
    def readable(r: Reaction, p: Port[?]): Boolean =
      ((p.owner eq r.owner) && p.isInput) || (p.owner.parent.exists(_ eq r.owner) && !p.isInput)
    def writable(r: Reaction, p: Port[?]): Boolean =
      ((p.owner eq r.owner) && !p.isInput) || (p.owner.parent.exists(_ eq r.owner) && p.isInput)
    def own(r: Reaction, e: Element, what: String): Boolean =
      if e.owner eq r.owner then true
      else
        errors += s"$r: $what ${e.fqn} does not belong to ${r.owner}"
        false

    // A watchdog handler may only schedule actions of its own reactor.
    watchdogs.foreach { w =>
      w.effects.foreach {
        case a: Action[?] if a.owner eq w.owner => ()
        case e => errors += s"watchdog $w: effect $e is not an action of ${w.owner}"
      }
    }

    // Supervisors: direct children, each supervised once, in the owner's enclave.
    def inside(r: Reactor, top: Reactor): Boolean =
      (r eq top) || r.parent.exists(inside(_, top))
    val supervisedOnce = mutable.Map.empty[Reactor, Supervisor]
    supervisors.foreach { s =>
      if s.children.isEmpty then errors += s"supervisor $s has no children"
      // A deleted child is no longer supervised.
      val alive = s.supervised.filter(reactorIds.contains)
      alive.foreach { c =>
        if !c.parent.exists(_ eq s.owner) then
          errors += s"supervisor $s: $c is not a child of ${s.owner}"
        else if enclaveIds(reactorIds(c)) != enclaveIds(reactorIds(s.owner)) then
          errors += s"supervisor $s: $c is an enclave; supervise inside the enclave"
        else if rs.exists(x => x.isEnclave && (x ne c) && inside(x, c)) then
          errors += s"supervisor $s: $c contains an enclave; supervise inside the enclave"
        supervisedOnce.get(c) match
          case Some(o) => errors += s"$c has two supervisors: $o and $s"
          case None    => supervisedOnce(c) = s
      }
      s.strategy.watched.filter(watchdogIds.contains).foreach { w =>
        if !alive.exists(inside(w.owner, _)) then
          errors += s"supervisor $s watches $w, which is not in a supervised child"
      }
      val directives = s.strategy.default +: s.strategy.rules.map(_._2)
      directives.foreach {
        case Directive.Switch(t) if t.mode.owner ne s.owner =>
          errors += s"supervisor $s switches to ${t.mode}, which is not a mode of ${s.owner}"
        case _ => ()
      }
      if s.strategy.maxRestarts < 0 then errors += s"supervisor $s: maxRestarts is negative"
    }

    final case class Pre(
        reaction: Reaction,
        order: Int,
        chain: List[Mode],
        trigPorts: Vector[Int],
        readPorts: Set[Int],
        depPorts: Set[Int],
        writePorts: Set[Int],
        trigTimers: Vector[Int],
        trigActions: Vector[Int],
        effActions: Set[Int],
        builtins: Vector[BuiltinKind],
        effModes: Set[Mode],
        trigWatchdogs: Vector[Int],
        effWatchdogs: Set[Int]
    )
    val pres = reactionList.zipWithIndex.map { (r, order) =>
      val tp = Vector.newBuilder[Int]
      val rp = Set.newBuilder[Int]
      val dp = Set.newBuilder[Int]
      val wp = Set.newBuilder[Int]
      val tt = Vector.newBuilder[Int]
      val ta = Vector.newBuilder[Int]
      val ea = Set.newBuilder[Int]
      val bi = Vector.newBuilder[BuiltinKind]
      val em = Set.newBuilder[Mode]
      val tw = Vector.newBuilder[Int]
      val ew = Set.newBuilder[Int]
      r.triggers.foreach {
        case ps: PortSet[?] =>
          ps.channels.foreach { p =>
            if !readable(r, p) then errors += s"$r: port $p cannot trigger this reaction"
            else if known(p) then
              tp += portIds(p)
              rp += portIds(p)
              dp += portIds(p)
          }
        case t: Timer =>
          if own(r, t, "timer") then tt += timerIds(t)
        case a: Action[?] =>
          if own(r, a, "action") then ta += actionIds(a)
        case w: Watchdog =>
          if own(r, w, "watchdog") then tw += watchdogIds(w)
        case b: Builtin =>
          if b.owner ne r.owner then errors += s"$r: $b does not belong to ${r.owner}"
          else bi += b.kind
      }
      r.sources.foreach { case ps: PortSet[?] =>
        ps.channels.foreach { p =>
          if !readable(r, p) then errors += s"$r: port $p cannot be a source of this reaction"
          else if known(p) then
            rp += portIds(p)
            dp += portIds(p)
        }
      }
      r.effects.foreach {
        case ps: PortSet[?] =>
          ps.channels.foreach { p =>
            if !writable(r, p) then errors += s"$r: port $p cannot be an effect of this reaction"
            else if known(p) then
              wp += portIds(p)
              rp += portIds(p)
          }
        case a: Action[?] =>
          if own(r, a, "action") then ea += actionIds(a)
        case w: Watchdog =>
          if own(r, w, "watchdog") then ew += watchdogIds(w)
        case ModeTransition(m, _) =>
          if own(r, m, "mode") then em += m
      }
      Pre(
        r,
        order,
        r.mode.toList ++ reactorChain(r.owner),
        tp.result().distinct,
        rp.result(),
        dp.result(),
        wp.result(),
        tt.result().distinct,
        ta.result().distinct,
        ea.result(),
        bi.result().distinct,
        em.result(),
        tw.result().distinct,
        ew.result()
      )
    }

    // One source per destination channel: a connection or the reactions of one reactor. Sources in
    // different modes of one reactor exclude each other (LFValidator: one per mode).
    def exclusive(a: List[Mode], b: List[Mode]): Boolean =
      a.exists(m => b.exists(n => (m.owner eq n.owner) && (m ne n)))
    val sourceChains = mutable.Map.empty[Int, Vector[Vector[List[Mode]]]].withDefaultValue(Vector())
    edges.foreach(e => sourceChains(e.dst) :+= Vector(e.chain))
    pres
      .flatMap(p => p.writePorts.map(w => (w, p.reaction.owner, p.chain)))
      .groupBy((w, o, _) => (w, o))
      .toVector
      .sortBy((k, _) => (k._1, reactorIds(k._2)))
      .foreach { case ((w, _), ws) => sourceChains(w) :+= ws.map(_._3) }
    ports.indices.foreach { i =>
      val srcs = sourceChains(i)
      val clash = srcs.indices.exists(a =>
        (a + 1 until srcs.size).exists(b =>
          srcs(a).exists(x => srcs(b).exists(y => !exclusive(x, y)))
        )
      )
      if clash then errors += s"port ${ports(i)} has ${srcs.size} sources; at most one is allowed"
    }

    // Enclaves: reactions only touch ports of their own enclave; connections between enclaves
    // are outside modes and have no zero-delay cycle.
    def encl(r: Reactor): Int = enclaveIds(reactorIds(r))
    pres.foreach { p =>
      val e = encl(p.reaction.owner)
      (p.readPorts ++ p.writePorts).foreach { q =>
        if encl(ports(q).owner) != e then
          errors += s"${p.reaction}: port ${ports(q)} is in another enclave; use a connection"
      }
    }
    val zeroDelay = mutable.Map.empty[Int, Set[Int]].withDefaultValue(Set.empty)
    edges.foreach { e =>
      val (s, d) = (encl(ports(e.src).owner), encl(ports(e.dst).owner))
      if s != d then
        if e.chain.nonEmpty then
          errors += s"connection ${ports(e.src)} -> ${ports(e.dst)} " +
            "between enclaves cannot be inside a mode"
        // Links may form zero-delay cycles: federates start a tag provisionally (PTAG).
        if e.delay.isEmpty && !e.physical && e.link.isEmpty then zeroDelay(s) += d
    }

    // Federation: only federates and links at the top; links exactly between federates.
    def federateRoot(r: Reactor): Option[Reactor] =
      if r.parent.exists(_ eq main) then Some(r) else r.parent.flatMap(federateRoot)
    val isFederation = main match
      case _: Federation => true
      case _             => false
    if isFederation then
      main.decls.foreach {
        case Decl.ChildDecl(_, _, ms, _) =>
          ms.foreach(m =>
            if m.federateSpec.isEmpty then errors += s"$m in a federation must be a federate"
          )
        case Decl.ConnectionDecl(c) if c.link.isDefined => ()
        case Decl.ConnectionDecl(_)                     =>
          errors += s"connection in federation $main: use `link` (codec and timing contract)"
        case Decl.ParamDecl(_, _, _, _) | Decl.PreambleDecl(_) => ()
        case d => errors += s"federation $main may contain only federates and links, not $d"
      }
    rs.foreach {
      case f: Federation if f ne main => errors += s"federation $f must be the top-level reactor"
      case _                          => ()
    }
    edges.foreach { e =>
      val (a, b) = (federateRoot(ports(e.src).owner), federateRoot(ports(e.dst).owner))
      val crosses = isFederation && a != b
      if e.link.isDefined && !crosses then
        errors += s"link ${ports(e.src)} -> ${ports(e.dst)} must connect two different federates"
    }
    def reaches(from: Int, to: Int): Boolean =
      val seen = mutable.Set(from)
      val stack = mutable.Stack(from)
      var found = false
      while stack.nonEmpty && !found do
        zeroDelay(stack.pop()).foreach { n =>
          if n == to then found = true
          if seen.add(n) then stack.push(n)
        }
      found
    zeroDelay.keys.toVector.sorted.foreach { s =>
      if reaches(s, s) then
        errors += s"zero-delay cycle between enclaves through ${
            if s == 0 then main else roots(s - 1)
          }; add `after`"
    }

    // `par` groups: the compiler proved them separate (separation checking); this catches code
    // compiled without it.
    reactionList.filter(_.parGroup.isDefined).groupBy(r => (r.owner, r.parGroup)).values.foreach {
      rs =>
        for
          i <- rs.indices
          j <- (i + 1) until rs.size
        do
          val o = Footprint.of(rs(i)).overlap(Footprint.of(rs(j)))
          if o.nonEmpty then
            errors += s"par: ${rs(i)} and ${rs(j)} are not separate (both use ${o.mkString(", ")}); " +
              "compile with separationChecking"
    }

    val errs = errors.result()
    if errs.nonEmpty then throw AssemblyError(errs)

    // Precedence graph: reactions (weight 1) and ports (weight 0) in one DAG. Each reactor
    // contributes its own nodes and edges, so a mutation only recomputes the touched reactors.
    val contrib: Map[Reactor, Contribution] = rs.map { r =>
      r -> prev
        .filterNot((_, touched) => touched.contains(r))
        .flatMap(_._1.contrib.get(r))
        .getOrElse(contribution(r))
    }.toMap
    lazy val baseEdges = contrib.valuesIterator.flatMap(_.edges).toVector
    def exclusiveEdges(m: Vector[Mode], es: => Vector[(AnyRef, AnyRef)]) =
      if m.isEmpty then (Set.empty, Set.empty) else exclusiveModeEdges(es)
    val (exclRemove, exclAdd) = exclusiveEdges(modes, baseEdges)
    lazy val allEdges =
      if exclRemove.isEmpty then baseEdges
      else baseEdges.filterNot(exclRemove.contains) ++ exclAdd
    // Contributions do not hold the replaced edges: rebuild when either assembly has any.
    val incremental = prev.filter { (old, _) =>
      exclRemove.isEmpty &&
      exclusiveEdges(old.modes, old.contrib.valuesIterator.flatMap(_.edges).toVector)._1.isEmpty
    }
    val dagResult = incremental match
      case None =>
        Dag.build(contrib.valuesIterator.flatMap(_.nodes).toMap, allEdges)
      case Some((old, _)) =>
        val gone = old.reactors.filterNot(reactorIds.contains)
        val changed = rs.filter(r => !old.contrib.get(r).exists(_ eq contrib(r)))
        val delta = DagDelta[AnyRef](
          removeNodes = gone.flatMap(old.contrib(_).nodes.keys).toSet,
          addNodes = changed.filterNot(old.contrib.contains).flatMap(contrib(_).nodes).toMap,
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
      throw AssemblyError(Vector(s"causality loop: ${cyc.map(pres(_).reaction).mkString(" -> ")}"))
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
    val rid = Array.fill(n)(0)
    sorted.zipWithIndex.foreach((orig, k) => rid(orig) = k)
    val infos = sorted.map { i =>
      val p = pres(i)
      ReactionInfo(
        rid(i),
        p.reaction,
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

    proveLevelsSeparate(infos)

    // An allow is used when a connection of its statement gives the warning: the statement is the
    // owner's class and the connection's place among the owner's connections, so the instances
    // of one class (bank members) share it.
    val ws = warnings.result()
    def site(c: Connection): (Class[?], String, Int) =
      val own = c.owner.decls.collect { case Decl.ConnectionDecl(x) => x }
      (c.owner.getClass, c.owner.className, own.indexWhere(_ eq c))
    val used = ws.filter(_.allowed).map(w => (site(w.connection), w.kind)).toSet
    val allowing = connections.filter(_.allow.nonEmpty)
    val bySite = allowing.groupBy(site)
    val unused = allowing.flatMap { c =>
      val s = site(c)
      c.allow.toVector
        .sortBy(_.ordinal)
        .filterNot(k => used((s, k)))
        .filter(_ => bySite(s).headOption.exists(_ eq c))
        .map(UnusedAllow(_, c))
    }

    Assembly(
      main,
      rs,
      ports,
      timers,
      actions,
      watchdogs,
      supervisors,
      states,
      modes,
      edges,
      infos,
      ws,
      unused,
      portIds,
      timerIds,
      actionIds,
      watchdogIds,
      stateIds,
      reactorIds,
      enclaveIds,
      dag,
      contrib
    )

  /** Every node left after Kahn has a left predecessor, so walking backwards finds a cycle. */
  private def findCycle(nodes: Set[Int], succ: Int => Set[Int]): Vector[Int] =
    def pred(j: Int): Int = nodes.filter(i => succ(i).contains(j)).min
    val seen = mutable.LinkedHashMap.empty[Int, Int]
    var cur = nodes.min
    while !seen.contains(cur) do
      seen(cur) = seen.size
      cur = pred(cur)
    val back = seen.keys.toVector.drop(seen(cur))
    (back :+ cur).reverse
