package reactors

/** One structural change requested by a mutation. The engine applies the changes of a mutation in
  * order, at the end of the level in which the mutation ran.
  */
enum Change:

  /** Adds `reactor` as a new child of the mutation's reactor. */
  case Create(name: String, reactor: Reactor)

  /** Deletes a child of the mutation's reactor (and its subtree) at the end of the tag. */
  case Delete(reactor: Reactor)

  /** Adds a connection in the mutation's reactor, as a listed connection. */
  case Connect(
      from: PortSet[?],
      to: PortSet[?],
      after: Option[Duration],
      physical: Boolean,
      allow: Set[Warning] = Set.empty
  )

  /** Removes the connections of the mutation's reactor between these channels. */
  case Disconnect(from: PortSet[?], to: PortSet[?])

  /** Adds a child of the mutation's reactor to one of its supervisors (OTP `start_child`). */
  case Supervise(supervisor: Supervisor, child: Reactor)

/** The result of a mutation: a value (typically handles of created reactors), structural changes,
  * and ordinary [[Effects]]. A pure description; the engine interprets it at the tag of the
  * mutation, after its level. Compose with `for` comprehensions:
  * {{{
  * Reaction.mutation(on = Vector(spawn)) { (s, v) =>
  *   val m = for
  *     w <- Mutation.create(s"w${s.n}", Worker())
  *     _ <- Mutation.connect(w.out, sink.in)
  *   yield ()
  *   (s.withN(s.n + 1), m)
  * }
  * }}}
  */
final case class Mutation[+A](value: A, changes: Vector[Change], effects: Effects):
  def map[B](f: A => B): Mutation[B] = Mutation(f(value), changes, effects)
  def flatMap[B](f: A => Mutation[B]): Mutation[B] =
    val m = f(value)
    Mutation(m.value, changes ++ m.changes, effects ++ m.effects)

  /** Sequences two mutations and keeps the value of the second. */
  def *>[B](next: Mutation[B]): Mutation[B] = flatMap(_ => next)

  /** Sequences two mutations and keeps the value of the first. */
  def <*(next: Mutation[?]): Mutation[A] = flatMap(a => next.map(_ => a))

object Mutation:
  val unit: Mutation[Unit] = Mutation((), Vector.empty, Effects.none)
  def pure[A](a: A): Mutation[A] = Mutation(a, Vector.empty, Effects.none)

  private def change(c: Change): Mutation[Unit] = Mutation((), Vector(c), Effects.none)

  /** Creates `reactor` as a child named `name`; its startup reactions run at the current tag. The
    * value is the reactor itself, a typed handle for later changes.
    */
  def create[R <: Reactor](name: String, reactor: R): Mutation[R] =
    Mutation(reactor, Vector(Change.Create(name, reactor)), Effects.none)

  /** Deletes a child: its shutdown reactions run at the current tag; it is gone after the tag. */
  def delete(reactor: Reactor): Mutation[Unit] = change(Change.Delete(reactor))

  /** `allow`: the warnings the new connection may cause; others reject the mutation. */
  def connect(from: PortSet[?], to: PortSet[?], allow: Set[Warning] = Set.empty): Mutation[Unit] =
    change(Change.Connect(from, to, None, physical = false, allow))

  /** LF `from -> to after d`. */
  def connect(from: PortSet[?], to: PortSet[?], after: Duration): Mutation[Unit] =
    change(Change.Connect(from, to, Some(after), physical = false))

  /** LF `@allow(...) from -> to after d`. */
  def connect(
      from: PortSet[?],
      to: PortSet[?],
      after: Duration,
      allow: Set[Warning]
  ): Mutation[Unit] =
    change(Change.Connect(from, to, Some(after), physical = false, allow))

  /** LF `from ~> to`. */
  def connectPhysical(
      from: PortSet[?],
      to: PortSet[?],
      allow: Set[Warning] = Set.empty
  ): Mutation[Unit] =
    change(Change.Connect(from, to, None, physical = true, allow))

  def disconnect(from: PortSet[?], to: PortSet[?]): Mutation[Unit] =
    change(Change.Disconnect(from, to))

  /** Puts `child` (a child of the mutation's reactor, e.g. one it creates) under `supervisor` of
    * the same reactor, after its declared children (OTP `supervisor:start_child`). A restart of an
    * ancestor restores the declared children only.
    */
  def supervise(supervisor: Supervisor, child: Reactor): Mutation[Unit] =
    change(Change.Supervise(supervisor, child))

  /** Ordinary effects (ports, actions) of the mutation. */
  def effects(e: Effects): Mutation[Unit] = Mutation((), Vector.empty, e)

  /** Runs `f` for each element, in order, and collects the values. */
  def traverse[A, B](as: Iterable[A])(f: A => Mutation[B]): Mutation[Vector[B]] =
    as.foldLeft(pure(Vector.empty[B]))((acc, a) => acc.flatMap(bs => f(a).map(bs :+ _)))

