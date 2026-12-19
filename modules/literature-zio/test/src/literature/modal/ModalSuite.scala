package literature.modal

import literature.Run
import reactors.*

class ModalSuite extends munit.FunSuite:

  private def at(ms: Int, micro: Int = 0) = Tag(ms.ms.toNanos, micro.toLong)

  /** The trace of `ModalActions.lf` (lfc test suite), as (tag, event). */
  private val expected = Vector(
    at(0) -> "a1 scheduled",
    at(500) -> "a1 executed",
    at(750) -> "a1 scheduled",
    at(1000) -> "switch to Two (reset)",
    at(1000, 1) -> "a2 scheduled",
    at(1500) -> "a2 executed",
    at(1750) -> "a2 scheduled",
    at(2000) -> "switch to One (history)",
    // History: the action scheduled at 750 had 250 ms left when One was left at 1000.
    at(2250) -> "a1 executed",
    // History: the timer of One had 500 ms left (next at 1500).
    at(2500) -> "a1 scheduled",
    at(3000) -> "a1 executed",
    at(3000) -> "switch to Two (reset)",
    // Reset: the pending a2 (scheduled at 1750) is dropped and the timer restarts.
    at(3000, 1) -> "a2 scheduled",
    at(3500) -> "a2 executed",
    at(3750) -> "a2 scheduled",
    at(4000) -> "switch to One (history)"
  )

  test("reset restarts the mode's local time; history resumes it (lfc ModalActions trace)") {
    val r = Run.fast(ModalActions(), 4.sec)
    assertEquals(r.valuesOf("main.modal.log"), expected)
  }
