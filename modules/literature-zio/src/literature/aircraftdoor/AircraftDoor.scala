package literature.aircraftdoor

import literature.Run
import reactors.*
import reactors.Federation.link

/* Lohstroh et al., "Reactors: A Deterministic Model for Composable Reactive Systems", CyPhy 2019,
 * and TECS 2024, Sec. 1 and 6.1; LF blog "Consistency with decentralized coordination"
 * (2025-10-14), the `AircraftDoor` program. */

/** The pilot presses "open" at `at`. */
final class Cockpit(at: Duration) extends Stateless:
  val open = Output[Boolean]
  val press = Timer(at)

  override def outputs = Vector(open)
  override def timers = Vector(press)
  override def reactions = Vector(
    Reaction(on = Vector(press), effects = Vector(open))((s, _) => (s, open := true))
  )

/** Checks the porthole camera for the ramp and reports at the same tag. The vision algorithm takes
  * physical time: a cost of the platform ([[AircraftDoor.vision]]), not code in the body.
  */
final class Camera extends Stateless:
  val checkRamp = Input[Boolean]
  val rampPresent = Output[Boolean]

  override def inputs = Vector(checkRamp)
  override def outputs = Vector(rampPresent)
  override def reactions = Vector(
    Reaction[S](on = Vector(checkRamp), effects = Vector(rampPresent))((s, _) =>
      (s, rampPresent := true)
    ).named("vision")
  )

/** Two services. `disarm` is listed first, so at one tag it runs before `open`. Opening an armed
  * door deploys the escape slide. The `tardy` handlers run for a message that came after the door
  * had passed its tag.
  */
final class Door extends Reactor:
  type S <: Rec { val disarmed: Boolean; def withDisarmed(d: Boolean): S }
  def initial: S = Rec.of[S](disarmed = false)

  val open = Input[Boolean]
  val disarm = Input[Boolean]
  val log = Output[String]

  override def inputs = Vector(open, disarm)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S](on = Vector(disarm), effects = Vector(log)) { (s, v) =>
      val d = v.get(disarm)
      (s.withDisarmed(d), log := (if d then "Door disarmed" else "Door armed"))
    }.tardy((s, _) => (s, log := "STP violation on disarm")),
    Reaction[S](on = Vector(open), effects = Vector(log)) { (s, _) =>
      (s, log := (if s.disarmed then "Door open" else "Door open: ESCAPE SLIDE DEPLOYED"))
    }.tardy((s, _) => (s, log := "STP violation on open"))
  )

/** Three federates with decentralized coordination. `maxwait`: how long the door waits for its
  * inputs at a tag before it assumes they are absent. `None` is LF `@maxwait(forever)`.
  */
final class AircraftDoor(maxwait: Option[Duration]) extends Federation(Coordination.Decentralized):
  val c = Federate(Cockpit(100.ms))
  val v = Federate(Camera())
  val d = Federate(Door(), maxwait = maxwait)

  override def children = Vector(c, v, d)
  override def connections = Vector(
    link(c.out(_.open), d.in(_.open)),
    link(c.out(_.open), v.in(_.checkRamp)),
    link(v.out(_.rampPresent), d.in(_.disarm))
  )

object AircraftDoor:
  /** The camera's vision algorithm takes `visionTime` of physical time (LF: `lf_sleep`). */
  def vision(visionTime: Duration): BodyTime = Run.costs("main.v.vision" -> visionTime)

@main def aircraftDoorMain(): Unit =
  Run.print(Run.federation(AircraftDoor(maxwait = None), 1.sec, AircraftDoor.vision(50.ms)))
  Run.print(Run.federation(AircraftDoor(maxwait = Some(10.ms)), 1.sec, AircraftDoor.vision(50.ms)))