/** Kernel state shared by the schedulers of one program (its enclaves and, in one JVM, its
  * federates): the current structure as an immutable [[Instance]] tree, and the instances each
  * structural change touched. Mutable because schedulers on several threads change the one program;
  * every method is synchronized, and schedulers hold its lock while they restructure and
  * reassemble, so changes are serialized. A scheduler whose program is older also recomputes what
  * others changed ([[since]]). Entries that every registered scheduler has seen are dropped. Only
  * immutable values leave it.
  */
private[reactors] final class StructureLog(initial: Instance):
  private var current = 0L
  private var tree = initial
  private val entries = scala.collection.mutable.ArrayBuffer.empty[(Long, Set[Path])]
  private val seen = scala.collection.mutable.Map.empty[Int, Long]
  private var nextId = 0

  /** Version of the structure; an [[Assembly]] records the version it was built from. */
  def version: Long = synchronized(current)

  /** The current structure. */
  def root: Instance = synchronized(tree)

  /** A scheduler whose program reflects version `v`. */
  def register(v: Long): Int = synchronized {
    nextId += 1
    seen(nextId) = v
    nextId
  }

  /** Scheduler `id` now runs a program of version `v`. */
  def observe(id: Int, v: Long): Unit = synchronized {
    if seen.contains(id) then seen(id) = math.max(seen(id), v)
    prune()
  }

  def unregister(id: Int): Unit = synchronized {
    seen.remove(id)
    prune()
  }

  private def prune(): Unit =
    val low = seen.valuesIterator.minOption.getOrElse(current)
    entries.filterInPlace(_._1 > low)

  /** Installs `root`, a change that touched `touched`; returns the new version. */
  def record(root: Instance, touched: Set[Path]): Long = synchronized {
    current += 1
    tree = root
    entries += current -> touched
    current
  }

  /** Instances touched after version `v`. */
  def since(v: Long): Set[Path] = synchronized {
    entries.iterator.filter(_._1 > v).flatMap(_._2).toSet
  }

/** Structural changes as pure functions on the [[Instance]] tree. A rejection is a value (`Left`
  * with the reason); the caller keeps the old tree.
  */
