package literature.traindoor

import literature.Run
import reactors.*
import reactors.cap.Program

class TrainDoorSuite extends munit.FunSuite:

  // Warm the JVM first: a cold first tag can be later than the 48 ms deadline.
  override def beforeAll(): Unit =
    val m = TrainDoorWithDeadlines()
    val _ = Run.interactive(m, 2.sec) { run =>
      run.schedule(Program.actionOf(m.controller.command), Command.Go)
      Thread.sleep(100)
      run.stop()
    }

  /** Runs `main`, sends go and then stop 200 ms later, returns all `log` events. */
  private def play(
      main: reactors.cap.Reactor,
      command: reactors.cap.PhysicalAction[Command]
  ): Vector[(Tag, String)] =
    val r = Run.interactive(main, 5.sec) { run =>
      run.schedule(Program.actionOf(command), Command.Go)
      Thread.sleep(200)
      run.schedule(Program.actionOf(command), Command.Stop)
      Thread.sleep(200)
      run.stop()
    }
    r.trace.flatMap(e =>
      e.writes.collect { case (p, s: String) if p.endsWith(".log") => e.tag -> s }
    )

  test("simplest: door and train react at one tag, so their order is only logical") {
    val m = TrainDoorSimplest()
    val log = play(m, m.controller.command)
    assertEquals(
      log.map(_._2),
      Vector("Door locked.", "Train moving.", "Door unlocked.", "Train stopped.")
    )
    assertEquals(log(0)._1, log(1)._1)
    assertEquals(log(2)._1, log(3)._1)
  }

  test("with after and deadlines: lock, 51 ms, move; stop, 51 ms, unlock") {
    val m = TrainDoorWithDeadlines()
    val log = play(m, m.controller.command)
    assertEquals(
      log.map(_._2),
      Vector("Locking the door.", "Train moving.", "Train stopped.", "Door unlocked.")
    )
    def gap(i: Int) = log(i + 1)._1.time - log(i)._1.time
    assertEquals(gap(0), 51.ms.toNanos)
    assertEquals(gap(2), 51.ms.toNanos)
  }
