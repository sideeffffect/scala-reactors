package reactors.capports

import reactors.{Assembly, RunResult, ms}

/** The capability-style reactors run on the core engine. */
class CapPortsSuite extends munit.FunSuite:

  private def values(r: RunResult, fqn: String): Vector[(Long, Any)] =
    r.valuesOf(fqn).map((t, v) => (t.time / 1_000_000L, v))

  test("counter, doubler and printer run as a pipeline") {
    val r = Run(CapPipeline(), 3.ms)
    assertEquals(
      values(r, "main.p.line"),
      Vector(0L -> "got 2", 1L -> "got 4", 2L -> "got 6", 3L -> "got 8")
    )
  }

  test("a logical action and state echo an input one millisecond later") {
    val r = Run(EchoDriver(), 5.ms)
    assertEquals(values(r, "main.e.out"), Vector(1L -> 11))
    assertEquals(values(r, "main.result"), Vector(1L -> 1101))
  }

  test("the engine gets the declared triggers and effects") {
    val asm = Assembly.of(CapReactor.toReactor(CapPipeline()))
    val doubler = asm.reactions.map(_.reaction).find(_.fqn == "main.d.reaction_1").get
    assertEquals(doubler.triggers.map(_.toString), Vector("main.d.in"))
    assertEquals(doubler.effects.map(_.toString), Vector("main.d.out"))
    // The levels come from the declarations: counter, doubler, printer in order.
    val levels = asm.reactions.map(i => i.reaction.fqn -> i.level).toMap
    assert(levels("main.c.reaction_1") < levels("main.d.reaction_1"))
    assert(levels("main.d.reaction_1") < levels("main.p.reaction_1"))
  }
