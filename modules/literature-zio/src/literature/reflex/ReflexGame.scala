package literature.reflex

import language.experimental.captureChecking
import language.experimental.safe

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

  val another: Input[Int] = Input[Int]
  val out: Output[Int] = Output[Int]
  val prompt: Action[Unit] = LogicalAction[Unit](minDelay = minTime)

  override def inputs = Vector(another)
  override def outputs = Vector(out)
  override def actions = Vector(prompt)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(prompt).state[RandomSource.Seed[S]]((s, _) =>
      RandomSource.schedulePrompt(s, minTime, maxTime, prompt)
    ),
    Reaction[S].on(prompt).effects(out).state[RandomSource.Count[S]]((s, _) =>
      (s.withCount(s.count + 1), out := s.count + 1)
    ),
    Reaction[S].on(another).effects(prompt).state[RandomSource.Seed[S]]((s, _) =>
      RandomSource.schedulePrompt(s, minTime, maxTime, prompt)
    )
  )

object RandomSource:
  // Footprints: the prompt reaction counts, the other two draw from the seed.
  type Seed[S] = Rec { val seed: Long; def withSeed(s: Long): S }
  type Count[S] = Rec { val count: Int; def withCount(c: Int): S }

  /** Schedules the next prompt after a random extra delay in `[0, maxTime - minTime)`. */
  def schedulePrompt[S](
      s: Seed[S],
      minTime: Duration,
      maxTime: Duration,
      prompt: Action[Unit]^
  ): (S, Effects^{prompt}) =
    val (next, r) = splitMix(s.seed)
    val extra = Duration.nanos(java.lang.Math.floorMod(r, (maxTime - minTime).toNanos))
    (s.withSeed(next), prompt.scheduled((), extra))

/** Turns key presses into events. A physical action gets its tag from the physical clock when it is
  * scheduled: this is where the outside world enters logical time. `keys`: its source (the keyboard in
  * `ReflexGameMain.scala`); without it, someone outside schedules `key` (see [[reactors.zio.Running.schedule]]).
  */
final class User(keys: Option[Source[Char]]) extends Stateless:
  val out: Output[Char] = Output[Char]
  val key: Action[Char] = PhysicalAction[Char](source = keys)

  override def outputs = Vector(out)
  override def actions = Vector(key)
  override def reactions = Vector(
    Reaction[S].on(key).effects(out)((s, v) => (s, out := v.get(key)))
  )

/** Measures the logical time from a prompt to the next key; a key before any prompt is cheating. It
  * reports on `log`; the driver shows it to a human player ([[reflexMain]]).
  */
final class GetUserInput extends Reactor:
  type S <: Rec {
    val promptTime: Option[Long]; def withPromptTime(t: Option[Long]): S
    val totalMs: Long; def withTotalMs(ms: Long): S
    val count: Int; def withCount(c: Int): S
  }
  def initial: S = Rec.of[S](promptTime = Option.empty[Long], totalMs = 0L, count = 0)

  val prompt: Input[Int] = Input[Int]
  val userResponse: Input[Char] = Input[Char]
  val another: Output[Int] = Output[Int]
  val log: Output[String] = Output[String]

  override def inputs = Vector(prompt, userResponse)
  override def outputs = Vector(another, log)
  override def reactions = Vector(
    Reaction[S].on(prompt).effects(log) { (s, v) =>
      (s.withPromptTime(Some(v.tag.time)), (log := s"${v.get(prompt)}. Hit Return or Enter!"))
    },
    Reaction[S].on(userResponse).effects(another, log) { (s, v) =>
      if v.get(userResponse) == Eof then (s, Effects.stop)
      else
        s.promptTime match
          case None    => (s, (log := "YOU CHEATED!") ++ Effects.stop)
          case Some(p) =>
            val ms = (v.tag.time - p) / 1000000L
            val next = s
              .withCount(s.count + 1)
              .withTotalMs(s.totalMs + ms)
              .withPromptTime(None)
            (next, (log := s"Response time in milliseconds: $ms") ++ (another := 42))
    },
    Reaction[S].on(shutdown).effects(log) { (s, _) =>
      val m =
        if s.count > 0 then s"Average response time: ${s.totalMs / s.count}" else "No attempts."
      (s, log := m)
    }
  )

/** The game: `p` prompts, `u` delivers keys, `g` measures. The reactors form a cycle (`g.another ->
  * p.another`), but no reaction depends on itself at one tag: `another` only schedules an action.
  */
final class ReflexGame(
    minTime: Duration,
    maxTime: Duration,
    seed: Long,
    keys: Option[Source[Char]] = None
)
    extends Stateless:
  val pR: RandomSource = RandomSource(minTime, maxTime, seed)
  val p: Child.One[RandomSource] = Child(pR)
  val gR: GetUserInput = GetUserInput()
  val g: Child.One[GetUserInput] = Child(gR)
  val uR: User = User(keys)
  val u: Child.One[User] = Child(uR)

  override def children = Vector(p, g, u)
  override def connections = Vector(
    pR.out ~> gR.prompt,
    gR.another ~> pR.another,
    uR.out ~> gR.userResponse
  )

/** The bodies only write `g.log`; the driver prints each value when its tag commits. */
