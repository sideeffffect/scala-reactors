package literature.aircraftdoor

import literature.Run
import reactors.*

/* Lohstroh et al., "Reactors: A Deterministic Model for Composable Reactive Systems", CyPhy 2019,
 * and TECS 2024, Sec. 1 and 6.1; LF blog "Consistency with decentralized coordination"
 * (2025-10-14), the `AircraftDoor` program. */

/** The pilot presses "open" at `at`. */
final class Cockpit(at: Duration) extends Reactor:
  val open = output[Boolean]
  val press = timer(at)
  reaction(press).effects(open)(open.set(true))

/** Checks the porthole camera for the ramp, which takes `visionTime` of physical time, and reports
  * at the same tag.
  */
final class Camera(visionTime: Duration) extends Reactor:
  val checkRamp = input[Boolean]
  val rampPresent = output[Boolean]
  reaction(checkRamp).effects(rampPresent).withPhysicalTime {
    sleep(visionTime)
    rampPresent.set(true)
  }

/** Two services. `disarm` is declared first, so at one tag it runs before `open`. Opening an armed
  * door deploys the escape slide. The `tardy` handlers run for a message that came after the door
  * had passed its tag.
  */
final class Door extends Reactor:
  val open = input[Boolean]
  val disarm = input[Boolean]
  val log = output[String]
  val disarmed = state(false)
  reaction(disarm)
    .effects(log) {
      disarmed.set(disarm.get)
      log.set(if disarm.get then "Door disarmed" else "Door armed")
    }
    .tardy(log.set("STP violation on disarm"))
  reaction(open)
    .effects(log) {
      log.set(if disarmed.get then "Door open" else "Door open: ESCAPE SLIDE DEPLOYED")
    }
    .tardy(log.set("STP violation on open"))

/** Three federates with decentralized coordination. `maxwait`: how long the door waits for its
  * inputs at a tag before it assumes they are absent. `None` is LF `@maxwait(forever)`.
  */
final class AircraftDoor(visionTime: Duration, maxwait: Option[Duration])
    extends Federation(Coordination.Decentralized):
  val c = federate(Cockpit(100.ms))
  val v = federate(Camera(visionTime))
  val d = federate(Door(), maxwait = maxwait)
  link(c.out(_.open), d.in(_.open))
  link(c.out(_.open), v.in(_.checkRamp))
  link(v.out(_.rampPresent), d.in(_.disarm))

@main def aircraftDoorMain(): Unit =
  Run.print(Run.federation(AircraftDoor(50.ms, maxwait = None), 1.sec))
  Run.print(Run.federation(AircraftDoor(50.ms, maxwait = Some(10.ms)), 1.sec))
