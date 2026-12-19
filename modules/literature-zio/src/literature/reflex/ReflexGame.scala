package literature.reflex

import language.experimental.captureChecking

import literature.Run
import reactors.cap.*

/* Lohstroh et al., TECS 2021, Sec. 3.6, Fig. 10-11; LF playground `reflex-game/ReflexGame.lf`
 * (Edward A. Lee, Marten Lohstroh), after Berry and Gonthier's Esterel version (1992). */

/** The key that ends the game: Control-D. */
val Eof: Char = '\u0004'

/** Prompts at random times: at least `minTime`, less than `maxTime` after startup or `another`. The
  * delays come from [[reactors.Rng]]: they depend only on the run's seed (`RunConfig.seed`), the
  * tag and the reaction.
  */
final class RandomSource(minTime: Duration, maxTime: Duration) extends Reactor:
  val another: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  val prompt: LogicalAction[Unit]^ = logicalAction[Unit](minDelay = minTime)
  val count: State.Of[Int, this.type]^ = state(0)

  reaction(startup).uses[Rng].effects(prompt) {
    prompt.schedule((), RandomSource.additional(minTime, maxTime))
  }
  reaction(prompt).effects(out).writes(count) {
    count.update(_ + 1)
    out.set(count.get)
  }
  reaction(another).uses[Rng].effects(prompt) {
    prompt.schedule((), RandomSource.additional(minTime, maxTime))
  }

object RandomSource:
  /** A random delay in `[0, maxTime - minTime)`. */
  def additional(minTime: Duration, maxTime: Duration)(using Uses[Rng]): Duration =
    Duration.nanos(Math.floorMod(Rng.nextLong(), maxTime.toNanos - minTime.toNanos))

/** Turns key presses into events. A physical action gets its tag from the physical clock when it is
  * scheduled: this is where the outside world enters logical time. With `stdin`, a thread reads the
  * keyboard; otherwise someone outside schedules `key` (see [[reactors.zio.Running.schedule]]).
  */
final class User(stdin: Boolean) extends Reactor:
  val out: Output[Char]^ = output[Char]
  val key: PhysicalAction[Char]^ = physicalAction[Char]()
  if stdin then
    // The library runs this on a daemon thread at startup: reads until end of input, then reports
    // it once.
    physicalSource(key) { h =>
      Iterator.continually(System.in.read()).takeWhile(_ >= 0).filter(_ == '\n').foreach { _ =>
        h.schedule('\n')
      }
      h.schedule(Eof)
    }
  reaction(key).effects(out)(out.set(key.get))

/** Measures the logical time from a prompt to the next key; a key before any prompt is cheating.
  * `log` reports to the program; with `echo` it also prints at once, for a human player.
  */
final class GetUserInput(echo: Boolean) extends Reactor:
  val prompt: Input[Int]^ = input[Int]
  val userResponse: Input[Char]^ = input[Char]
  val another: Output[Int]^ = output[Int]
  val log: Output[String]^ = output[String]
  val promptTime: State.Of[Option[Long], this.type]^ = state(Option.empty[Long])
  val totalMs: State.Of[Long, this.type]^ = state(0L)
  val count: State.Of[Int, this.type]^ = state(0)

  reaction(prompt).uses[Io].effects(log).writes(promptTime) {
    promptTime.set(Some(tag.time))
    GetUserInput.say(log, echo, s"${prompt.get}. Hit Return or Enter!")
  }
  reaction(userResponse).uses[Io].effects(another, log).writes(promptTime, totalMs, count) {
    if userResponse.get == Eof then requestStop()
    else
      promptTime.get match
        case None =>
          GetUserInput.say(log, echo, "YOU CHEATED!")
          requestStop()
        case Some(p) =>
          val ms = (tag.time - p) / 1000000L
          GetUserInput.say(log, echo, s"Response time in milliseconds: $ms")
          count.update(_ + 1)
          totalMs.update(_ + ms)
          promptTime.set(None)
          another.set(42)
  }
  reaction(shutdown).uses[Io].effects(log).reads(totalMs, count) {
    GetUserInput.say(
      log,
      echo,
      if count.get > 0 then s"Average response time: ${totalMs.get / count.get}"
      else "No attempts."
    )
  }

object GetUserInput:
  /** Reports `s` on `log`; with `echo`, also prints it. */
  def say(log: Output[String]^, echo: Boolean, s: String)(using Ctx, Uses[Io]): Unit =
    log.set(s)
    if echo then Io.println(s)

/** The game: `p` prompts, `u` delivers keys, `g` measures. The reactors form a cycle (`g.another ->
  * p.another`), but no reaction depends on itself at one tag: `another` only schedules an action.
  */
final class ReflexGame(minTime: Duration, maxTime: Duration, stdin: Boolean) extends Reactor:
  val p: RandomSource^ = child(RandomSource(minTime, maxTime))
  val g: GetUserInput^ = child(GetUserInput(echo = stdin))
  val u: User^ = child(User(stdin))
  connect(p.out, g.prompt)
  connect(g.another, p.another)
  connect(u.out, g.userResponse)

@main def reflexMain(): Unit =
  println("Watch for the prompt, then hit Return or Enter. Type Control-D (EOF) to quit.")
  val game: ReflexGame^ = ReflexGame(2.sec, 8.sec, stdin = true)
  val _ = Run.interactive(game, 10.minutes, seed = System.nanoTime)(_ => ())
