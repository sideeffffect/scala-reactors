package reactors.cap

import reactors.{IoDriver, RunConfig, RunResult, ms}
import reactors.cap.CapPrograms.*

/** Programs in the capability DSL run on the core engine. */
class CapDslSuite extends munit.FunSuite:
  private def run(r: Reactor, timeout: Int, io: IoDriver = IoDriver.Default): RunResult =
    CapRun(r, RunConfig(fast = true, timeout = Some(timeout.ms), io = io))

  private def values(res: RunResult, port: String): Vector[(Long, Any)] =
    res.valuesOf(port).map((t, v) => (t.time / 1000000L, v))

  test("timer, state, child, connection, helper, uses[Io]") {
    val io = IoDriver.Recording()
    val res = run(Pipeline(), 25, io)
    assertEquals(values(res, "main.c.out"), Vector(0L -> 1, 10L -> 2, 20L -> 3))
    assertEquals(
      values(res, "main.shown"),
      Vector(0L -> "<2>", 10L -> "<4>", 20L -> "<6>", 20L -> "<-3>")
    )
    assertEquals(io.output, "2\n4\n6\n-3\n")
  }

  test("logical action with delay, source port, uses[Rng] is seeded") {
    val res = run(Delays(), 12)
    assertEquals(values(res, "main.out"), Vector(2L -> 100, 7L -> 105, 12L -> 110))
    val r1 = values(res, "main.r")
    assertEquals(r1.size, 3)
    assertEquals(values(run(Delays(), 12), "main.r"), r1)
  }

  test("modes: reset and history transitions") {
    val res = run(Modal(), 5)
    assertEquals(
      values(res, "main.out").map(_._2),
      Vector("up1", "up2", "down2", "up3", "up4", "down4")
    )
  }

  test("a declared checked exception is a fault for the supervisor") {
    val res = run(Supervised(), 3)
    assert(values(res, "main.faults").nonEmpty, res.trace.mkString("\n"))
  }

  test("mutable messages: give consumes, take copies") {
    val res = run(Arrays(), 1)
    assertEquals(values(res, "main.k.sum"), Vector(0L -> 33))
  }

  test("physical time, deadline and watchdog") {
    val res = run(Timing(), 5)
    val out = values(res, "main.out").map(_._2)
    assert(out.contains("ok"), out.toString)
    assert(out.contains("wd1"), out.toString)
  }

  test("the reactor's core has the user's class name") {
    assertEquals(Program.of(Pipeline()).root.className, "Pipeline")
  }
