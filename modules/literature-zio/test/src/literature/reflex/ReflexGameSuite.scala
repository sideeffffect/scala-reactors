package literature.reflex

import literature.Run
import reactors.*
import reactors.cap.Program

class ReflexGameSuite extends munit.FunSuite:

  // Prompts come 100 to 200 ms after startup or after a response; a bot presses every 400 ms. The
  // margins are wide: under load, a key from the test thread can arrive 100 ms late.
  private val gap = 400
  private def game() = ReflexGame(100.ms, 200.ms, stdin = false)

  test("a key before the first prompt is cheating: the game stops") {
    val g = ReflexGame(2.sec, 3.sec, stdin = false)
    val r =
      Run.interactive(g, 5.sec, seed = 7)(run => run.schedule(Program.actionOf(g.u.key), '\n'))
    assertEquals(r.valuesOf("main.g.log").map(_._2), Vector("YOU CHEATED!", "No attempts."))
  }

  test("three rounds: each response time is the logical time from prompt to key") {
    val g = game()
    val r = Run.interactive(g, 5.sec, seed = 7) { run =>
      for _ <- 1 to 3 do
        Thread.sleep(gap)
        run.schedule(Program.actionOf(g.u.key), '\n')
      run.schedule(Program.actionOf(g.u.key), Eof)
    }
    val log = r.valuesOf("main.g.log")
    val prompts = log.collect { case (t, s: String) if s.endsWith("Hit Return or Enter!") => t }
    val responses = log.collect { case (t, s: String) if s.startsWith("Response time") => t -> s }
    assertEquals(prompts.size, 3)
    assertEquals(responses.size, 3)
    // Each response is reported at the key's tag and measures the distance to its prompt.
    val ms = prompts.zip(responses).map { case (p, (k, s)) =>
      val d = (k.time - p.time) / 1000000
      assert(d > 0, s"prompt $p before key $k")
      assertEquals(s, s"Response time in milliseconds: $d")
      d
    }
    assertEquals(log.last._2, s"Average response time: ${ms.sum / 3}")
  }

  test("prompts are reproducible: the same seed gives the same first prompt delay") {
    def firstPrompt(): Tag =
      val g = game()
      Run
        .interactive(g, 5.sec, seed = 7) { run =>
          Thread.sleep(gap)
          run.schedule(Program.actionOf(g.u.key), Eof)
        }
        .valuesOf("main.g.log")
        .head
        ._1
    assertEquals(firstPrompt(), firstPrompt())
  }
