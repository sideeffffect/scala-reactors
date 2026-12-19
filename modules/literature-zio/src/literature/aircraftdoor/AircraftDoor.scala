package literature.aircraftdoor

import language.experimental.captureChecking

import literature.Run
import reactors.cap.*

/* Lohstroh et al., "Reactors: A Deterministic Model for Composable Reactive Systems", CyPhy 2019,
 * and TECS 2024, Sec. 1 and 6.1; LF blog "Consistency with decentralized coordination"
 * (2025-10-14), the `AircraftDoor` program. */

/** The pilot presses "open" at `at`. */
final class Cockpit(at: Duration) extends Reactor:
  val open: Output[Boolean]^ = output[Boolean]
  val press: Timer^ = timer(at)
  reaction(press).effects(open)(open.set(true))

/** Checks the porthole camera for the ramp, which takes `visionTime` of physical time, and reports
  * at the same tag.
  */
final class Camera(visionTime: Duration) extends Reactor:
  val checkRamp: Input[Boolean]^ = input[Boolean]
  val rampPresent: Output[Boolean]^ = output[Boolean]
  reaction(checkRamp).effects(rampPresent).withPhysicalTime {
    sleep(visionTime)
    rampPresent.set(true)
  }

/** Two services. `disarm` is declared first, so at one tag it runs before `open`. Opening an armed
  * door deploys the escape slide. The `tardy` handlers run for a message that came after the door
  * had passed its tag.
  */
final class Door extends Reactor:
  val open: Input[Boolean]^ = input[Boolean]
  val disarm: Input[Boolean]^ = input[Boolean]
  val log: Output[String]^ = output[String]
  val disarmed: State.Of[Boolean, this.type]^ = state(false)
  reaction(disarm)
    .effects(log)
    .writes(disarmed) {
      disarmed.set(disarm.get)
      log.set(if disarm.get then "Door disarmed" else "Door armed")
    }
    .tardy(log.set("STP violation on disarm"))
  reaction(open)
    .effects(log)
    .reads(disarmed) {
      log.set(if disarmed.get then "Door open" else "Door open: ESCAPE SLIDE DEPLOYED")
    }
    .tardy(log.set("STP violation on open"))

/** Three federates with decentralized coordination. `maxwait`: how long the door waits for its
  * inputs at a tag before it assumes they are absent. `None` is LF `@maxwait(forever)`.
  */
final class AircraftDoor(visionTime: Duration, maxwait: Option[Duration])
    extends Federation(Coordination.Decentralized):
  val c: Federate[Cockpit] = federate[Cockpit](Cockpit(100.ms))
  val v: Federate[Camera] = federate[Camera](Camera(visionTime))
  val d: Federate[Door] = federate[Door](Door(), maxwait = maxwait)
  link(c.out(_.open), d.in(_.open))
  link(c.out(_.open), v.in(_.checkRamp))
  link(v.out(_.rampPresent), d.in(_.disarm))

@main def aircraftDoorMain(): Unit =
  Run.print(Run.federation(AircraftDoor(50.ms, maxwait = None), 1.sec))
  Run.print(Run.federation(AircraftDoor(50.ms, maxwait = Some(10.ms)), 1.sec))
