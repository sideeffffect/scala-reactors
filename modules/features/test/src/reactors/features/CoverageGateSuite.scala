package reactors.features

import com.chilipiper.allium.cli.{AlliumCli, Release}
import com.chilipiper.allium.gate.ObligationGate
import com.chilipiper.allium.gherkin.{Feature, GherkinCoverage}
import com.chilipiper.allium.model.{Layout, Problem, SpecFiles}
import com.chilipiper.allium.model.syntax.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The rules of `AGENTS.md`: each feature directory `features/NNN-name` has the Allium spec
  * `NNN-name.allium`, the document `NNN-name.md` and scenarios (1:1:1), every obligation of every
  * spec has a scenario, and the specs pass `allium check`.
  */
class CoverageGateSuite extends munit.FunSuite:

  override val munitTimeout = scala.concurrent.duration.Duration(10, "min")

  private lazy val gate =
    val cli = AlliumCli.download(Release.latest, Repo.root.resolve("out/allium-cli")).orThrow
    val features = Path.of("features")
    val layout = Layout(
      specsDir = features,
      outOfScope = Some(features.resolve("out-of-scope.json")),
      specFiles = SpecFiles.PerDirectory
    )
    ObligationGate(cli, Repo.root, layout)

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
    val features = Feature.readAll(gate.root)
    val result =
      gate.run(GherkinCoverage.markers(features), GherkinCoverage.problems(features)).orThrow
    assert(result.isClean, result.summary)
  }

  test("the specs pass allium check and the lint checks") {
    val problems = gate.lint.orThrow
    assert(problems.isEmpty, Problem.summary(problems))
  }
