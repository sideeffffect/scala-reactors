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
    val states: Vector[State[?]],
    val modes: Vector[Mode],
    val edges: Vector[ChannelEdge],
    val reactions: Vector[ReactionInfo],
    val precedence: Vector[(Int, Int)],
    val warnings: Vector[String],
    portIds: Map[Port[?], Int],
    timerIds: Map[Timer, Int],
    actionIds: Map[Action[?], Int],
    watchdogIds: Map[Watchdog, Int],
    stateIds: Map[State[?], Int],
    reactorIds: Map[Reactor, Int],
    enclaveIds: Vector[Int]
):
  def portId(p: Port[?]): Int = portIds(p)
  def timerId(t: Timer): Int = timerIds(t)
  def actionId(a: Action[?]): Int = actionIds(a)
  def watchdogId(w: Watchdog): Int = watchdogIds(w)
  def stateId(s: State[?]): Int = stateIds(s)
  def reactorId(r: Reactor): Int = reactorIds(r)
  def hasPort(p: Port[?]): Boolean = portIds.contains(p)

  /** Enclave of a reactor: 0 is the main enclave, then enclave roots in instance order. */
  def enclaveOf(r: Reactor): Int = enclaveIds(reactorIds(r))
  val enclaveCount: Int = enclaveIds.maxOption.getOrElse(0) + 1

  /** Edges between enclaves: (source enclave, destination enclave, edge). */
  val crossEdges: Vector[(Int, Int, ChannelEdge)] = edges.flatMap { e =>
    val s = enclaveOf(ports(e.src).owner)
    val d = enclaveOf(ports(e.dst).owner)
    Option.when(s != d)((s, d, e))
  }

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

  val portChains: Vector[List[Mode]] = ports.map(p => Assembly.reactorChain(p.owner))
  val timerChains: Vector[List[Mode]] = timers.map(Assembly.elementChain)
  val actionChains: Vector[List[Mode]] = actions.map(Assembly.elementChain)
  val watchdogChains: Vector[List[Mode]] = watchdogs.map(Assembly.elementChain)
  val stateChains: Vector[List[Mode]] = states.map(Assembly.elementChain)

