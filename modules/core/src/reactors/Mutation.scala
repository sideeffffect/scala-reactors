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
  case Connect(from: PortSet[?], to: PortSet[?], after: Option[Duration], physical: Boolean)

  /** Removes the connections of the mutation's reactor between these channels. */
  case Disconnect(from: PortSet[?], to: PortSet[?])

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

  def connect(from: PortSet[?], to: PortSet[?]): Mutation[Unit] =
    change(Change.Connect(from, to, None, physical = false))

  /** LF `from -> to after d`. */
  def connect(from: PortSet[?], to: PortSet[?], after: Duration): Mutation[Unit] =
    change(Change.Connect(from, to, Some(after), physical = false))

  /** LF `from ~> to`. */
  def connectPhysical(from: PortSet[?], to: PortSet[?]): Mutation[Unit] =
    change(Change.Connect(from, to, None, physical = true))

  def disconnect(from: PortSet[?], to: PortSet[?]): Mutation[Unit] =
    change(Change.Disconnect(from, to))

  /** Ordinary effects (ports, actions, state) of the mutation. */
  def effects(e: Effects): Mutation[Unit] = Mutation((), Vector.empty, e)

  /** Runs `f` for each element, in order, and collects the values. */
  def traverse[A, B](as: Iterable[A])(f: A => Mutation[B]): Mutation[Vector[B]] =
    as.foldLeft(pure(Vector.empty[B]))((acc, a) => acc.flatMap(bs => f(a).map(bs :+ _)))
