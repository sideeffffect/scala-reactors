package literature.reflex

import literature.Run
import reactors.*

import scala.util.Random

/* Lohstroh et al., TECS 2021, Sec. 3.6, Fig. 10-11; LF playground `reflex-game/ReflexGame.lf`
 * (Edward A. Lee, Marten Lohstroh), after Berry and Gonthier's Esterel version (1992). */

/** The key that ends the game: Control-D. */
val Eof: Char = '\u0004'

/** Prompts at random times: at least `minTime`, less than `maxTime` after startup or `another`. */
final class RandomSource(minTime: Duration, maxTime: Duration, seed: Long) extends Reactor:
  val another = input[Int]
  val out = output[Int]
  val prompt = logicalAction[Unit](minDelay = minTime)
  val count = state(0)
  val rng = state(Random(seed))

  private def additional(using ReactionContext): Duration =
    Duration.nanos(rng.get.nextLong((maxTime - minTime).toNanos))

  reaction(startup).effects(prompt)(prompt.schedule((), additional))
  reaction(prompt).effects(out) {
    count.update(_ + 1)
    out.set(count.get)
  }
  reaction(another).effects(prompt)(prompt.schedule((), additional))

/** Turns key presses into events. A physical action gets its tag from the physical clock when it is
  * scheduled: this is where the outside world enters logical time. With `stdin`, a thread reads the
  * keyboard; otherwise someone outside schedules `key` (see [[reactors.zio.Running.schedule]]).
  */
final class User(stdin: Boolean) extends Reactor:
  val out = output[Char]
  val key = physicalAction[Char]()
  reaction(startup) {
    if stdin then
      val h = key.handle
      val t = Thread(() =>
        // Reads until end of input, then reports it once.
        Iterator.continually(System.in.read()).takeWhile(_ >= 0).filter(_ == '\n').foreach { _ =>
          h.schedule('\n')
        }
        h.schedule(Eof)
      )
      t.setDaemon(true)
      t.start()
  }
  reaction(key).effects(out)(out.set(key.get))

/** Measures the logical time from a prompt to the next key; a key before any prompt is cheating.
  * `log` reports to the program; with `echo` it also prints at once, for a human player.
  */
final class GetUserInput(echo: Boolean) extends Reactor:
  val prompt = input[Int]
  val userResponse = input[Char]
  val another = output[Int]
  val log = output[String]
  val promptTime = state(Option.empty[Long])
  val totalMs = state(0L)
  val count = state(0)

  private def say(s: String)(using ReactionContext): Unit =
    log.set(s)
    if echo then println(s)

  reaction(prompt).effects(log) {
    promptTime.set(Some(tag.time))
    say(s"${prompt.get}. Hit Return or Enter!")
  }
  reaction(userResponse).effects(another, log) {
    if userResponse.get == Eof then requestStop()
    else
      promptTime.get match
        case None =>
          say("YOU CHEATED!")
          requestStop()
        case Some(p) =>
          val ms = (tag.time - p) / 1000000L
          say(s"Response time in milliseconds: $ms")
          count.update(_ + 1)
          totalMs.update(_ + ms)
          promptTime.set(None)
          another.set(42)
  }
  reaction(shutdown).effects(log) {
    say(
      if count.get > 0 then s"Average response time: ${totalMs.get / count.get}"
      else "No attempts."
    )
  }

/** The game: `p` prompts, `u` delivers keys, `g` measures. The reactors form a cycle (`g.another ->
  * p.another`), but no reaction depends on itself at one tag: `another` only schedules an action.
  */
final class ReflexGame(minTime: Duration, maxTime: Duration, seed: Long, stdin: Boolean)
    extends Reactor:
  val p = child(RandomSource(minTime, maxTime, seed))
  val g = child(GetUserInput(echo = stdin))
  val u = child(User(stdin))
  connect(p.out, g.prompt)
  connect(g.another, p.another)
  connect(u.out, g.userResponse)

@main def reflexMain(): Unit =
  println("Watch for the prompt, then hit Return or Enter. Type Control-D (EOF) to quit.")
  val game = ReflexGame(2.sec, 8.sec, System.nanoTime, stdin = true)
  val _ = Run.interactive(game, 10.minutes)(_ => ())
