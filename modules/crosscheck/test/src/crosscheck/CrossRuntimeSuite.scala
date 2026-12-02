package crosscheck

import cats.effect.unsafe.implicits.global
import reactors.*
import reactors.tools.LfProgram
import zio.blocks.async.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The LF conformance programs and examples on both runtimes: each runs without error, and in fast
  * mode both runtimes give the same trace and final tag.
  */
class CrossRuntimeSuite extends munit.FunSuite:
  given reactors.lf.LfParser = reactors.lf.zioblocks.Parser

  private val root = Path.of(sys.env.getOrElse("REPO_ROOT", ".")).toAbsolutePath.normalize
  private val lfDir = root.resolve("modules/examples/lf/conformance")

  /** As `examples.ConformanceSuite.packageOf`: `lib/Count.lf` -> `examples.conformance.lib.count`.
    */
  private def packageOf(f: Path): String =
    val rel = lfDir.relativize(f)
    val parts = (0 until rel.getNameCount).map(i => rel.getName(i).toString)
    val last = parts.last.stripSuffix(".lf").toLowerCase.filter(_.isLetterOrDigit)
    (Vector("examples", "conformance") ++ parts.init.map(_.toLowerCase) :+ last).mkString(".")

  /** A fresh program and its config, from a generated `...Main` object. */
  private def mainOf(cls: String): (() => Reactor, RunConfig) =
    val c = Class.forName(cls + "$")
    val obj = c.getField("MODULE$").get(null)
    (
      () => c.getMethod("program").invoke(obj).asInstanceOf[Reactor],
      c.getMethod("config").invoke(obj).asInstanceOf[RunConfig]
    )

  private def typelevel(r: Reactor, cfg: RunConfig): RunResult =
    reactors.typelevel.Runtime.run(r, cfg).unsafeRunSync()
  private def zioBlocks(r: Reactor, cfg: RunConfig): RunResult =
    reactors.zioblocks.Runtime.run(r, cfg).block

  /** Programs whose fast-mode trace depends on thread timing: enclaves that run free and stop at
    * the max started tag (see the wiki, Runtime Implementation, Enclaves), and physical actions
    * scheduled from other threads.
    */
  private def timingDependent(prog: LfProgram): Boolean =
    val text = Files.readString(Path.of(prog.file))
    text.contains("@enclave") || text.contains("physical action")

  private def check(name: String, make: () => Reactor, cfg: RunConfig, sameTrace: Boolean)(using
      munit.Location
  ): Unit =
    val fast = cfg.copy(fast = true)
    val t = typelevel(make(), fast)
    val z = zioBlocks(make(), fast)
    if sameTrace then
      assertEquals(z.trace, t.trace, name)
      assertEquals(z.finalTag, t.finalTag, name)

  private val conformance: Vector[Path] =
    Files
      .walk(lfDir)
      .iterator
      .asScala
      .filter(f => f.toString.endsWith(".lf") && !lfDir.relativize(f).startsWith("lib"))
      .toVector
      .sortBy(_.toString)

  test("all conformance programs are found"):
    assert(conformance.size >= 80, conformance.size.toString)

  conformance.foreach { f =>
    val name = f.getFileName.toString.stripSuffix(".lf")
    test(s"conformance on both runtimes: $name"):
      val prog = LfProgram.load(f).fold(ds => fail(ds.mkString("\n")), identity)
      val main = prog.mainClass.getOrElse(fail(s"$f: no main reactor")).name
      val (make, cfg) = mainOf(s"${packageOf(f)}.${main}Main")
      check(name, make, cfg, sameTrace = !timingDependent(prog))
  }

  Vector("HelloWorld", "Pipeline", "Modes", "BankMesh", "Spacing").foreach { n =>
    test(s"example on both runtimes: $n"):
      val (make, cfg) = mainOf(s"examples.gen.${n}Main")
      check(n, make, cfg, sameTrace = true)
  }
