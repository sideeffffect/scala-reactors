package literature.watchdog

import literature.Run
import reactors.*

class WatchdogSuite extends munit.FunSuite:

  private def at(ms: Int) = Tag(ms.ms.toNanos, 0)

  // Inputs 4 and 8 come 300 ms late in physical time: deadline 250 ms, so 50 ms of slack. The
  // on-time inputs have 250 ms of slack.
  private lazy val run = Run.federation(WatchdogDemo(), 5.sec, WatchdogDemoCosts.slowSource)

  test("the slow inputs are late and ignored") {
    assertEquals(
      run.valuesOf("main.w.log").filter(_._2.toString.startsWith("late")),
      Vector(at(2000) -> "late input 4, ignored", at(4000) -> "late input 8, ignored")
    )
  }

  test("the watchdog fills each gap at its expiration: 750 ms after the last good input") {
    assertEquals(
      run.valuesOf("main.w.log").filter(_._2.toString.startsWith("watchdog")),
      Vector(
        at(1500 + 750) -> "watchdog expired: backup output 4",
        at(3500 + 750) -> "watchdog expired: backup output 8"
      )
    )
  }

  test("the checker sees 1 to 10 in order, the backups at their logical times") {
    val expected = (1 to 10).toVector.map { v =>
      val t = if v % 4 == 0 then (v - 1) * 500 + 750 else v * 500
      at(t) -> (v, true)
    }
    assertEquals(run.valuesOf("main.c.log"), expected)
  }
