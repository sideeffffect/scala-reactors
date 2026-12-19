package literature.relay

import literature.Run
import reactors.*

class RelaySuite extends munit.FunSuite:

  test("doubling happens before incrementing: the count is always 3") {
    val r = Run.fast(Composite(), 1.sec)
    assertEquals(r.valuesOf("main.x.log"), Vector(Tag(0, 0) -> 3))
  }

  test("the same result with 4 workers, in 50 runs") {
    val results =
      (1 to 50).map(_ => Run.fast(Composite(), 1.sec, workers = 4).valuesOf("main.x.log"))
    assertEquals(results.distinct, Vector(Vector(Tag(0, 0) -> 3)))
  }

  test("swapping the reactions in X swaps the order: inc first, then dbl gives 4") {
    val r = Run.fast(SwappedComposite(), 1.sec)
    assertEquals(r.valuesOf("main.x.log"), Vector(Tag(0, 0) -> 2, Tag(0, 0) -> 4))
  }
