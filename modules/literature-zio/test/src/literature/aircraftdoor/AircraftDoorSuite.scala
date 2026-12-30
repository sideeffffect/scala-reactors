package literature.aircraftdoor

import literature.Run
import reactors.*

class AircraftDoorSuite extends munit.FunSuite:

  private val press = Tag(100.ms.toNanos, 0)

  test("maxwait forever: the door waits for the camera; disarm runs before open at one tag") {
    val r = Run.federation(AircraftDoor(maxwait = None), 1.sec, AircraftDoorCosts.vision(50.ms))
    assertEquals(r.valuesOf("main.d.log"), Vector(press -> "Door disarmed", press -> "Door open"))
  }

  test("maxwait 10 ms < vision time 50 ms: the door opens armed, the disarm comes too late") {
    val r =
      Run.federation(AircraftDoor(maxwait = Some(10.ms)), 1.sec, AircraftDoorCosts.vision(50.ms))
    val log = r.valuesOf("main.d.log")
    assertEquals(
      log.map(_._2),
      Vector("Door open: ESCAPE SLIDE DEPLOYED", "STP violation on disarm")
    )
    assertEquals(log.head._1, press)
  }
