package literature.cal

import literature.Run
import reactors.*

/* CAL.lf with its times ×4 (latency 140 ms, deadline 120 ms, tolerance 800 ms), a 1 s period and
 * a 2 s timeout. The deadline then has 120 ms of slack for physical jitter: a cold JVM handles the
 * first tag of a federation about 30 ms late (measured: 31 ms cold, 3 ms warm). */
class CalSuite extends munit.FunSuite:

  private def cal(tolerance: Option[Duration]) = Cal(1.sec, tolerance, deadline = 120.ms)
  private val latency = CalCosts.latency(140.ms)
  private def at(ms: Int) = Tag(ms.ms.toNanos, 0)

  // The first federation run in a JVM loads and compiles the code; it takes that cost.
  override def beforeAll(): Unit =
    val _ = Run.federation(Cal(100.ms, Some(200.ms)), 300.ms, CalCosts.latency())

  test("L = 140 ms <= C + A = 800 ms + 120 ms: the deadline is always met") {
    val r = Run.federation(cal(Some(800.ms)), 2.sec, latency)
    val expected = Vector(
      at(0) -> "in2=1",
      at(800) -> "in1=1",
      at(1000) -> "in2=2",
      at(1800) -> "in1=2",
      at(2000) -> "in2=3"
    )
    assertEquals(r.valuesOf("main.a.log"), expected)
  }

  test("no tolerance for inconsistency: in1 comes first at each tag, so in2 misses its deadline") {
    // The in2 reaction waits for in1, which waits for the 140 ms of processing: lag >= 140 ms.
    val r = Run.federation(cal(None), 2.sec, latency)
    val expected = (0 to 2).toVector.flatMap { k =>
      Vector(
        at(k * 1000) -> s"in1=${k + 1}",
        at(k * 1000) -> s"in2=${k + 1} PANIC: deadline violated"
      )
    }
    assertEquals(r.valuesOf("main.a.log"), expected)
  }
