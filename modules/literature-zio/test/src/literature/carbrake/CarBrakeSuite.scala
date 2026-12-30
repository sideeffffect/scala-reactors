package literature.carbrake

import literature.Run
import reactors.*

/* The source times ×10, so that each deadline has at least 30 ms of slack for physical jitter:
 * frames every 330 ms from 200 ms, analysis 100 ms, pedal deadline 30 ms, automatic deadline 250 ms,
 * after 200 ms. */
class CarBrakeSuite extends munit.FunSuite:

  private val tm = Timing.source.scaled(10)
  private def frame(k: Int): Int = 200 + 330 * k

  // The pedal is pressed 10 ms into the analysis of frames 1, 2 and 3.
  private val presses = Vector(1, 2, 3).map(k => (frame(k) + 10).ms)

  private def log(w: Wiring): Vector[(Tag, String)] =
    Run
      .federation(CarBrake(w, pedalPresses(presses), tm), 1500.ms, CarBrakeCosts.analysis(tm))
      .valuesOf("main.braking.log")
      .map((t, v) => t -> v.toString)

  private def at(ms: Int) = Tag(ms.ms.toNanos, 0)

  test("-> (consistent): braking waits for the frame analysis, every pedal deadline is missed") {
    // Lag of each press: at least the 90 ms left of the analysis > 30 ms (slack 60 ms).
    val l = log(Wiring.Logical)
    assertEquals(
      l.filter(_._2.startsWith("manual")).map(_._2),
      Vector.fill(3)("manual: DEADLINE MISSED")
    )
    assertEquals(l.filter(_._2.startsWith("automatic")), Vector(at(frame(0)) -> "automatic"))
  }

  test("-> after 200 ms: braking never waits for the analysis; deterministic automatic tag") {
    // Lag of each press: no wait for vision, so < 30 ms (slack 30 ms).
    val l = log(Wiring.After)
    assertEquals(l.filter(_._2.startsWith("manual")).map(_._2), Vector.fill(3)("manual"))
    assertEquals(l.filter(_._2.startsWith("automatic")), Vector(at(frame(0) + 200) -> "automatic"))
  }

  test("~> (available): the automatic brake gets its tag from physical arrival") {
    val l = log(Wiring.Physical)
    assertEquals(l.filter(_._2.startsWith("manual")).map(_._2), Vector.fill(3)("manual"))
    val auto = l.filter(_._2.startsWith("automatic"))
    assertEquals(auto.map(_._2), Vector("automatic"), "the automatic deadline is met")
    // Frame 0 is at 200 ms and its analysis takes 100 ms of physical time.
    assert(auto.head._1.time >= (frame(0) + 100).ms.toNanos, auto.toString)
  }
