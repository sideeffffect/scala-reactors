package reactors

/** One structural change requested by a mutation. The engine applies the changes of a mutation in
  * order, at the end of the level in which the mutation ran.
  */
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

/** The result of a mutation: a value (typically handles of created reactors), structural changes,
  * and ordinary [[Effects]]. A pure description; the engine interprets it at the tag of the
  * mutation, after its level. Compose with `for` comprehensions:
  * {{{
  * mutation(spawn).effects(sink.in) { v =>
  *   for
  *     w <- Mutation.create(s"w${v(n)}", Worker())
  *     _ <- Mutation.connect(w.out, sink.in)
  *     _ <- Mutation.effects(n := v(n) + 1)
  *   yield ()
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

  /** Ordinary effects (ports, actions, state) of the mutation. */
  def effects(e: Effects): Mutation[Unit] = Mutation((), Vector.empty, e)

  /** Runs `f` for each element, in order, and collects the values. */
  def traverse[A, B](as: Iterable[A])(f: A => Mutation[B]): Mutation[Vector[B]] =
    as.foldLeft(pure(Vector.empty[B]))((acc, a) => acc.flatMap(bs => f(a).map(bs :+ _)))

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
