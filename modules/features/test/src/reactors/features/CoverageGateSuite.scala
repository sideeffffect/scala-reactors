package reactors.features

import com.chilipiper.allium.cli.{AlliumCli, Release}
import com.chilipiper.allium.gate.ObligationGate
import com.chilipiper.allium.gherkin.{Feature, GherkinCoverage}
import com.chilipiper.allium.model.Problem
import com.chilipiper.allium.model.syntax.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The rules of `AGENTS.md`: each feature has an Allium spec, a document and a feature directory
  * (1:1:1), every obligation of every spec has a scenario, and the specs pass `allium check`.
  */
class CoverageGateSuite extends munit.FunSuite:

  override val munitTimeout = scala.concurrent.duration.Duration(10, "min")

  private lazy val gate =
    val cli = AlliumCli.download(Release.latest, Repo.root.resolve("out/allium-cli")).orThrow
    ObligationGate(cli, Repo.root)

  private def names(dir: Path, suffix: String): Set[String] =
    Files
      .list(dir)
      .iterator
      .asScala
      .map(_.getFileName.toString)
      .filter(_.endsWith(suffix))
      .map(_.stripSuffix(suffix))
      .toSet

  test("each feature has a spec, a document and scenarios (1:1:1)") {
    val specs = names(Repo.specs, ".allium")
    val docs = names(Repo.root.resolve("docs/features"), ".md")
    val dirs = Repo.featureDirs.map(_.getFileName.toString).toSet
    assert(specs.nonEmpty)
    assertEquals(docs, specs, "docs/features/*.md vs specs/*.allium")
    assertEquals(dirs, specs, "features/* vs specs/*.allium")
    Repo.featureDirs.foreach { d =>
      val n = Files.list(d).iterator.asScala.count(_.toString.endsWith(".feature"))
      assert(n > 0, s"$d has no .feature file")
    }
  }

  test("every obligation is covered by a scenario") {
    val features = Feature.readAll(gate.root)
    val result =
      gate.run(GherkinCoverage.markers(features), GherkinCoverage.problems(features)).orThrow
    assert(result.isClean, result.summary)
  }

  test("the specs pass allium check and the lint checks") {
    val problems = gate.lint.orThrow
    assert(problems.isEmpty, Problem.summary(problems))
  }
