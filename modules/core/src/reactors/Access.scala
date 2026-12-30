package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

/** What a reaction may read and write, from its declarations: port channels, actions, watchdogs,
  * state fields ([[Footprint]] of `.state[F]`) and its reactor's mode. Two reactions of one reactor
  * whose accesses are separate (no write meets a read or a write of the other) give the same result
  * in either order, so they may share a level and run in parallel (System Capybara, theorem 5.7).
  * The engine merges their state writes field by field ([[Rec.merge]]).
  *
  * A deviation from LF, where all reactions of one reactor are totally ordered: see
  * `wiki/scheduling/level-parallel-footprints.md`.
  */
private[reactors] final case class Access(reads: Set[AnyRef ^ {}], writes: Set[AnyRef ^ {}]):

  /** The resources where the two accesses interfere; empty if they are separate. */
  def overlap(o: Access): Set[AnyRef ^ {}] =
    (writes & (o.reads ++ o.writes)) ++ (o.writes & reads)

  def separate(o: Access): Boolean = overlap(o).isEmpty

private[reactors] object Access:

  /** Resource: all the state of the reactor (a reaction without `.state[F]`). */
  case object AllState

  /** Resource: one state field. */
  final case class Field(name: String)

  /** Resource: the mode of the reactor (every transition writes it). */
  case object ModeOf

  private def channels(r: AnyRef ^ {}): Vector[AnyRef ^ {}] = r match
    case ps: PortSet[?] => Untracked.all(ps.channels)
    case other          => Vector(other)

  def of(x: Reaction[?]): Access =
    val trig = x.triggers.flatMap(channels)
    val src = x.sources.flatMap(channels)
    val eff = x.effects.flatMap {
      case _: ModeTransition => Vector[AnyRef ^ {}](ModeOf)
      case other             => channels(other)
    }
    val (sr, sw) = x.footprint match
      case Some(fp) =>
        (
          fp.reads.map(n => Field(n): AnyRef ^ {}) + AllState,
          fp.writes.map(n => Field(n): AnyRef ^ {})
        )
      case None => (Set.empty[AnyRef ^ {}], Set[AnyRef ^ {}](AllState))
    Access((trig ++ src).toSet ++ sr, eff.toSet ++ sw)

  /** True if the assembly may drop the priority order between `a` and `b`, two reactions of one
    * reactor: both declare a state footprint, neither has an order-dependent part (mutation,
    * deadline, tardy handler, checked exceptions: they see the whole state or end the reactor), and
    * their accesses are separate.
    */
  def mayReorder(a: Reaction[?], b: Reaction[?]): Boolean =
    def plain(x: Reaction[?]) =
      x.footprint.isDefined && !x.isMutation && x.deadline.isEmpty && x.tardyHandler.isEmpty &&
        x.throws.isEmpty
    plain(a) && plain(b) && of(a).separate(of(b))
