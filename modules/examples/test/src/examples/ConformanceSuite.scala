package examples

import munit.CatsEffectSuite
import reactors.*
import reactors.typelevel.Runtime
import reactors.tools.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** LF tests ported from the C target (`modules/examples/lf/conformance/`). Each program checks
  * itself and throws on a wrong result. Generated Scala lives in
  * `modules/examples/src/examples/conformance/`, one package per LF file.
  */
class ConformanceSuite extends CatsEffectSuite:
  given reactors.lf.LfParser = reactors.lf.typelevel.Parser

  private val root = Path.of(sys.env.getOrElse("REPO_ROOT", ".")).toAbsolutePath.normalize
  private val lfDir = root.resolve("modules/examples/lf/conformance")
  private val genDir = root.resolve("modules/examples/src/examples/conformance")

  private def relOf(file: String): Path = lfDir.relativize(Path.of(file))

  /** `lib/Count.lf` -> `examples.conformance.lib.count`. */
  def packageOf(file: String): String =
    val rel = relOf(file)
    val parts = (0 until rel.getNameCount).map(i => rel.getName(i).toString)
    val last = parts.last.stripSuffix(".lf").toLowerCase.filter(_.isLetterOrDigit)
    (Vector("examples", "conformance") ++ parts.init.map(_.toLowerCase) :+ last).mkString(".")

  private val lfFiles: Vector[Path] =
    Files
      .walk(lfDir)
      .iterator
      .asScala
      .filter(_.toString.endsWith(".lf"))
      .toVector
      .sortBy(_.toString)

  private val tests: Vector[Path] = lfFiles.filterNot(f => relOf(f.toString).startsWith("lib"))

  private def load(f: Path): LfProgram =
    LfProgram.load(f).fold(ds => fail(ds.mkString("\n")), identity)

  test("generated Scala matches the committed files (UPDATE_GOLDEN=1 rewrites them)"):
    val update = sys.env.get("UPDATE_GOLDEN").contains("1")
    val stale = lfFiles.flatMap { f =>
      val prog = load(f)
      val opts = ScalaGenerator.Options("reactors.typelevel", packageOf(prog.file), Some(packageOf))
      val src = ScalaGenerator.generate(prog, opts).fold(ds => fail(ds.mkString("\n")), identity)
      val rel = relOf(prog.file)
      val target = genDir.resolve(rel.toString.stripSuffix(".lf") + ".scala")
      val same = Files.exists(target) && Files.readString(target) == src
      if !same && update then
        Files.createDirectories(target.getParent)
        Files.writeString(target, src)
      Option.unless(same)(rel.toString)
    }
    if !update then assertEquals(stale, Vector.empty)

  test("all conformance programs validate"):
    lfFiles.foreach { f =>
      val ds = Validator.validate(load(f))
      assertEquals(ds.filter(_.isError), Vector.empty, f.toString)
    }

  tests.foreach { f =>
    val name = f.getFileName.toString.stripSuffix(".lf")
    test(s"conformance: $name"):
      val prog = load(f)
      val main = prog.mainClass.getOrElse(fail(s"$f: no main reactor")).name
      val cls = Class.forName(s"${packageOf(prog.file)}.${main}Main$$")
      val obj = cls.getField("MODULE$").get(null)
      val reactor = cls.getMethod("program").invoke(obj).asInstanceOf[Reactor]
      val cfg = cls.getMethod("config").invoke(obj).asInstanceOf[RunConfig]
      Runtime.run(reactor, cfg.copy(fast = true)).void
  }
