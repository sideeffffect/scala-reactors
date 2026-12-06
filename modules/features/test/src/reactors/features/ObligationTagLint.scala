package reactors.features

import io.cucumber.gherkin.GherkinParser
import io.cucumber.messages.types.{Scenario, Tag}

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*
import scala.jdk.OptionConverters.*

/** Checks that the `@obligation` tags of a scenario are proved by that scenario, not only counted
  * by the coverage gate:
  *
  *   - a scenario (for an outline: each `Examples:` block, with the outline's tags) carries at most
  *     [[MaxTags]] `@obligation` tags;
  *   - a `rule-failure.<Rule>.<n>` tag is only on a scenario whose title head (the text before the
  *     first ` — `, by convention `rule <Rule> — ...`) names `<Rule>`, or on an `Examples:` block
  *     whose name does;
  *   - every scenario (every `Examples:` block) has at least one `@obligation` tag.
  *
  * Tags of the `Feature:` and of a `Rule:` count for each scenario in it.
  */
object ObligationTagLint:

  /** The most `@obligation` tags one scenario may carry. */
  val MaxTags: Int = 3

  /** Offenders that may stay, as `path:line`. Only features 016–019, which another branch splits;
    * this list must be empty once that branch is merged.
    */
  val allowList: Set[String] = Set(
    "features/016-federation-decentralized/federation-decentralized.feature:119",
    "features/016-federation-decentralized/federation-decentralized.feature:130",
    "features/016-federation-decentralized/federation-decentralized.feature:140",
    "features/016-federation-decentralized/federation-decentralized.feature:149",
    "features/016-federation-decentralized/federation-decentralized.feature:183",
    "features/016-federation-decentralized/federation-decentralized.feature:228",
    "features/017-federation-centralized/federation-centralized.feature:235",
    "features/017-federation-centralized/federation-centralized.feature:257",
    "features/019-feature-interplay/feature-interplay.feature:35",
    "features/019-feature-interplay/feature-interplay.feature:50",
    "features/019-feature-interplay/feature-interplay.feature:127"
  )

  final case class Offender(path: Path, line: Int, title: String, message: String):
    def where: String = s"$path:$line"
    def show: String = s"$where: $title: $message"

  private val Prefix = "@obligation:"
  private val RuleFailure = """@obligation:rule-failure\.(\w+)\.\d+""".r
  private val parser = GherkinParser.builder().includeSource(false).includePickles(false).build()

  /** The rule names in the head of a title: the words before the first ` — `. */
  private def namedRules(title: String): Set[String] =
    title.split(" — ", 2).head.split("""[^\w]+""").toSet

  /** One group of runs: a scenario, or one `Examples:` block of an outline. */
  private final case class Group(line: Int, title: String, tags: List[String], names: Set[String])

  private def groups(sc: Scenario, inherited: List[String]): List[Group] =
    def tags(ts: java.util.List[Tag]) = ts.asScala.toList.map(_.getName)
    val own = inherited ++ tags(sc.getTags)
    val title = sc.getName
    val examples = sc.getExamples.asScala.toList
    if examples.isEmpty then
      List(Group(sc.getLocation.getLine.intValue, title, own, namedRules(title)))
    else
      examples.map { e =>
        Group(
          e.getLocation.getLine.intValue,
          if e.getName.isEmpty then title else s"$title / ${e.getName}",
          own ++ tags(e.getTags),
          namedRules(title) ++ namedRules(e.getName)
        )
      }

  private def offenders(path: Path, g: Group): List[Offender] =
    val obligations = g.tags.filter(_.startsWith(Prefix)).distinct
    def offender(message: String) = Offender(path, g.line, g.title, message)
    val count =
      if obligations.isEmpty then List(offender("no @obligation tag"))
      else if obligations.size > MaxTags then
        List(offender(s"${obligations.size} @obligation tags, at most $MaxTags"))
      else Nil
    val foreign = obligations.collect {
      case t @ RuleFailure(rule) if !g.names(rule) =>
        offender(s"$t on a scenario whose title does not name rule $rule")
    }
    count ++ foreign

  /** The offenders of one feature file; `path` is as reported (relative to the repository). */
  def check(path: Path, text: String): List[Offender] =
    val envelopes = parser.parse(path.toString, text.getBytes(UTF_8)).iterator.asScala.toList
    val errors = envelopes.flatMap(_.getParseError.toScala)
    require(errors.isEmpty, s"$path does not parse: ${errors.map(_.getMessage)}")
    for
      doc <- envelopes.flatMap(_.getGherkinDocument.toScala)
      feature <- doc.getFeature.toScala.toList
      featureTags = feature.getTags.asScala.toList.map(_.getName)
      child <- feature.getChildren.asScala.toList
      (sc, inherited) <- child.getScenario.toScala.map(_ -> featureTags).toList ++
        child.getRule.toScala.toList.flatMap { rule =>
          val ruleTags = featureTags ++ rule.getTags.asScala.toList.map(_.getName)
          rule.getChildren.asScala.toList.flatMap(_.getScenario.toScala).map(_ -> ruleTags)
        }
      g <- groups(sc, inherited)
      o <- offenders(path, g)
    yield o

  /** The offenders of every `features/**/*.feature` under `root`, sorted by path. */
  def checkAll(root: Path): List[Offender] =
    val stream = Files.walk(root.resolve("features"))
    try
      stream.iterator.asScala
        .filter(p => Files.isRegularFile(p) && p.toString.endsWith(".feature"))
        .toList
        .sorted
        .flatMap(p => check(root.relativize(p), Files.readString(p)))
    finally stream.close()
