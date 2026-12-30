package literature.bank

import literature.Run
import reactors.*

class BankSuite extends munit.FunSuite:

  test("Fig. 2a: deposit at 1 s, withdrawal at 2 s is granted") {
    val r = Run.fast(Simple(), 10.sec)
    assertEquals(
      r.valuesOf("main.account.log"),
      Vector(
        Tag(1.sec.toNanos, 0) -> (20.0, true, 20.0),
        Tag(2.sec.toNanos, 0) -> (-10.0, true, 10.0)
      )
    )
  }

  test("Fig. 2c: a 2 s proxy moves the deposit to 3 s, so the withdrawal is denied") {
    val r = Run.fast(WithProxy(), 10.sec)
    assertEquals(
      r.valuesOf("main.account.log"),
      Vector(
        Tag(2.sec.toNanos, 0) -> (-10.0, false, 0.0),
        Tag(3.sec.toNanos, 0) -> (20.0, true, 20.0)
      )
    )
  }

  test("the outcome does not depend on physical time: real time gives the same trace") {
    // Scaled down: the same program with milliseconds instead of seconds.
    val fast = Run.fast(literature.SuiteReactors.SmallBank(), 1.sec)
    val real = Run.realTime(literature.SuiteReactors.SmallBank(), 1.sec)
    assertEquals(real.trace, fast.trace)
  }
