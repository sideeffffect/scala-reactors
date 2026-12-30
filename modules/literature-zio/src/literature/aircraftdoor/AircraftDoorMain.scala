package literature.aircraftdoor

import literature.Run
import reactors.*

object AircraftDoorCosts:
  /** The camera's vision algorithm takes `visionTime` of physical time (LF: `lf_sleep`). */
  def vision(visionTime: Duration): BodyTime = Run.costs("main.v.vision" -> visionTime)

@main def aircraftDoorMain(): Unit =
  Run.print(Run.federation(AircraftDoor(maxwait = None), 1.sec, AircraftDoorCosts.vision(50.ms)))
  Run.print(
    Run.federation(AircraftDoor(maxwait = Some(10.ms)), 1.sec, AircraftDoorCosts.vision(50.ms))
  )
