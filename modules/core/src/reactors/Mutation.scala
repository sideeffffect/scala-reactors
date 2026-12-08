package reactors

import language.experimental.modularity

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
  case Connect(from: PortSet[?], to: PortSet[?], after: Option[Duration], physical: Boolean)

  /** Removes the connections of the mutation's reactor between these channels. */
  case Disconnect(from: PortSet[?], to: PortSet[?])

  /** Adds a child of the mutation's reactor to one of its supervisors (OTP `start_child`). */
  case Supervise(supervisor: Supervisor, child: Reactor)

/** The result of a mutation: a value (typically handles of created reactors), structural changes,
  * and ordinary [[Effects]]. `N` is what the effects need: `Mutation.Needs[K]` for effects on `K`
  * (contravariant, so `Needs[a] & Needs[b]` is `Needs[a | b]`). The mutation builder accepts only a
  * body whose needs its `effects(...)` cover, as for a pure reaction. A pure description; the
  * engine interprets it at the tag of the mutation, after its level. Compose with `for`:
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
@caps.assumeSafe
final case class Mutation[+A, -N](value: A, changes: Vector[Change], effects: Effects[Any]):
  def map[B](f: A => B): Mutation[B, N] = Mutation(f(value), changes, effects)
  def flatMap[B, N2](f: A => Mutation[B, N2]): Mutation[B, N & N2] =
    val m = f(value)
    Mutation(m.value, changes ++ m.changes, effects ++ m.effects)

  /** Sequences two mutations and keeps the value of the second. */
  def *>[B, N2](next: Mutation[B, N2]): Mutation[B, N & N2] = flatMap(_ => next)

  /** Sequences two mutations and keeps the value of the first. */
  def <*[N2](next: Mutation[?, N2]): Mutation[A, N & N2] = flatMap(a => next.map(_ => a))

@caps.assumeSafe
object Mutation:

  /** Phantom: a mutation of type `Mutation[?, Needs[K]]` has effects on `K`. */
  final abstract class Needs[-K]

  val unit: Mutation[Unit, Any] = Mutation((), Vector.empty, Effects.none)
  def pure[A](a: A): Mutation[A, Any] = Mutation(a, Vector.empty, Effects.none)

  private def change(c: Change): Mutation[Unit, Any] = Mutation((), Vector(c), Effects.none)

  /** Creates `reactor` as a child named `name`; its startup reactions run at the current tag. The
    * value is the reactor itself, a typed handle for later changes.
    */
  def create[R <: Reactor](name: String, reactor: R): Mutation[R, Any] =
    Mutation(reactor, Vector(Change.Create(name, reactor)), Effects.none)

  /** Deletes a child: its shutdown reactions run at the current tag; it is gone after the tag. */
  def delete(reactor: Reactor): Mutation[Unit, Any] = change(Change.Delete(reactor))

  /** Typed as `Reactor.connect`: the value types match. The assembly checks the direction. */
  def connect[T](from: PortSet[? <: T], to: PortSet[T]): Mutation[Unit, Any] =
    change(Change.Connect(from, to, None, physical = false))

  /** LF `from -> to after d`. */
  def connect[T](from: PortSet[? <: T], to: PortSet[T], after: Duration): Mutation[Unit, Any] =
    change(Change.Connect(from, to, Some(after), physical = false))

  /** LF `from ~> to`. */
  def connectPhysical[T](from: PortSet[? <: T], to: PortSet[T]): Mutation[Unit, Any] =
    change(Change.Connect(from, to, None, physical = true))

  def disconnect(from: PortSet[?], to: PortSet[?]): Mutation[Unit, Any] =
    change(Change.Disconnect(from, to))

  /** Puts `child` (a child of the mutation's reactor, e.g. one it creates) under `supervisor` of
    * the same reactor, after its declared children (OTP `supervisor:start_child`). A restart of an
    * ancestor restores the declared children only.
    */
  def supervise(supervisor: Supervisor, child: Reactor): Mutation[Unit, Any] =
    change(Change.Supervise(supervisor, child))

  /** Ordinary effects (ports, actions, state) of the mutation: `K` must be declared. `Precise`
    * keeps singleton and union types (`out.type | a.type`, not their join).
    */
  def effects[K: Precise](e: Effects[K]): Mutation[Unit, Needs[K]] = Mutation((), Vector.empty, e)

  /** Runs `f` for each element, in order, and collects the values. */
  def traverse[A, B, N](as: Iterable[A])(f: A => Mutation[B, N]): Mutation[Vector[B], N] =
    as.foldLeft[Mutation[Vector[B], N]](pure(Vector.empty[B]))((acc, a) =>
      acc.flatMap(bs => f(a).map(bs :+ _))
    )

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
