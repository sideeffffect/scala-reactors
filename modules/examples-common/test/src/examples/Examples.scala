package examples

import reactors.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The LF programs in `modules/examples-common/lf/`, generated at build time by an `examples-*`
  * module into one package per file (`lfs-* gen-scala --tree`): `Pipeline.lf` ->
  * `examples.pipeline`, `conformance/lib/Count.lf` -> `examples.conformance.lib.count`.
  */
object Examples:
  val lfDir: Path =
    Path
      .of(sys.env.getOrElse("REPO_ROOT", "."))
      .toAbsolutePath
      .normalize
      .resolve("modules/examples-common/lf")

  def lfFiles(dir: Path): Vector[Path] =
    Files.walk(dir).iterator.asScala.filter(_.toString.endsWith(".lf")).toVector.sortBy(_.toString)

  /** The conformance programs, without the library files in `lib/`. */
  val conformance: Vector[Path] =
    val dir = lfDir.resolve("conformance")
    lfFiles(dir).filterNot(f => dir.relativize(f).startsWith("lib"))

  /** `conformance/lib/Count.lf` -> `examples.conformance.lib.count`. */
  def packageOf(f: Path): String =
    val rel = lfDir.relativize(f.toAbsolutePath.normalize)
    val parts = rel.iterator.asScala.map(_.toString).toVector
    val last = parts.last.stripSuffix(".lf").toLowerCase.filter(_.isLetterOrDigit)
    ("examples" +: parts.init.map(_.toLowerCase) :+ last).mkString(".")

  /** A fresh program and its config, from the generated `<Main>Main` object of an LF file. */
  def mainOf(f: Path, main: String): (() => Reactor, RunConfig) =
    val c = Class.forName(s"${packageOf(f)}.${main}Main$$")
    val obj = c.getField("MODULE$").get(null)
    (
      () => c.getMethod("program").invoke(obj).asInstanceOf[Reactor],
      c.getMethod("config").invoke(obj).asInstanceOf[RunConfig]
    )

  /** The execution time of the bodies of a program of an LF file: `BodyTime.Virtual` of the
    * generated `cost` (LF `@wcet`), or `BodyTime.Real` if the program has no `@wcet`.
    */
  def bodyTimeOf(f: Path, main: String): Reactor => BodyTime =
    val c = Class.forName(s"${packageOf(f)}.${main}Main$$")
    val obj = c.getField("MODULE$").get(null)
    c.getMethods.find(m => m.getName == "cost" && m.getParameterCount == 1) match
      case None    => _ => BodyTime.Real
      case Some(m) =>
        p => BodyTime.Virtual(m.invoke(obj, p).asInstanceOf[(String, Tag) => Duration])

  /** As [[bodyTimeOf]], for an [[example]] by name. */
  def bodyTime(name: String): Reactor => BodyTime =
    bodyTimeOf(lfDir.resolve(s"$name.lf"), name.split('/').last)

  /** The top-level examples with a main reactor of the same name. */
  val named: Vector[String] =
    Vector(
      "HelloWorld",
      "Pipeline",
      "Modes",
      "BankMesh",
      "Spacing",
      "Sieve",
      "ActorCreation",
      "PrimaryBackup"
    )

  /** Federated examples: they run only through the federated runners. */
  val federated: Vector[String] = Vector("FederatedPipeline", "ResilientFederation")

  /** `Pipeline` or a path in `lf/`, such as `generator/StpFallback`; the main reactor has the file
    * name.
    */
  def example(name: String): (() => Reactor, RunConfig) =
    mainOf(lfDir.resolve(s"$name.lf"), name.split('/').last)
