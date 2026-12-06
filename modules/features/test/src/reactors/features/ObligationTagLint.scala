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
    "features/001-logical-time/logical-time.feature:20",
    "features/001-logical-time/logical-time.feature:45",
    "features/001-logical-time/logical-time.feature:58",
    "features/003-connections/connections.feature:50",
    "features/004-precedence-and-levels/precedence-and-levels.feature:61",
    "features/004-precedence-and-levels/precedence-and-levels.feature:80",
    "features/004-precedence-and-levels/precedence-and-levels.feature:118",
    "features/005-timers/timers.feature:57",
    "features/005-timers/timers.feature:63",
    "features/006-logical-actions/logical-actions.feature:13",
    "features/006-logical-actions/logical-actions.feature:18",
    "features/006-logical-actions/logical-actions.feature:25",
    "features/006-logical-actions/logical-actions.feature:38",
    "features/006-logical-actions/logical-actions.feature:47",
    "features/006-logical-actions/logical-actions.feature:54",
    "features/006-logical-actions/logical-actions.feature:62",
    "features/006-logical-actions/logical-actions.feature:70",
    "features/006-logical-actions/logical-actions.feature:77",
    "features/006-logical-actions/logical-actions.feature:84",
    "features/006-logical-actions/logical-actions.feature:119",
    "features/006-logical-actions/logical-actions.feature:132",
    "features/007-physical-actions/physical-actions.feature:11",
    "features/007-physical-actions/physical-actions.feature:34",
    "features/007-physical-actions/physical-actions.feature:42",
    "features/007-physical-actions/physical-actions.feature:67",
    "features/007-physical-actions/physical-actions.feature:75",
    "features/007-physical-actions/physical-actions.feature:89",
    "features/008-startup-shutdown-stop/startup-shutdown-stop.feature:11",
    "features/008-startup-shutdown-stop/startup-shutdown-stop.feature:21",
    "features/008-startup-shutdown-stop/startup-shutdown-stop.feature:41",
    "features/008-startup-shutdown-stop/startup-shutdown-stop.feature:48",
    "features/008-startup-shutdown-stop/startup-shutdown-stop.feature:57",
    "features/008-startup-shutdown-stop/startup-shutdown-stop.feature:66",
    "features/008-startup-shutdown-stop/startup-shutdown-stop.feature:73",
    "features/008-startup-shutdown-stop/startup-shutdown-stop.feature:93",
    "features/009-deadlines/deadlines.feature:9",
    "features/009-deadlines/deadlines.feature:14",
    "features/009-deadlines/deadlines.feature:26",
    "features/009-deadlines/deadlines.feature:32",
    "features/009-deadlines/deadlines.feature:37",
    "features/009-deadlines/deadlines.feature:50",
    "features/009-deadlines/deadlines.feature:55",
    "features/009-deadlines/deadlines.feature:61",
    "features/009-deadlines/deadlines.feature:104",
    "features/009-deadlines/deadlines.feature:122",
    "features/009-deadlines/deadlines.feature:139",
    "features/009-deadlines/deadlines.feature:145",
    "features/010-modes/modes.feature:25",
    "features/010-modes/modes.feature:83",
    "features/010-modes/modes.feature:111",
    "features/010-modes/modes.feature:139",
    "features/010-modes/modes.feature:185",
    "features/010-modes/modes.feature:194",
    "features/010-modes/modes.feature:261",
    "features/011-banks-and-multiports/banks-and-multiports.feature:14",
    "features/011-banks-and-multiports/banks-and-multiports.feature:33",
    "features/011-banks-and-multiports/banks-and-multiports.feature:41",
    "features/011-banks-and-multiports/banks-and-multiports.feature:47",
    "features/011-banks-and-multiports/banks-and-multiports.feature:55",
    "features/011-banks-and-multiports/banks-and-multiports.feature:61",
    "features/012-mutations/mutations.feature:104",
    "features/012-mutations/mutations.feature:113",
    "features/012-mutations/mutations.feature:123",
    "features/013-supervision/supervision.feature:11",
    "features/013-supervision/supervision.feature:24",
    "features/013-supervision/supervision.feature:67",
    "features/013-supervision/supervision.feature:75",
    "features/013-supervision/supervision.feature:102",
    "features/013-supervision/supervision.feature:170",
    "features/014-watchdogs/watchdogs.feature:9",
    "features/014-watchdogs/watchdogs.feature:16",
    "features/014-watchdogs/watchdogs.feature:46",
    "features/014-watchdogs/watchdogs.feature:52",
    "features/014-watchdogs/watchdogs.feature:63",
    "features/014-watchdogs/watchdogs.feature:82",
    "features/015-enclaves/enclaves.feature:9",
    "features/015-enclaves/enclaves.feature:13",
    "features/015-enclaves/enclaves.feature:49",
    "features/015-enclaves/enclaves.feature:72",
    "features/015-enclaves/enclaves.feature:115",
    "features/015-enclaves/enclaves.feature:134",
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
    "features/019-feature-interplay/feature-interplay.feature:127",
    "features/020-lf-parser/lf-parser.feature:10",
    "features/020-lf-parser/lf-parser.feature:31",
    "features/020-lf-parser/lf-parser.feature:40",
    "features/020-lf-parser/lf-parser.feature:87",
    "features/020-lf-parser/lf-parser.feature:90",
    "features/020-lf-parser/lf-parser.feature:108",
    "features/020-lf-parser/lf-parser.feature:119",
    "features/020-lf-parser/lf-parser.feature:132",
    "features/020-lf-parser/lf-parser.feature:141",
    "features/020-lf-parser/lf-parser.feature:153",
    "features/020-lf-parser/lf-parser.feature:163",
    "features/020-lf-parser/lf-parser.feature:173",
    "features/020-lf-parser/lf-parser.feature:185",
    "features/020-lf-parser/lf-parser.feature:195",
    "features/020-lf-parser/lf-parser.feature:206",
    "features/020-lf-parser/lf-parser.feature:223",
    "features/020-lf-parser/lf-parser.feature:239",
    "features/020-lf-parser/lf-parser.feature:351",
    "features/020-lf-parser/lf-parser.feature:390",
    "features/020-lf-parser/lf-parser.feature:403",
    "features/020-lf-parser/lf-parser.feature:437",
    "features/021-lf-formatter/lf-formatter.feature:71",
    "features/021-lf-formatter/lf-formatter.feature:96",
    "features/021-lf-formatter/lf-formatter.feature:120",
    "features/021-lf-formatter/lf-formatter.feature:128",
    "features/021-lf-formatter/lf-formatter.feature:143",
    "features/021-lf-formatter/lf-formatter.feature:328",
    "features/022-lf-validator/lf-validator.feature:137",
    "features/022-lf-validator/lf-validator.feature:215",
    "features/022-lf-validator/lf-validator.feature:269",
    "features/022-lf-validator/lf-validator.feature:426",
    "features/022-lf-validator/lf-validator.feature:566",
    "features/022-lf-validator/lf-validator.feature:598",
    "features/022-lf-validator/lf-validator.feature:673",
    "features/022-lf-validator/lf-validator.feature:691",
    "features/022-lf-validator/lf-validator.feature:767",
    "features/022-lf-validator/lf-validator.feature:981",
    "features/023-lf-scala-generator/lf-scala-generator.feature:7",
    "features/023-lf-scala-generator/lf-scala-generator.feature:19",
    "features/023-lf-scala-generator/lf-scala-generator.feature:39",
    "features/023-lf-scala-generator/lf-scala-generator.feature:64",
    "features/023-lf-scala-generator/lf-scala-generator.feature:99",
    "features/023-lf-scala-generator/lf-scala-generator.feature:111",
    "features/023-lf-scala-generator/lf-scala-generator.feature:185",
    "features/023-lf-scala-generator/lf-scala-generator.feature:201",
    "features/023-lf-scala-generator/lf-scala-generator.feature:288",
    "features/023-lf-scala-generator/lf-scala-generator.feature:308",
    "features/023-lf-scala-generator/lf-scala-generator.feature:322",
    "features/024-lf-exporter/lf-exporter.feature:7",
    "features/024-lf-exporter/lf-exporter.feature:23",
    "features/024-lf-exporter/lf-exporter.feature:63",
    "features/025-lf-diagrams/lf-diagrams.feature:25",
    "features/025-lf-diagrams/lf-diagrams.feature:31",
    "features/025-lf-diagrams/lf-diagrams.feature:51",
    "features/026-lfs-cli/lfs-cli.feature:36",
    "features/026-lfs-cli/lfs-cli.feature:53",
    "features/026-lfs-cli/lfs-cli.feature:60",
    "features/026-lfs-cli/lfs-cli.feature:87",
    "features/026-lfs-cli/lfs-cli.feature:110",
    "features/026-lfs-cli/lfs-cli.feature:126",
    "features/026-lfs-cli/lfs-cli.feature:133",
    "features/026-lfs-cli/lfs-cli.feature:151",
    "features/026-lfs-cli/lfs-cli.feature:157",
    "features/026-lfs-cli/lfs-cli.feature:169",
    "features/026-lfs-cli/lfs-cli.feature:178",
    "features/026-lfs-cli/lfs-cli.feature:215",
    "features/026-lfs-cli/lfs-cli.feature:241",
    "features/026-lfs-cli/lfs-cli.feature:253",
    "features/026-lfs-cli/lfs-cli.feature:263",
    "features/026-lfs-cli/lfs-cli.feature:318",
    "features/026-lfs-cli/lfs-cli.feature:330",
    "features/027-examples/examples.feature:104",
    "features/027-examples/examples.feature:181",
    "features/028-cross-family-conformance/cross-family-conformance.feature:9",
    "features/028-cross-family-conformance/cross-family-conformance.feature:22",
    "features/030-inheritance/inheritance.feature:41",
    "features/030-inheritance/inheritance.feature:46",
    "features/030-inheritance/inheritance.feature:70",
    "features/031-parameters/parameters.feature:15",
    "features/031-parameters/parameters.feature:68",
    "features/031-parameters/parameters.feature:98",
    "features/031-parameters/parameters.feature:109",
    "features/031-parameters/parameters.feature:225",
    "features/032-imports/imports.feature:15",
    "features/032-imports/imports.feature:64",
    "features/032-imports/imports.feature:87",
    "features/032-imports/imports.feature:105",
    "features/032-imports/imports.feature:225"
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
