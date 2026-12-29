package literature.reflex

import literature.Run
import reactors.*

/* Lohstroh et al., TECS 2021, Sec. 3.6, Fig. 10-11; LF playground `reflex-game/ReflexGame.lf`
 * (Edward A. Lee, Marten Lohstroh), after Berry and Gonthier's Esterel version (1992). */

/** The key that ends the game: Control-D. */
val Eof: Char = '\u0004'

/** One step of SplitMix64 (Steele, Lea and Flood, OOPSLA 2014): the next seed and a random value. A
  * pure generator, so its seed fits in the reactor state.
  */
def splitMix(seed: Long): (Long, Long) =
  val next = seed + 0x9e3779b97f4a7c15L
  val z1 = (next ^ (next >>> 30)) * 0xbf58476d1ce4e5b9L
  val z2 = (z1 ^ (z1 >>> 27)) * 0x94d049bb133111ebL
  (next, z2 ^ (z2 >>> 31))

/** Prompts at random times: at least `minTime`, less than `maxTime` after startup or `another`. */
final class RandomSource(minTime: Duration, maxTime: Duration, seed: Long) extends Reactor:
  type S <: Rec {
    val count: Int; def withCount(c: Int): S
    val seed: Long; def withSeed(s: Long): S
  }
  def initial: S = Rec.of[S](count = 0, seed = seed)

  val another = Input[Int]
  val out = Output[Int]
  val prompt = LogicalAction[Unit](minDelay = minTime)

  /** Schedules the next prompt after a random extra delay in `[0, maxTime - minTime)`. */
  private def schedulePrompt(s: S): (S, Effects) =
    val (next, r) = splitMix(s.seed)
    val extra = Duration.nanos(java.lang.Math.floorMod(r, (maxTime - minTime).toNanos))
    (s.withSeed(next), prompt.scheduled((), extra))

  override def inputs = Vector(another)
  override def outputs = Vector(out)
  override def actions = Vector(prompt)
  override def reactions = Vector(
    Reaction(on = Vector(startup), effects = Vector(prompt))((s, _) => schedulePrompt(s)),
    Reaction(on = Vector(prompt), effects = Vector(out))((s, _) =>
      (s.withCount(s.count + 1), out := s.count + 1)
    ),
    Reaction(on = Vector(another), effects = Vector(prompt))((s, _) => schedulePrompt(s))
  )

/** The keyboard as the source of a physical action: a thread reads lines until end of input and
  * reports a newline per line, then [[Eof]] once.
  */
val keyboard: Source[Char] = Source.callback { h =>
  val t = Thread(() =>
    Iterator.continually(System.in.read()).takeWhile(_ >= 0).filter(_ == '\n').foreach { _ =>
      h.schedule('\n')
    }
    h.schedule(Eof)
  )
  t.setDaemon(true)
  t.start()
  // A thread blocked in `read` cannot be interrupted; it is a daemon and ends with the JVM.
  () => t.interrupt()
}

/** Turns key presses into events. A physical action gets its tag from the physical clock when it is
  * scheduled: this is where the outside world enters logical time. With `stdin`, its source is the
  * [[keyboard]]; otherwise someone outside schedules `key` (see [[reactors.zio.Running.schedule]]).
  */
final class User(stdin: Boolean) extends Stateless:
  val out = Output[Char]
  val key = PhysicalAction[Char](source = Option.when(stdin)(keyboard))

  override def outputs = Vector(out)
  override def actions = Vector(key)
  override def reactions = Vector(
    Reaction(on = Vector(key), effects = Vector(out))((s, v) => (s, out := v.get(key)))
  )

/** Measures the logical time from a prompt to the next key; a key before any prompt is cheating.
  * `log` reports to the program; with `echo` it also prints at once, for a human player.
  */
final class GetUserInput(echo: Boolean) extends Reactor:
  type S <: Rec {
    val promptTime: Option[Long]; def withPromptTime(t: Option[Long]): S
    val totalMs: Long; def withTotalMs(ms: Long): S
    val count: Int; def withCount(c: Int): S
  }
  def initial: S = Rec.of[S](promptTime = Option.empty[Long], totalMs = 0L, count = 0)

  val prompt = Input[Int]
  val userResponse = Input[Char]
  val another = Output[Int]
  val log = Output[String]

  /** `log := m`. With `echo`, also prints `m` at once: console output for a human player, the one
    * side effect of this game; the tests run with `echo = false`.
    */
  private def say(m: String): Effects =
    if echo then println(m)
    log := m

  override def inputs = Vector(prompt, userResponse)
  override def outputs = Vector(another, log)
  override def reactions = Vector(
    Reaction(on = Vector(prompt), effects = Vector(log)) { (s, v) =>
      (s.withPromptTime(Some(v.tag.time)), say(s"${v.get(prompt)}. Hit Return or Enter!"))
    },
    Reaction(on = Vector(userResponse), effects = Vector(another, log)) { (s, v) =>
      if v.get(userResponse) == Eof then (s, Effects.stop)
      else
        s.promptTime match
          case None    => (s, say("YOU CHEATED!") ++ Effects.stop)
          case Some(p) =>
            val ms = (v.tag.time - p) / 1000000L
            val next = s
              .withCount(s.count + 1)
              .withTotalMs(s.totalMs + ms)
              .withPromptTime(None)
            (next, say(s"Response time in milliseconds: $ms") ++ (another := 42))
    },
    Reaction(on = Vector(shutdown), effects = Vector(log)) { (s, _) =>
      val m =
        if s.count > 0 then s"Average response time: ${s.totalMs / s.count}" else "No attempts."
      (s, say(m))
    }
  )

/** The game: `p` prompts, `u` delivers keys, `g` measures. The reactors form a cycle (`g.another ->
  * p.another`), but no reaction depends on itself at one tag: `another` only schedules an action.
  */
final class ReflexGame(minTime: Duration, maxTime: Duration, seed: Long, stdin: Boolean)
    extends Stateless:
  val p = Child(RandomSource(minTime, maxTime, seed))
  val g = Child(GetUserInput(echo = stdin))
  val u = Child(User(stdin))

  override def children = Vector(p, g, u)
  override def connections = Vector(
    p(_.out) ~> g(_.prompt),
    g(_.another) ~> p(_.another),
    u(_.out) ~> g(_.userResponse)
  )

@main def reflexMain(): Unit =
  println("Watch for the prompt, then hit Return or Enter. Type Control-D (EOF) to quit.")
  val game = ReflexGame(2.sec, 8.sec, System.nanoTime, stdin = true)
  val _ = Run.interactive(game, 10.minutes)(_ => ())
