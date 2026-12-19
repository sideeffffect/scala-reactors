package literature.causality

import literature.Run
import reactors.*
import reactors.cap.Program

class CausalitySuite extends munit.FunSuite:

  test("the cycle is a causality loop: assembly rejects it before it runs") {
    val e = intercept[AssemblyError](Assembly.of(Program.coreOf(loop)))
    val path = "main.a.reaction_1 -> main.b.reaction_1 -> main.b.reaction_2 -> main.a.reaction_1"
    assert(e.getMessage.contains(s"causality loop: $path"), e.getMessage)
  }

  test("after 0 breaks the loop: b sees the value one microstep later") {
    val r = Run.fast(delayed, 1.sec)
    assertEquals(r.valuesOf("main.b.log"), Vector(Tag(0, 1) -> 2))
  }

  test("startup reaction first breaks the loop without delay: b sees the value at once") {
    val r = Run.fast(reordered, 1.sec)
    assertEquals(r.valuesOf("main.b.log"), Vector(Tag(0, 0) -> 2))
  }