private[reactors] object Restructure:

  /** The result of the changes of one mutation: the new tree, the instances whose connections,
    * children or supervised children changed, created subtrees, new connections and children to
    * delete at the end of the tag.
    */
  final case class Applied(
      root: Instance,
      touched: Set[Path],
      created: Vector[Path],
      connected: Vector[Connection],
      deleted: Vector[Path]
  )

  private final case class St(
      root: Instance,
      touched: Set[Path],
      created: Vector[Path],
      connected: Vector[Connection],
      deleted: Vector[Path],
      madeOwners: Map[AnyRef, Path],
      madeDefs: Set[Reactor]
  )

  /** Applies the changes of mutation `m` of instance `owner` to `root`; `cur` is the program of
    * `root` before this mutation (for owners of elements and connections between enclaves).
    */
  def apply(
      root: Instance,
      cur: Assembly,
      owner: Path,
      m: Reaction[?],
      changes: Vector[Change]
  ): Either[String, Applied] =
    def ownerOf(st: St, e: AnyRef): Option[Path] = cur.findOwner(e).orElse(st.madeOwners.get(e))
    def inst(st: St, p: Path): Instance =
      st.root.find(p).getOrElse(throw ReactorError(s"no instance $p"))
    def portName(st: St, p: Port[?]): String = ownerOf(st, p).fold(p.name)(o => s"$o.${p.name}")
    // Nearest enclave root (a federate is one) containing `p`, or the top-level instance.
    def domain(st: St, p: Path): Path =
      if p == st.root.path || inst(st, p).isEnclave then p
      else domain(st, p.parent.getOrElse(st.root.path))
    // An own output of the mutation's reactor is a destination only if the mutation declares it as
    // an effect: its readers are outside, so only that declaration orders them after the mutation.
    // Ports of contained reactors need no declaration: every reaction they contain comes after the
    // mutation anyway.
    val effects = m.effects.flatMap {
      case ps: PortSet[?] => ps.channels
      case _              => Vector.empty
    }
    def checkDeclared(st: St, pairs: Vector[(Port[?], Port[?])]): Either[String, Unit] =
      pairs
        .collectFirst {
          case (_, d) if ownerOf(st, d).contains(owner) && !d.isInput && !effects.contains(d) =>
            s"${portName(st, d)} is not among its effects"
        }
        .toLeft(())
    // Connections between enclaves are static: coordinators know them from the start.
    def checkDomains(
        st: St,
        what: String,
        pairs: Vector[(Port[?], Port[?])]
    ): Either[String, Unit] =
      pairs
        .flatMap((s, d) =>
          (ownerOf(st, s), ownerOf(st, d)) match
            case (Some(a0), Some(b0)) =>
              val (a, b) = (domain(st, a0), domain(st, b0))
              Option.when(a != b) {
                val fed = inst(st, a).federateSpec.isDefined || inst(st, b).federateSpec.isDefined
                if fed then
                  s"$what ${portName(st, s)} -> ${portName(st, d)} crosses federates ($a, $b); " +
                    "federates connect only through connections of the federation"
                else
                  s"$what ${portName(st, s)} -> ${portName(st, d)} crosses enclaves ($a, $b); " +
                    "such connections are static"
              }
            case _ => None
        )
        .headOption
        .toLeft(())
    def step(st: St, c: Change): Either[String, St] = c match
      case Change.Create(name, r) =>
        val o = inst(st, owner)
        if cur.findDefinition(r).isDefined || st.madeDefs.contains(r) then
          Left(s"$r already belongs to a program")
        else if o.children.exists(_.name == name) then Left(s"$owner already has a child $name")
        else
          val used = st.root.all.map(_.definition).toSet
          Elaborate.tree(r, owner / name, Placement(parentMode = m.mode), used) match
            case Left(e)  => Left(e.errors.mkString("; "))
            case Right(i) =>
              i.all.find(_.isEnclave) match
                case Some(e) => Left(s"$r contains enclave ${e.path}; enclaves are static")
                case None    =>
                  val made = i.all.flatMap(x =>
                    (Elaborate.owned(x) ++ x.members.ports.flatMap(_.channels)).map(_ -> x.path)
                  )
                  Right(
                    st.copy(
                      root = st.root.update(owner)(x => x.copy(children = x.children :+ i)),
                      touched = st.touched + owner,
                      created = st.created :+ i.path,
                      madeOwners = st.madeOwners ++ made,
                      madeDefs = st.madeDefs ++ i.all.map(_.definition)
                    )
                  )
      case Change.Delete(r) =>
        inst(st, owner).children.find(c =>
          (c.definition eq r) && c.placement.bankIndex.isEmpty
        ) match
          case None =>
            // Name the instance by its path when it is in the program (feature 012).
            val where = cur.findDefinition(r).fold(r.toString)(i => cur.instances(i).fqn)
            Left(s"$where is not a child of $owner outside a bank")
          case Some(c) =>
            val sub = c.all
            sub.find(_.isEnclave) match
              case Some(e) => Left(s"${c.path} contains enclave ${e.path}; enclaves are static")
              case None    =>
                cur.crossEdges
                  .find((_, _, e) =>
                    c.path.contains(cur.portOwner(e.src)) || c.path.contains(cur.portOwner(e.dst))
                  ) match
                  case Some((_, _, e)) =>
                    Left(
                      s"${c.path} has a connection to another enclave (${cur.portFqn(e.src)} -> " +
                        s"${cur.portFqn(e.dst)}); such connections are static"
                    )
                  case None => Right(st.copy(deleted = st.deleted :+ c.path))
      case Change.Connect(from, to, after, physical, allow) =>
        val conn = Connection(Vector(from), Vector(to), after, physical, false, allow, m.mode)
        val pairs = Assembly.pairs(conn)
        for
          _ <- checkDeclared(st, pairs)
          _ <- checkDomains(st, "connect", pairs)
        yield st.copy(
          root = st.root.update(owner)(x => x.copy(connections = x.connections :+ conn)),
          touched = st.touched + owner,
          connected = st.connected :+ conn
        )
      case Change.Disconnect(from, to) =>
        val wanted = Assembly.pairs(Connection(Vector(from), Vector(to)))
        for
          _ <- checkDeclared(st, wanted)
          _ <- checkDomains(st, "disconnect", wanted)
          o = inst(st, owner)
          gone = o.connections.filter { c =>
            val ps = Assembly.pairs(c)
            ps.nonEmpty && ps.forall(wanted.contains)
          }
          missing = wanted.filterNot(w => gone.exists(Assembly.pairs(_).contains(w)))
          _ <- Either.cond(
            missing.isEmpty,
            (),
            s"no connection ${missing.map((a, b) => s"${portName(st, a)} -> ${portName(st, b)}").mkString(", ")} to remove"
          )
        yield st.copy(
          root = st.root.update(owner)(x =>
            x.copy(connections = x.connections.filterNot(c => gone.exists(_ eq c)))
          ),
          touched = st.touched + owner
        )
      case Change.Supervise(s, c) =>
        val o = inst(st, owner)
        if !o.members.supervisors.exists(_ eq s) then
          Left(s"supervisor $s does not belong to $owner")
        else if !o.children.exists(_.definition eq c) then Left(s"$c is not a child of $owner")
        else
          o.members.supervisors.find(x => o.supervisedBy(x).exists(_ eq c)) match
            case Some(x) => Left(s"$c already has a supervisor ($x)")
            case None    =>
              Right(
                st.copy(
                  root = st.root.update(owner)(x => x.copy(supervised = x.supervised :+ (s -> c))),
                  touched = st.touched + owner
                )
              )
    val start = St(root, Set.empty, Vector.empty, Vector.empty, Vector.empty, Map.empty, Set.empty)
    changes
      .foldLeft[Either[String, St]](Right(start))((acc, c) => acc.flatMap(step(_, c)))
      .map(st => Applied(st.root, st.touched, st.created, st.connected, st.deleted))

  /** Removes the subtrees at `dying` (deleted children, removed at the end of their tag): from
    * their parents' children, supervised children and connections. Returns the new tree and the
    * parents.
    */
  def remove(root: Instance, dying: Set[Path], cur: Assembly): (Instance, Set[Path]) =
    val tops = dying.filter(p => p.parent.forall(q => !dying.contains(q)))
    def gone(p: Port[?]): Boolean = cur.findOwner(p).exists(o => tops.exists(_.contains(o)))
    val parents = tops.flatMap(_.parent)
    val next = parents.foldLeft(root) { (r, p) =>
      r.update(p) { x =>
        val defs = x.children.filter(c => tops.contains(c.path)).map(_.definition)
        x.copy(
          children = x.children.filterNot(c => tops.contains(c.path)),
          supervised = x.supervised.filterNot((_, c) => defs.exists(_ eq c)),
          connections =
            x.connections.filterNot(c => Assembly.pairs(c).exists((a, b) => gone(a) || gone(b)))
        )
      }
    }
    (next, parents)

  /** The declared structure of the subtree at `p` (a supervisor restart, as OTP restarts a child
    * from its spec): children created by mutations are gone, deleted declared children come back,
    * connections and supervised children are as declared. Returns the new tree and the instances
    * that changed (empty: nothing to do).
    */
  def restore(root: Instance, p: Path): (Instance, Set[Path]) =
    def declared(i: Instance): Instance =
      val kids = i.members.children.flatMap { c =>
        c.members.zipWithIndex.map { (d, k) =>
          val path = i.path / c.memberName(k)
          i.children.find(x => x.path == path && (x.definition eq d)) match
            case Some(x) => declared(x)
            case None    =>
              val pl = Placement(c.bankIndex(k), c.mode, c.enclave, c.maxwait, c.federateSpec)
              Elaborate.tree(d, path, pl, Set.empty).fold(e => throw e, identity)
        }
      }
      i.copy(children = kids, connections = i.members.connections, supervised = Vector.empty)
    root.find(p) match
      case None    => (root, Set.empty)
      case Some(o) =>
        val n = declared(o)
        def same(a: Instance, b: Instance): Boolean =
          (a.members eq b.members) && a.connections == b.connections &&
            a.supervised.isEmpty && b.supervised.isEmpty &&
            a.children.map(_.path) == b.children.map(_.path) &&
            a.children.zip(b.children).forall((x, y) => x.definition eq y.definition)
        val changed =
          n.all.filter(x => o.find(x.path).forall(y => !same(y, x))).map(_.path).toSet ++
            o.all.filter(x => n.find(x.path).isEmpty).flatMap(_.path.parent)
        if changed.isEmpty then (root, Set.empty) else (root.update(p)(_ => n), changed)
