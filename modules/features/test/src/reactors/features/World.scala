package reactors.features

import io.cucumber.scala.{EN, ScalaDsl}
import reactors.*

/** The base of every step trait: the family, the program of the scenario and its run. Cucumber
  * makes one glue instance per scenario, so the state starts empty. Steps of a feature build
  * `program`; the shared `When` steps run it; `Then` steps read `result` or `failure`.
  */
trait World extends ScalaDsl with EN:
  def family: Family

  /** Builds the main reactor of the scenario (of either DSL); set by the `Given` steps of a
    * feature. Read it with [[mainReactor]].
    */
  var program: Option[() => Any] = None

  /** A new engine reactor from `program`. */
  def mainReactor(): Reactor =
    cap.Program.coreOf(program.getOrElse(sys.error("no program: a Given step must build one"))())
  var result: Option[RunResult] = None
  var failure: Option[Throwable] = None

  def run: RunResult = result.getOrElse(sys.error(s"no run: ${failure.getOrElse("not run")}"))

  /** Runs `program` with `cfg`; keeps the result or the error. */
  def runProgram(cfg: RunConfig): Unit =
    val main = mainReactor()
    try result = Some(family.runSync(main, cfg))
    catch case e: Exception => failure = Some(e)

  /** The relative tags at which the reaction named `name` ran. */
  def tagsOf(name: String): Vector[Tag] =
    run.trace.filter(e => e.reaction == name || e.reaction.endsWith(s".$name")).map(_.tag)

  ParameterType("duration", Steps.DurationRegex) { (s: String) => Steps.duration(s) }

  ParameterType("durations", s"${Steps.DurationRegex}(?:, ${Steps.DurationRegex})*") {
    (s: String) => s.split(", ").toVector.map(Steps.duration)
  }

  When("""the program runs in fast mode with timeout {duration}""") { (d: Duration) =>
    runProgram(RunConfig(fast = true, timeout = Some(d)))
  }

  When("""the program runs in real time with timeout {duration}""") { (d: Duration) =>
    runProgram(RunConfig(timeout = Some(d)))
  }

  Then("""the run ends at the tag \({duration}, {int})""") { (d: Duration, m: Int) =>
    Steps.equal(run.finalTag, Tag(d.toNanos, m.toLong), "final tag")
  }

  Then("""the run succeeds""") { () =>
    failure.foreach(e => throw AssertionError(s"the run failed: $e", e))
  }

  Then("""building the program fails with an error that mentions {string}""") { (s: String) =>
    val err =
      try
        val _ = mainReactor()
        None
      catch case e: Exception => Some(e)
    val msg = err.map(_.getMessage).getOrElse(throw AssertionError("the program was built"))
    Steps.check(msg.contains(s), s"error '$msg' does not mention '$s'")
  }

/** Helpers for step definitions. */
object Steps:
  val DurationRegex: String =
    Duration.units.keys.toVector.sortBy(-_.length).mkString("""\d+ (?:""", "|", ")")

  /** `"30 ms"` as a [[Duration]], with the LF time units. */
  def duration(s: String): Duration =
    s.trim.split(" +").toList match
      case List(v, u) => Duration.of(v.toLong, u).getOrElse(sys.error(s"bad time unit in $s"))
      case _          => sys.error(s"bad duration $s")

  def check(cond: Boolean, msg: => String): Unit = if !cond then throw AssertionError(msg)

  /** Phase 3 compile-time proof: `snippet` (cap DSL, with `feature`, e.g. `captureChecking` or
    * `safe`) does not compile, with an error that contains `fragment`. Steps use it where the old
    * DSL failed at run time and the static form is now a compile error; the step then runs the
    * `dynamicReaction` form, which the engine still checks at run time.
    */
  def rejected(snippet: String, fragment: String, feature: String = "captureChecking"): Unit =
    val errs =
      Compile.errors(s"import language.experimental.$feature\nimport reactors.cap.*\n\n$snippet")
    check(errs.exists(_.contains(fragment)), s"static form: expected '$fragment', got $errs")

  def equal[A](got: A, exp: A, what: => String = ""): Unit =
    if got != exp then throw AssertionError(s"$what: expected $exp, got $got")