object Assembly:

  def reactorChain(r: Reactor): List[Mode] =
    r.parentMode.toList ++ r.parent.fold(List.empty[Mode])(reactorChain)

  def elementChain(e: Element): List[Mode] = e.mode.toList ++ reactorChain(e.owner)

  /** Builds and checks the program rooted at `main`. Throws [[AssemblyError]]. */
  def of(main: Reactor): Assembly =
    if main.parent.isDefined then throw AssemblyError(Vector(s"$main is not a top-level reactor"))
    val errors = Vector.newBuilder[String]
    val warnings = Vector.newBuilder[String]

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
    val actions = collect { case Decl.ActionDecl(a) => Vector(a) }
    val watchdogs = collect { case Decl.WatchdogDecl(w) => Vector(w) }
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
          if l.isEmpty || r.size % l.size != 0 then
            errors += s"connection in ${c.owner}: right width ${r.size} is not a multiple of left width ${l.size}"
            Vector.empty
          else r.indices.map(i => l(i % l.size) -> r(i)).toVector
        else
          if l.size != r.size then
            warnings += s"connection in ${c.owner}: left width ${l.size} != right width ${r.size}"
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

    // One source per destination channel.
    val inCount = mutable.Map.empty[Int, Int].withDefaultValue(0)
    edges.foreach(e => inCount(e.dst) += 1)
    val writerReactors = mutable.Map.empty[Int, Set[Reactor]].withDefaultValue(Set.empty)
    pres.foreach(p => p.writePorts.foreach(w => writerReactors(w) += p.reaction.owner))
    ports.indices.foreach { i =>
      val sources = inCount(i) + writerReactors(i).size
      if sources > 1 then errors += s"port ${ports(i)} has $sources sources; at most one is allowed"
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

    val errs = errors.result()
    if errs.nonEmpty then throw AssemblyError(errs)

    // Precedence graph.
    val n = pres.size
    val succ = Array.fill(n)(mutable.LinkedHashSet.empty[Int])
    def differentModes(a: Pre, b: Pre): Boolean =
      (a.reaction.mode, b.reaction.mode) match
        case (Some(x), Some(y)) => x ne y
        case _                  => false
    pres.groupBy(_.reaction.owner).values.foreach { group =>
      val g = group.sortBy(_.reaction.index)
      for
        i <- g.indices
        j <- (i + 1) until g.size
        if !differentModes(g(i), g(j))
      do succ(g(i).order) += g(j).order
    }
    val directOut: Vector[Vector[Int]] =
      val b = Vector.fill(ports.size)(Vector.newBuilder[Int])
      edges.filterNot(_.isDelayed).foreach(e => b(e.src) += e.dst)
      b.map(_.result())
    def reach(p: Int): Set[Int] =
      val seen = mutable.Set(p)
      val stack = mutable.Stack(p)
      while stack.nonEmpty do directOut(stack.pop()).foreach(q => if seen.add(q) then stack.push(q))
      seen.toSet
    val readersOf: Vector[Vector[Int]] =
      val b = Vector.fill(ports.size)(Vector.newBuilder[Int])
      pres.foreach(p => p.depPorts.foreach(q => b(q) += p.order))
      b.map(_.result().distinct)
    pres.foreach { p =>
      p.writePorts.foreach { w =>
        // Reading a port it writes itself is no dependency; reaching itself through a
        // connection is a causality loop.
        reach(w).foreach(q =>
          readersOf(q).foreach(r => if r != p.order || q != w then succ(p.order) += r)
        )
      }
    }

    // Kahn's algorithm: level = longest path from a root.
    val indeg = Array.fill(n)(0)
    succ.foreach(_.foreach(j => indeg(j) += 1))
    val level = Array.fill(n)(0)
    val queue = mutable.Queue.from((0 until n).filter(indeg(_) == 0))
    val topo = Vector.newBuilder[Int]
    while queue.nonEmpty do
      val i = queue.dequeue()
      topo += i
      succ(i).foreach { j =>
        level(j) = math.max(level(j), level(i) + 1)
        indeg(j) -= 1
        if indeg(j) == 0 then queue.enqueue(j)
      }
    val order = topo.result()
    if order.size < n then
      val left = (0 until n).filter(indeg(_) > 0).toSet
      throw AssemblyError(
        Vector(s"causality loop: ${findCycle(left, succ).map(pres(_).reaction).mkString(" -> ")}")
      )

    // Deadline inference: minimum over downstream reactions.
    val inferred = Array.fill[Option[Duration]](n)(None)
    order.reverseIterator.foreach { i =>
      val own = pres(i).reaction.deadline.map(_.delay)
      val down = succ(i).flatMap(inferred(_))
      inferred(i) = (own.toList ++ down).minOption
    }

    val sorted = (0 until n).sortBy(i => (level(i), i)).toVector
    val rid = Array.fill(n)(0)
    sorted.zipWithIndex.foreach((orig, k) => rid(orig) = k)
    val infos = sorted.map { i =>
      val p = pres(i)
      ReactionInfo(
        rid(i),
        p.reaction,
        level(i),
        p.chain,
        p.trigPorts,
        p.readPorts,
        p.writePorts,
        p.trigTimers,
        p.trigActions,
        p.effActions,
        p.builtins,
        p.effModes,
        inferred(i),
        p.trigWatchdogs,
        p.effWatchdogs
      )
    }
    val prec = (0 until n).flatMap(i => succ(i).map(j => rid(i) -> rid(j))).toVector.sorted

    Assembly(
      main,
      rs,
      ports,
      timers,
      actions,
      watchdogs,
      states,
      modes,
      edges,
      infos,
      prec,
      warnings.result(),
      portIds,
      timerIds,
      actionIds,
      watchdogIds,
      stateIds,
      reactorIds,
      enclaveIds
    )

  /** Every node left after Kahn has a left predecessor, so walking backwards finds a cycle. */
  private def findCycle(nodes: Set[Int], succ: Array[mutable.LinkedHashSet[Int]]): Vector[Int] =
    def pred(j: Int): Int = nodes.filter(i => succ(i).contains(j)).min
    val seen = mutable.LinkedHashMap.empty[Int, Int]
    var cur = nodes.min
    while !seen.contains(cur) do
      seen(cur) = seen.size
      cur = pred(cur)
    val back = seen.keys.toVector.drop(seen(cur))
    (back :+ cur).reverse
