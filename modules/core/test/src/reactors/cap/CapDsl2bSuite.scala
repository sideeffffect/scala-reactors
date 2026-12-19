package reactors.cap

import reactors.{Assembly, AssemblyError, RunConfig, RunResult, ms}
import reactors.cap.CapPrograms2b.*

/** Phase 2b on the core engine: split views, banks, `par` and the level-parallel assembly,
  * mutations, the frozen program.
  */
class CapDsl2bSuite extends munit.FunSuite:
  private def run(r: Reactor, timeout: Int): RunResult =
    CapRun(r, RunConfig(fast = true, timeout = Some(timeout.ms)))

  private def values(res: RunResult, port: String): Vector[(Long, Any)] =
    res.valuesOf(port).map((t, v) => (t.time / 1000000L, v))

  private def levels(r: Reactor, cls: String): Vector[Int] =
    Assembly.of(Program.of(r).root).reactions.filter(_.reaction.owner.className == cls).map(_.level)

  test("split multiport: one reaction per channel, all on one level") {
    val res = run(FanIn(), 2)
    assertEquals(values(res, "main.s.out"), Vector(0L -> 111, 1L -> 222, 2L -> 333))
    assertEquals(levels(FanIn(), "Fan").distinct.size, 1)
  }

  test("bank with split input views and a whole output view") {
    val res = run(Farm(), 2)
    assertEquals(values(res, "main.got").map(_._2), Vector("2,4", "4,8", "6,12"))
    assertEquals(levels(Farm(), "Farm").distinct.size, 2) // feeders on one level, then `got`
  }

  test("independent reactions of one reactor share a level without `par`") {
    assertEquals(levels(Quad(10), "Quad").distinct.size, 1)
    val res = run(Quad(10), 1)
    assertEquals(values(res, "main.o3").size, 2)
  }

  test("reactions that share state keep their order") {
    assertEquals(levels(Shared(), "Shared").distinct.size, 2)
    assertEquals(values(run(Shared(), 1), "main.b").map(_._2), Vector(10, 20))
  }

  test("par without separation checking: the assembly rejects an overlap") {
    val e = intercept[AssemblyError](Assembly.of(Program.of(CapPrograms.BadPar()).root))
    assert(e.getMessage.contains("par:"), e.getMessage)
    assert(e.getMessage.contains("not separate"), e.getMessage)
  }

  test("mutations: create and connect at startup, delete a declared child") {
    val res = run(Spawner(), 3)
    assertEquals(values(res, "main.relay.out"), Vector(0L -> 4, 1L -> 8, 2L -> 12, 3L -> 16))
    assertEquals(values(res, "main.old.out"), Vector.empty)
  }

  test("a bank port has one view") {
    val e = intercept[reactors.ReactorError](Program.of(TwoViews()).root)
    assert(e.getMessage.contains("already has a view"), e.getMessage)
  }

  test("split checks the width") {
    val e = intercept[reactors.ReactorError](Program.of(BadSplit()).root)
    assert(e.getMessage.contains("split2 needs width 2"), e.getMessage)
  }
