package literature.deadlines

import literature.Run
import reactors.*

/* A deadline is a property of physical time, so these tests keep a margin of at least 100 ms (times
 * are scaled up from the sources; each test says how): on a cold or loaded JVM, the first tag of a
 * run can be tens of milliseconds late (wiki/scala/implementation-gotchas.md, "JVM warm-up"). */
class DeadlinesSuite extends munit.FunSuite:

  // Tag (0, 0) of the first run races with JVM startup: when all suites start at once, it was
  // handled more than 100 ms late (12 cold JVMs on 16 cores). A first run takes that cost. Each
  // program warms up on its own path: the first PeriodicDeadline run (3 workers, LevelPool) began
  // tag (0, 0) 74 ms late on an idle machine and 247 ms late under load, after DeadlineTest ran.
  override def beforeAll(): Unit =
    val _ = Run.realTime(DeadlineTest(), 1.sec, bodyTime = DeadlineTestCosts.work())
    val _ = Run.realTime(
      PeriodicDeadline(period.ms, startup.ms, 100.ms),
      1600.ms,
      workers = 3,
      bodyTime = PeriodicDeadlineCosts.startup(startup.ms)
    )

  // PeriodicDeadline: period 200 ms, startup 600 ms, deadline 100 ms, timeout 1.6 s.
  private val period = 200
  private val startup = 600

  // Handbook times ×10: deadline 100 ms, work 200 ms.
  private def handbook() = DeadlineTest(deadline = 100.ms)
  private val work = DeadlineTestCosts.work(200.ms)

  test("handbook: the first input meets the deadline, the second is late by the work") {
    // First input: met if tag (0, 0) starts less than 100 ms late. Second input: its value is
    // known only after the 200 ms of work, so it is late by at least 100 ms.
    val r = Run.realTime(handbook(), 5.sec, bodyTime = work)
    assertEquals(
      r.valuesOf("main.d.log"),
      Vector(Tag(0, 0) -> "Normal reaction.", Tag(0, 1) -> "Deadline violation detected.")
    )
    assertEquals(
      r.valuesOf("main.log"),
      Vector(Tag(0, 1) -> "Deadline reactor produced an output.")
    )
  }

  test("PeriodicDeadline: only the naive chain misses, and only for tags before startup ends") {
    val r =
      Run.realTime(
        PeriodicDeadline(period.ms, startup.ms, 100.ms),
        1600.ms,
        workers = 3,
        bodyTime = PeriodicDeadlineCosts.startup(startup.ms)
      )
    def met(a: String) = r.valuesOf(s"main.$a.log").map((t, ok) => t.time / 1000000 -> ok)
    // Tags 0, 200, 400 are handled at about 600 ms: lag 600, 400, 200 ms > 100 ms (slack 100 ms).
    // From 600 ms on the chain keeps up: lag < 100 ms (slack 100 ms).
    assertEquals(
      met("a1"),
      (0 to 8).toVector.map(k => (k * period).toLong -> (k * period >= startup))
    )
    assertEquals(met("a2").map(_._2).distinct, Vector(true), "offset sensor")
    assertEquals(met("a2").head._1, startup.toLong, "offset sensor starts at the offset")
    assertEquals(met("a3").map(_._2).distinct, Vector(true), "startup sensor")
    assert(met("a3").head._1 >= startup, "startup sensor starts when startup is over")
  }
