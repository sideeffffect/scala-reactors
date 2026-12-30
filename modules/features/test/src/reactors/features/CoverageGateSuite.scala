package reactors.features

import com.chilipiper.allium.circe.AlliumJson
import com.chilipiper.allium.cli.{AlliumCli, Release}
import com.chilipiper.allium.coverage.{AnnotationObligations, Coverage, SpecPlan}
import com.chilipiper.allium.gate.{AlliumLint, ObligationGate}
import com.chilipiper.allium.gherkin.{Feature, GherkinCoverage}
import com.chilipiper.allium.model.{Layout, Problem, SpecName, SpecRef}
import com.chilipiper.allium.model.syntax.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The rules of `AGENTS.md`: each feature directory `features/NNN-name` has the Allium spec
  * `NNN-name.allium`, the document `NNN-name.md` and scenarios (1:1:1), every obligation of every
  * spec has a scenario, and the specs pass `allium check`.
  *
  * `ObligationGate.run` and `lint` of scala-allium 0.1.0 accept only specs directly in one
  * directory, so the suite makes the same steps with the specs of all feature directories.
  */
class CoverageGateSuite extends munit.FunSuite:

  override val munitTimeout = scala.concurrent.duration.Duration(10, "min")

  private lazy val cli =
    AlliumCli.download(Release.latest, Repo.root.resolve("out/allium-cli")).orThrow

  /** The data files, in `features/`. A problem shows a spec as `features/NNN-name.allium`; the file
    * is `features/NNN-name/NNN-name.allium`.
    */
  private val layout =
    val dir = Path.of("features")
    Layout(
      specsDir = dir,
      outOfScope = Some(dir.resolve("out-of-scope.json")),
      superseded = Some(dir.resolve("superseded.json")),
      pending = Some(dir.resolve("pending.json"))
    )

  private lazy val specs: List[SpecRef] =
    Repo.featureDirs.toList.map { d =>
      val name = SpecName.parse(d.getFileName.toString).fold(e => fail(s"$d: $e"), identity)
      Layout(specsDir = Repo.root.relativize(d)).spec(name)
    }

  private lazy val parsed =
    specs.map(s => s -> AlliumJson.parse(cli.parse(Repo.root, s.file).orThrow).orThrow)

  /** The files under `features/` with this suffix, relative to `features/`. */
  private def files(suffix: String): Set[String] =
    val stream = Files.walk(Repo.features)
    try
      stream.iterator.asScala
        .filter(p => Files.isRegularFile(p) && p.toString.endsWith(suffix))
        .map(Repo.features.relativize(_).toString)
        .toSet
    finally stream.close()

  test("each feature has a spec, a document and scenarios (1:1:1)") {
    val names = Repo.featureDirs.map(_.getFileName.toString).toSet
    assert(names.nonEmpty)
    assertEquals(files(".allium"), names.map(n => s"$n/$n.allium"), "specs vs feature directories")
    assertEquals(files(".md"), names.map(n => s"$n/$n.md"), "documents vs feature directories")
    Repo.featureDirs.foreach { d =>
      val n = Files.list(d).iterator.asScala.count(_.toString.endsWith(".feature"))
      assert(n > 0, s"$d has no .feature file")
    }
  }

  test("every obligation is covered by a scenario") {
    val features = Feature.readAll(Repo.root)
    val plans = parsed.map { (s, p) =>
      val plan = AlliumJson.plan(cli.plan(Repo.root, s.file).orThrow).orThrow
      SpecPlan(s.name, AnnotationObligations.add(plan, p))
    }
    val exclusions = ObligationGate(cli, Repo.root, layout).exclusions.orThrow
    val reconciled =
      Coverage.reconcile(plans, GherkinCoverage.markers(features), exclusions, layout)
    val result =
      reconciled.copy(problems = GherkinCoverage.problems(features) ++ reconciled.problems)
    assert(result.isClean, result.summary)
  }

  test("the specs pass allium check and the lint checks") {
    val reports = AlliumJson.check(cli.check(Repo.root, specs.map(_.file)).orThrow).orThrow
    val problems = AlliumLint.failing(reports) ++
      AlliumLint.undeclaredConfigReferences(parsed.map((s, p) => s -> p.module))
    assert(problems.isEmpty, Problem.summary(problems))
  }
