package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

/** One structural change requested by a mutation. The engine applies the changes of a mutation in
  * order, at the end of the level in which the mutation ran.
  */
// Companion: the enum cases live here.
@caps.assumeSafe
object Change

@caps.assumeSafe
enum Change:

  /** Adds `reactor` as a new child of the mutation's reactor. */
  case Create(name: String, reactor: Reactor^{})

  /** Deletes a child of the mutation's reactor (and its subtree) at the end of the tag. */
  case Delete(reactor: Reactor^{})

  /** Adds a connection in the mutation's reactor, as a listed connection. */
  case Connect(
      from: PortSet[?]^{},
      to: PortSet[?]^{},
      after: Option[Duration],
      physical: Boolean,
      allow: Set[Warning] = Set.empty
  )

  /** Removes the connections of the mutation's reactor between these channels. */
  case Disconnect(from: PortSet[?]^{}, to: PortSet[?]^{})

  /** Adds a child of the mutation's reactor to one of its supervisors (OTP `start_child`). */
  case Supervise(supervisor: Supervisor^{}, child: Reactor^{})

/** The result of a mutation: a value (typically handles of created reactors), structural changes,
  * and ordinary [[Effects]]. A pure description; the engine interprets it at the tag of the
  * mutation, after its level. Compose with `for` comprehensions:
  * {{{
  * Reaction[S].on(spawn).connects(sink.in).mutation { (s, v) =>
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

@caps.assumeSafe
object Mutation:
  val unit: Mutation[Unit] = Mutation((), Vector.empty, Effects.none)
  def pure[A](a: A): Mutation[A] = Mutation(a, Vector.empty, Effects.none)

  private def change(c: Change): Mutation[Unit] = Mutation((), Vector(c), Effects.none)

  /** Creates `reactor` as a child named `name`; its startup reactions run at the current tag. The
    * value is the reactor itself, a typed handle for later changes: a pure view, so that a
    * capture-checked body can keep it (in a `for`, in its state) without a fresh capability that
    * leaks out of its scope.
    */
  def create[R <: Reactor](name: String, reactor: R^): Mutation[R^{}] =
    // Pure views (`Untracked` cannot drop the capture set of a type parameter's bound).
    val r = reactor.asInstanceOf[R^{}]
    Mutation(r, Vector(Change.Create(name, reactor.asInstanceOf[Reactor^{}])), Effects.none)

  /** Deletes a child: its shutdown reactions run at the current tag; it is gone after the tag. */
  def delete(reactor: Reactor^): Mutation[Unit] = change(Change.Delete(Untracked(reactor)))

  /** `allow`: the warnings the new connection may cause; others reject the mutation. */
  def connect(from: PortSet[?]^, to: PortSet[?]^, allow: Set[Warning] = Set.empty): Mutation[Unit] =
    change(Change.Connect(Untracked(from), Untracked(to), None, physical = false, allow))

  /** LF `from -> to after d`. */
  def connect(from: PortSet[?]^, to: PortSet[?]^, after: Duration): Mutation[Unit] =
    change(Change.Connect(Untracked(from), Untracked(to), Some(after), physical = false))

  /** LF `@allow(...) from -> to after d`. */
  def connect(
      from: PortSet[?]^,
      to: PortSet[?]^,
      after: Duration,
      allow: Set[Warning]
  ): Mutation[Unit] =
    change(Change.Connect(Untracked(from), Untracked(to), Some(after), physical = false, allow))

  /** LF `from ~> to`. */
  def connectPhysical(
      from: PortSet[?]^,
      to: PortSet[?]^,
      allow: Set[Warning] = Set.empty
  ): Mutation[Unit] =
    change(Change.Connect(Untracked(from), Untracked(to), None, physical = true, allow))

  def disconnect(from: PortSet[?]^, to: PortSet[?]^): Mutation[Unit] =
    change(Change.Disconnect(Untracked(from), Untracked(to)))

  /** Puts `child` (a child of the mutation's reactor, e.g. one it creates) under `supervisor` of
    * the same reactor, after its declared children (OTP `supervisor:start_child`). A restart of an
    * ancestor restores the declared children only.
    */
  def supervise(supervisor: Supervisor^, child: Reactor^): Mutation[Unit] =
    change(Change.Supervise(Untracked(supervisor), Untracked(child)))

  /** Ordinary effects (ports, actions) of the mutation. Checked at run time against the reaction's
    * effects: a [[Mutation]] does not carry their capture set.
    */
  def effects(e: Effects^): Mutation[Unit] = Mutation((), Vector.empty, Untracked(e))

  /** Runs `f` for each element, in order, and collects the values. */
  def traverse[A, B](as: Iterable[A])(f: A => Mutation[B]): Mutation[Vector[B]] =
    as.foldLeft(pure(Vector.empty[B]))((acc, a) => acc.flatMap(bs => f(a).map(bs :+ _)))
