package reactors.features

import io.cucumber.scala.{EN, ScalaDsl}
import reactors.*

/** The base of every step trait: the family, the program of the scenario and its run. Cucumber
  * makes one glue instance per scenario, so the state starts empty. Steps of a feature build
  * `program`; the shared `When` steps run it; `Then` steps read `result` or `failure`.
  */
trait World extends ScalaDsl with EN:
  def family: Family

  /** Builds the main reactor of the scenario; set by the `Given` steps of a feature. */
  var program: Option[() => Reactor] = None
  var result: Option[RunResult] = None
  var failure: Option[Throwable] = None

  /** A Scala source that must not compile (a check that the compiler makes, not the run). */
  var snippet: Option[String] = None

  /** The execution time of the bodies of `program` (a cost of the platform, by fqn). */
  var programBodyTime: BodyTime = BodyTime.Real

  def run: RunResult = result.getOrElse(sys.error(s"no run: ${failure.getOrElse("not run")}"))

  /** Runs `program` with `cfg`; keeps the result or the error. */
  def runProgram(cfg: RunConfig): Unit =
    val main = program.getOrElse(sys.error("no program: a Given step must build one"))()
    try result = Some(family.runSync(main, cfg, programBodyTime))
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

  Then("""the program does not compile, with an error that contains {string}""") { (m: String) =>
    val errs = Compile.errors(snippet.getOrElse(sys.error("no snippet: a Given step must set one")))
    Steps.check(errs.exists(_.contains(m)), s"no compile error contains '$m': $errs")
  }

  Then("""the run succeeds""") { () =>
    failure.foreach(e => throw AssertionError(s"the run failed: $e", e))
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

  def equal[A](got: A, exp: A, what: => String = ""): Unit =
    if got != exp then throw AssertionError(s"$what: expected $exp, got $got")
