package crosscheck

import cats.effect.unsafe.implicits.global
import reactors.{IoDriver, RunConfig, RunResult, ms}
import reactors.cap.{CapRun, Program, Reactor}
import reactors.cap.CapPrograms.*
import reactors.cap.CapPrograms2b.{Farm, FanIn, Quad, Spawner}
import _root_.zio.blocks.async.*

/** Programs in the capability DSL run on both runtime families and on the test engine driver, with
  * the same port values.
  */
class CapDslRuntimeSuite extends munit.FunSuite:
  private def cfg(timeout: Int, io: IoDriver, workers: Int = 1) =
    RunConfig(fast = true, timeout = Some(timeout.ms), io = io, workers = workers)

  private def values(res: RunResult, ports: Seq[String]): Seq[Vector[(Long, Any)]] =
    ports.map(p => res.valuesOf(p).map((t, v) => (t.time, v)))

  private def agree(make: () => Reactor, timeout: Int, ports: String*): Unit =
    agreeOn(make, timeout, 1, ports*)

  private def agreeOn(make: () => Reactor, timeout: Int, workers: Int, ports: String*): Unit =
    val (i0, i1, i2) = (IoDriver.Recording(), IoDriver.Recording(), IoDriver.Recording())
    val base = CapRun(make(), cfg(timeout, i0))
    val tl = reactors.typelevel.Runtime
      .run(Program.of(make()).root, cfg(timeout, i1, workers))
      .unsafeRunSync()
    val zi = reactors.zio.Runtime.run(Program.of(make()).root, cfg(timeout, i2, workers)).block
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

  // Phase 2b: reactions that the assembly proves separate share a level and may run in parallel.
  // Results must not depend on the number of workers.
  for w <- Seq(1, 4) do
    test(s"split multiport and par, $w workers") {
      agreeOn(() => FanIn(), 5, w, "main.s.out")
    }
    test(s"bank with split views, $w workers") {
      agreeOn(() => Farm(), 5, w, "main.got")
    }
    test(s"level-parallel independent reactions, $w workers") {
      agreeOn(() => Quad(20_000), 20, w, "main.o0", "main.o1", "main.o2", "main.o3")
    }
    test(s"mutations: create, connect, delete, $w workers") {
      agreeOn(() => Spawner(), 5, w, "main.relay.out")
    }
