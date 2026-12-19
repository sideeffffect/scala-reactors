package reactors.features.steps

import java.util.concurrent.atomic.AtomicInteger

import reactors.*
import reactors.features.*

/** Programs of `features/034-effect-capabilities`. */
object EffectCapabilitySteps:

  /** Draws one random number at each of the tags 0, 1 and 2 ms. */
  final class Dice extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val out = output[Int]
    reaction(t).uses[Rng].effects(out)(out.set(Rng.nextInt(1000000)))

  /** Hidden mutable state that the compiler does not see (this file is not in safe mode). */
  object Hidden:
    private val n = AtomicInteger()
    def next(): Int = n.incrementAndGet()

  /** Declared pure, but writes a number from hidden state: each run writes another one. */
  final class Sneaky(io: Boolean) extends Reactor:
    val out = output[Int]
    if io then reaction(startup).uses[Io].effects(out)(out.set(Hidden.next()))
    else reaction(startup).effects(out)(out.set(Hidden.next()))

  /** Counts the runs of its startup reaction; with `io`, it also prints and declares `uses[Io]`;
    * with `rng`, it writes a random number and declares `uses[Rng]`.
    */
  final class Counted(io: Boolean, rng: Boolean) extends Reactor:
    val runs = AtomicInteger()
    def own: Vector[Reaction] = decls.collect { case Decl.ReactionDecl(r) => r }
    val out = output[Int]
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

  /** A cast that `BodyCheck` does not see (it checks the body, not the methods it calls). */
  def smuggle[C](using c: Ctx[Nothing]): Ctx[C] = c.asInstanceOf[Ctx[C]]

  /** Reaches `Rng` or `Io` through a cast, without the declaration (no safe mode here). */
  final class Smuggler(kind: String) extends Reactor:
    val out = output[Int]
    reaction(startup).effects(out) {
      if kind == "Rng" then out.set(Rng.nextInt(10)(using smuggle[Rng]))
      else Io.println("sneaked")(using smuggle[Io])
    }

/** Steps of `features/034-effect-capabilities`. */
trait EffectCapabilitySteps extends World:
  import EffectCapabilitySteps.*

  private var counted: Option[Counted] = None
  private val recording = IoDriver.Recording()
  private var draws = Vector.empty[Vector[Any]]

  private def drawsOf(r: RunResult): Vector[Any] = r.trace.flatMap(_.writes.map(_._2))

  Given("""a reactor that draws a random number at each of the tags 0, 1 and 2 ms""") { () =>
    program = Some(() => Dice())
  }

  Given("""a reaction declared pure that writes a number from hidden mutable state""") { () =>
    program = Some(() => Sneaky(io = false))
  }

  Given("""a reaction that declares uses[Io] and writes a number from hidden mutable state""") {
    () => program = Some(() => Sneaky(io = true))
  }

  Given("""a pure reaction that counts its runs""") { () =>
    val c = Counted(io = false, rng = false)
    counted = Some(c)
    program = Some(() => c)
  }

  Given("""a reaction that declares uses[Rng], counts its runs and writes a random number""") {
    () =>
      val c = Counted(io = false, rng = true)
      counted = Some(c)
      program = Some(() => c)
  }

  Given("""a reaction that declares uses[Io], counts its runs and prints {string}""") {
    (_: String) =>
      val c = Counted(io = true, rng = false)
      counted = Some(c)
      program = Some(() => c)
  }

  Given("""a reaction that reaches {word} through a cast, without uses[{word}]""") {
    (k: String, _: String) => program = Some(() => Smuggler(k))
  }

  When("""the program runs in fast mode with timeout {duration} and seed {int}""") {
    (d: Duration, s: Int) =>
      runProgram(RunConfig(fast = true, timeout = Some(d), seed = s.toLong, io = recording))
      result.foreach(r => draws = draws :+ drawsOf(r))
  }

  When("""the program runs in fast mode with timeout {duration}, verifying determinism""") {
    (d: Duration) =>
      runProgram(
        RunConfig(fast = true, timeout = Some(d), verifyDeterminism = true, io = recording)
      )
  }

  When("""the program runs in fast mode with timeout {duration}, without verifying determinism""") {
    (d: Duration) => runProgram(RunConfig(fast = true, timeout = Some(d), io = recording))
  }

  Then("""both runs draw the same numbers""") { () =>
    Steps.equal(draws.size, 2, "runs")
    Steps.equal(draws(1), draws(0), "numbers of the second run")
    Steps.equal(draws(0).size, 3, "numbers per run")
  }

  Then("""the two runs draw different numbers""") { () =>
    Steps.equal(draws.size, 2, "runs")
    Steps.check(!draws(0).equals(draws(1)), s"same numbers: ${draws(0)}")
  }

  Then("""the run draws the numbers {string}""") { (s: String) =>
    Steps.equal(draws.lastOption.getOrElse(Vector.empty).mkString(" "), s, "numbers")
  }

  Then("""the reaction ran {int} time(s)""") { (n: Int) =>
    Steps.equal(counted.map(_.runs.get), Some(n), "runs of the reaction")
  }

  Then("""the reaction is pure""") { () =>
    Steps.check(counted.exists(_.own.forall(_.isPure)), "the reaction is not pure")
  }

  Then("""the reaction is not pure""") { () =>
    Steps.check(counted.exists(_.own.forall(!_.isPure)), "the reaction is pure")
  }

  Then("""the program printed {string}""") { (s: String) =>
    Steps.equal(recording.output, s.replace("\\n", "\n"), "printed")
  }

  Then("""the program printed nothing""") { () =>
    Steps.equal(recording.output, "", "printed")
  }

  Then("""the capabilities that the generator finds in {string} are {string}""") {
    (code: String, ks: String) =>
      Steps.equal(
        reactors.tools.ScalaGenerator.capabilitiesOf(code).mkString(" "),
        ks,
        s"capabilities of $code"
      )
  }
