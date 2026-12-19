package reactors

/** One structural change requested by a mutation. The engine applies the changes of a mutation in
  * order, at the end of the level in which the mutation ran.
  */
@caps.assumeSafe
enum Change:

  /** Adds `reactor` as a new child of the mutation's reactor. */
  case Create(name: String, reactor: Reactor)

  /** Deletes a child of the mutation's reactor (and its subtree) at the end of the tag. */
  case Delete(reactor: Reactor)

  /** Adds a connection in the mutation's reactor, as `connect` does in a constructor. */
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

/** Structural changes, for the body of a mutation. Each needs the [[MutCtx]] of the body, so only a
  * mutation can call them; the engine applies them in call order after the level of the mutation.
  * Direct style, like a reaction:
  * {{{
  * mutation(spawn).effects(n) {
  *   val w = Mutation.create(s"w${n.get}", Worker())
  *   Mutation.connect(w.out, sink.in)
  *   n.set(n.get + 1)
  * }
  * }}}
  */
@caps.assumeSafe
object Mutation:

  /** Creates `reactor` as a child named `name`; its startup reactions run at the current tag.
    * Returns the reactor itself, a typed handle for later changes.
    */
  def create[R <: Reactor](name: String, reactor: R)(using m: MutCtx[Nothing]): R =
    m.rc.change(Change.Create(name, reactor))
    reactor

  /** Deletes a child: its shutdown reactions run at the current tag; it is gone after the tag. */
  def delete(reactor: Reactor)(using m: MutCtx[Nothing]): Unit =
    m.rc.change(Change.Delete(reactor))

  /** Typed as `Reactor.connect`: the value types match. The assembly checks the direction. `allow`:
    * the warnings the new connection may cause; others reject the mutation.
    */
  def connect[T](from: PortSet[? <: T], to: PortSet[T], allow: Set[Warning] = Set.empty)(using
      m: MutCtx[Nothing]
  ): Unit =
    m.rc.change(Change.Connect(from, to, None, physical = false, allow))

  /** LF `from -> to after d`. */
  def connect[T](from: PortSet[? <: T], to: PortSet[T], after: Duration)(using
      m: MutCtx[Nothing]
  ): Unit =
    m.rc.change(Change.Connect(from, to, Some(after), physical = false))

  /** LF `@allow(...) from -> to after d`. */
  def connect[T](from: PortSet[? <: T], to: PortSet[T], after: Duration, allow: Set[Warning])(using
      m: MutCtx[Nothing]
  ): Unit =
    m.rc.change(Change.Connect(from, to, Some(after), physical = false, allow))

  /** LF `from ~> to`. */
  def connectPhysical[T](from: PortSet[? <: T], to: PortSet[T], allow: Set[Warning] = Set.empty)(
      using m: MutCtx[Nothing]
  ): Unit =
    m.rc.change(Change.Connect(from, to, None, physical = true, allow))

  def disconnect(from: PortSet[?], to: PortSet[?])(using m: MutCtx[Nothing]): Unit =
    m.rc.change(Change.Disconnect(from, to))

  /** Puts `child` (a child of the mutation's reactor, e.g. one it creates) under `supervisor` of
    * the same reactor, after its declared children (OTP `supervisor:start_child`). A restart of an
    * ancestor restores the declared children only.
    */
  def supervise(supervisor: Supervisor, child: Reactor)(using m: MutCtx[Nothing]): Unit =
    m.rc.change(Change.Supervise(supervisor, child))

/** Structural changes made by mutations to one program (shared by its enclaves and, in one JVM, its
  * federates). Reassemblies are serialized on this object; each records the reactors it touched, so
  * a scheduler whose program is older also recomputes what others changed. Entries that every
  * registered scheduler has seen are dropped.
  */
private[reactors] final class StructureLog:
  private var current = 0L
  private val entries = scala.collection.mutable.ArrayBuffer.empty[(Long, Set[Reactor])]
  private val seen = scala.collection.mutable.Map.empty[Int, Long]
  private var nextId = 0

  /** Version of the structure; an [[Assembly]] records the version it was built from. */
  def version: Long = synchronized(current)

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

  /** Records changes of `touched`; returns the new version. */
  def record(touched: Set[Reactor]): Long = synchronized {
    current += 1
    entries += current -> touched
    current
  }

  /** Reactors touched after version `v`. */
  def since(v: Long): Set[Reactor] = synchronized {
    entries.iterator.filter(_._1 > v).flatMap(_._2).toSet
  }

// Companions, so that safe code may use the cases and the synthetic `apply`.
@caps.assumeSafe
object Change
