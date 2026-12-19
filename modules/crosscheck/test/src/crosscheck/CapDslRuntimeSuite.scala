package crosscheck

import cats.effect.unsafe.implicits.global
import reactors.{IoDriver, RunConfig, RunResult, ms}
import reactors.cap.{CapRun, Reactor}
import reactors.cap.CapPrograms.*
import _root_.zio.blocks.async.*

/** Programs in the capability DSL run on both runtime families and on the test engine driver, with
  * the same port values.
  */
class CapDslRuntimeSuite extends munit.FunSuite:
  private def cfg(timeout: Int, io: IoDriver) =
    RunConfig(fast = true, timeout = Some(timeout.ms), io = io)

  private def values(res: RunResult, ports: Seq[String]): Seq[Vector[(Long, Any)]] =
    ports.map(p => res.valuesOf(p).map((t, v) => (t.time, v)))

  private def agree(make: () => Reactor, timeout: Int, ports: String*): Unit =
    val (i0, i1, i2) = (IoDriver.Recording(), IoDriver.Recording(), IoDriver.Recording())
    val base = CapRun(make(), cfg(timeout, i0))
    val tl =
      reactors.typelevel.Runtime.run(Reactor.toCore(make()), cfg(timeout, i1)).unsafeRunSync()
    val zi = reactors.zio.Runtime.run(Reactor.toCore(make()), cfg(timeout, i2)).block
    val expected = values(base, ports)
    assert(expected.forall(_.nonEmpty), s"no values on $ports")
    assertEquals(values(tl, ports), expected, "typelevel")
    assertEquals(values(zi, ports), expected, "zio")
    assertEquals(i1.output, i0.output, "typelevel I/O")
    assertEquals(i2.output, i0.output, "zio I/O")

  test("pipeline: timer, child, connection, state, uses[Io]") {
    agree(() => Pipeline(), 25, "main.c.out", "main.shown")
  }

  test("logical action, source port, seeded uses[Rng]") {
    agree(() => Delays(), 12, "main.out", "main.r")
  }

  test("modes") {
    agree(() => Modal(), 5, "main.out")
  }

  test("mutable messages") {
    agree(() => Arrays(), 1, "main.k.sum")
  }
