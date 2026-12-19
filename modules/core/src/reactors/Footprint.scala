package reactors

/** What a reaction may read and write, from its declarations: port channels, actions, watchdogs,
  * state, its reactor's mode and outside I/O. Two reactions whose footprints are separate (no write
  * meets a read or a write of the other) give the same result in either order, so they may run in
  * parallel (System Capybara, Theorem 5.7). The assembly uses it to put independent reactions of
  * one reactor on one level, and to prove that every level is separate.
  */
@caps.assumeSafe
final case class Footprint(reads: Set[AnyRef], writes: Set[AnyRef]):

  /** The resources where the two footprints interfere; empty if they are separate. */
  def overlap(o: Footprint): Set[AnyRef] =
    (writes & (o.reads ++ o.writes)) ++ (o.writes & reads)

  def separate(o: Footprint): Boolean = overlap(o).isEmpty

@caps.assumeSafe
object Footprint:

  /** Resource: all the state of a reactor (for a reaction without per-reaction state). */
  final case class AllState(owner: Reactor)

  /** Resource: the mode of a reactor (every transition writes it). */
  final case class ModeOf(owner: Reactor)

  /** Resource: the world outside the program (`uses[Io]`). */
  case object Outside

  private def channels(r: AnyRef): Vector[AnyRef] = r match
    case ps: PortSet[?] => ps.channels
    case other          => Vector(other)

  def of(x: Reaction): Footprint =
    val trig = x.triggers.flatMap {
      case ps: PortSet[?] => ps.channels
      case a: Action[?]   => Vector(a)
      case w: Watchdog    => Vector(w)
      case _              => Vector.empty
    }
    val src = x.sources.flatMap(channels)
    val eff = x.effects.flatMap {
      case ps: PortSet[?]       => ps.channels
      case ModeTransition(_, _) => Vector(ModeOf(x.owner))
      case other                => Vector(other)
    }
    val sfp: (Set[AnyRef], Set[AnyRef]) = x.stateFootprint match
      case Some((r, w)) => (r.map(s => s: AnyRef) + AllState(x.owner), w.map(s => s: AnyRef))
      case None         => (Set.empty, Set(AllState(x.owner)))
    val (sr, sw) = sfp
    val io: Set[AnyRef] = if x.usesIo then Set(Outside) else Set.empty
    Footprint((trig ++ src).toSet ++ sr, eff.toSet ++ sw ++ io)

  /** True if the assembly may drop the order between `a` and `b`, two reactions of one reactor:
    * same `par` group (the compiler proved them separate), or both with per-reaction state and
    * nothing whose order is observable (mutations, faults, deadlines, physical time).
    */
  def mayReorder(a: Reaction, b: Reaction): Boolean =
    def plain(x: Reaction) =
      x.isStatic && x.stateFootprint.isDefined && !x.isMutation && !x.declaresThrows &&
        x.deadline.isEmpty && !x.readsPhysicalTime
    val samePar = a.parGroup.isDefined && a.parGroup == b.parGroup
    (samePar || (plain(a) && plain(b))) && of(a).separate(of(b))
