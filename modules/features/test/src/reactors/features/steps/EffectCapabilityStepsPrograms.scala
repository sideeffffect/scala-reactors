package reactors.features.steps

import language.experimental.captureChecking

import java.util.concurrent.atomic.AtomicInteger

import reactors.cap.*

object EffectCapabilityStepsPrograms:

  /** Draws one random number at each of the tags 0, 1 and 2 ms. */
  final class Dice extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 1.ms)
    val out: Output[Int]^ = output[Int]
    reaction(t).uses[Rng].effects(out)(out.set(Rng.nextInt(1000000)))

  /** Hidden mutable state that the compiler does not see (this file is not in safe mode). */
  object Hidden:
    private val n = AtomicInteger()
    def next(): Int = n.incrementAndGet()

  /** Declared pure, but writes a number from hidden state: each run writes another one. */
  final class Sneaky(io: Boolean) extends Reactor:
    val out: Output[Int]^ = output[Int]
    if io then reaction(startup).uses[Io].effects(out)(out.set(Hidden.next()))
    else reaction(startup).effects(out)(out.set(Hidden.next()))

  /** Counts the runs of its startup reaction; with `io`, it also prints and declares `uses[Io]`;
    * with `rng`, it writes a random number and declares `uses[Rng]`.
    */
  final class Counted(io: Boolean, rng: Boolean) extends Reactor:
    val runs = AtomicInteger()
    val out: Output[Int]^ = output[Int]
    if io then
      reaction(startup).uses[Io].effects(out) {
        val _ = runs.incrementAndGet()
        Io.println("hello")
        out.set(1)
      }
    else if rng then
      reaction(startup).uses[Rng].effects(out) {
        val _ = runs.incrementAndGet()
        out.set(Rng.nextInt(100))
      }
    else
      reaction(startup).effects(out) {
        val _ = runs.incrementAndGet()
        out.set(1)
      }

  /** Static form of [[Smuggler]]: a cast to a capability it does not declare. Safe mode rejects
    * the cast, so it does not compile (phase 3: was a run-time error).
    */
  val smugglerStatic: String =
    """class Smuggler extends Reactor:
      |  val out: Output[Int]^ = output[Int]
      |  reaction(startup).effects(out) { out.set(Rng.nextInt(10)(using summon[Uses[Any]].asInstanceOf[Uses[Rng]])) }
      |""".stripMargin

  /** Reaches `Rng` or `Io` without the declaration: a dynamic reaction, which may call both and
    * which the engine checks at run time.
    */
  final class Smuggler(kind: String) extends Reactor:
    val out: Output[Int]^ = output[Int]
    dynamicReaction().trigger(startup).effect(out) {
      if kind == "Rng" then out.set(Rng.nextInt(10))
      else Io.println("sneaked")
    }
