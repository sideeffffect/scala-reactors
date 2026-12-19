package literature

import reactors.*

/** Every example program assembles with no errors and no warnings. A width mismatch is a warning
  * (as in lfc): its extra channels stay unconnected. `Assembly.of` fails on any warning not
  * allowed.
  */
class AssemblySuite extends munit.FunSuite:

  private val programs: Vector[(String, () => Reactor)] = Vector(
    "relay.Composite" -> (() => relay.Composite()),
    "relay.SwappedComposite" -> (() => relay.SwappedComposite()),
    "bank.Simple" -> (() => bank.Simple()),
    "bank.WithProxy" -> (() => bank.WithProxy()),
    "simultaneity.Simultaneity" -> (() => simultaneity.Simultaneity()),
    "simultaneity.Microsteps" -> (() => simultaneity.Microsteps()),
    "simultaneity.NotSimultaneous" -> (() => simultaneity.NotSimultaneous()),
    "causality.delayed" -> (() => causality.delayed),
    "causality.reordered" -> (() => causality.reordered),
    "modal.ModalActions" -> (() => modal.ModalActions()),
    "bully.HeartbeatBully" -> (() => bully.HeartbeatBully()),
    "reflex.ReflexGame" -> (() => reflex.ReflexGame(1.sec, 2.sec, 7, false)),
    "deadlines.DeadlineTest" -> (() => deadlines.DeadlineTest()),
    "deadlines.PeriodicDeadline" -> (() => deadlines.PeriodicDeadline(500.ms, 2.sec)),
    "traindoor.TrainDoorSimplest" -> (() => traindoor.TrainDoorSimplest()),
    "traindoor.TrainDoorWithDeadlines" -> (() => traindoor.TrainDoorWithDeadlines()),
    "watchdog.WatchdogDemo" -> (() => watchdog.WatchdogDemo()),
    "cal.Cal" -> (() => cal.Cal(1.sec, Some(50.ms))),
    "aircraftdoor.AircraftDoor" -> (() => aircraftdoor.AircraftDoor(50.ms, None))
  ) ++ carbrake.Wiring.values.map(w =>
    s"carbrake.CarBrake($w)" -> (() => carbrake.CarBrake(w, Vector(100.ms)))
  )

  programs.foreach { (name, make) =>
    test(s"$name assembles without warnings") {
      assertEquals(Assembly.of(make()).warnings, Vector.empty[AssemblyWarning])
    }
  }

  test("a width mismatch fails assembly") {
    final class Pair extends Reactor:
      val out = multiOutput[Int](2)
    final class Triple extends Reactor:
      val in = multiInput[Int](3)
    final class Main extends Reactor:
      val p = child(Pair())
      val t = child(Triple())
      connect(p.out, t.in)
    assertEquals(Assembly.lenient(Main()).warnings.size, 1)
    intercept[AssemblyError](Assembly.of(Main()))
  }

  test("the causality loop does not assemble") {
    intercept[AssemblyError](Assembly.of(causality.loop))
  }
