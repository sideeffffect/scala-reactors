package literature.simultaneity

import literature.Run
import reactors.*

class SimultaneitySuite extends munit.FunSuite:

  test("the sink reacts once per tag; in2 is present at every second tag") {
    val r = Run.fast(Simultaneity(), 1.sec)
    val expected = (0 to 10).toVector.map { k =>
      Tag((k * 100).ms.toNanos, 0) -> (Some(k), Option.when(k % 2 == 0)(k / 2))
    }
    assertEquals(r.valuesOf("main.s.log"), expected)
  }

  test("zero-delay schedules advance the microstep only: five reactions at time 0") {
    val r = Run.fast(Microsteps(), 1.sec)
    assertEquals(r.valuesOf("main.log"), Vector.tabulate(5)(m => Tag(0, m.toLong) -> (m + 1)))
    // Starvation: shutdown runs one microstep after the last event.
    assertEquals(r.finalTag, Tag(0, 5))
  }

  test("x and y at the same time but one microstep apart are never present together") {
    val r = Run.fast(NotSimultaneous(), 1.sec)
    assertEquals(r.valuesOf("main.d.log"), Vector(Tag(0, 0) -> "x", Tag(0, 1) -> "y"))
  }
