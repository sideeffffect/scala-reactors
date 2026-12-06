package reactors.features

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The repository layout the features use. */
object Repo:
  val root: Path = Path.of(sys.env.getOrElse("REPO_ROOT", ".")).toAbsolutePath.normalize
  val features: Path = root.resolve("features")
  val specs: Path = root.resolve("specs")

  /** The LF test corpus: `LF_CORPUS`, else `~/Projects/lingua-franca/test`. */
  val lfCorpusRoot: Path = sys.env
    .get("LF_CORPUS")
    .map(Path.of(_))
    .getOrElse(Path.of(sys.props("user.home"), "Projects", "lingua-franca", "test"))

  def lfCorpusPresent: Boolean = Files.isDirectory(lfCorpusRoot)

  /** The feature directories, one per spec: `features/NNN-name`. */
  def featureDirs: Vector[Path] =
    Files.list(features).iterator.asScala.filter(Files.isDirectory(_)).toVector.sortBy(_.toString)

/** Runs the scenarios of every feature directory with the glue of one family: one munit test per
  * feature, so a failure names the feature.
  */
abstract class FeatureRunner extends munit.FunSuite:

  /** The package of the family's glue class. */
  def gluePackage: String

  /** Which scenarios run. `@cross` scenarios need both families in one JVM: `crosscheck` runs them.
    * `@lf-corpus` scenarios need the LF test corpus: without it they are skipped, with a notice.
    */
  def tags: String =
    if Repo.lfCorpusPresent then "not @cross"
    else
      println(s"LF_CORPUS: no corpus at ${Repo.lfCorpusRoot}: @lf-corpus scenarios are SKIPPED")
      "not @cross and not @lf-corpus"

  /** The feature directories to run. */
  def dirs: Vector[java.nio.file.Path] = Repo.featureDirs

  override val munitTimeout = scala.concurrent.duration.Duration(10, "min")

  dirs.foreach { dir =>
    test(dir.getFileName.toString) {
      val out = java.io.ByteArrayOutputStream()
      val args = Array(
        "--glue",
        gluePackage,
        "--tags",
        tags,
        "--plugin",
        "summary",
        "--monochrome",
        dir.toString
      )
      // Initialise Console before the redirect: Console.out keeps the System.out of its first use.
      Console.flush()
      val oldOut = System.out
      val status =
        try
          System.setOut(java.io.PrintStream(out, true, "UTF-8"))
          io.cucumber.core.cli.Main.run(args, getClass.getClassLoader)
        finally System.setOut(oldOut)
      val report = out.toString("UTF-8")
      println(report)
      assertEquals(status.toInt, 0, report)
      // A run without scenarios (a glue or path mistake) passes in Cucumber: fail it here.
      assert(!report.linesIterator.exists(_.startsWith("0 scenarios")), report)
    }
  }
