package crosscheck

import cats.effect.unsafe.implicits.global
import reactors.*
import examples.Examples
import reactors.tools.LfProgram
import _root_.zio.blocks.async.*

import java.nio.file.{Files, Path}

/** The LF conformance programs and examples on both runtimes: each runs without error, and in fast
  * mode both runtimes give the same trace and final tag.
  */
class CrossRuntimeSuite extends munit.FunSuite:
  given reactors.lf.LfParser = reactors.lf.zio.Parser

  private def typelevel(r: Reactor, cfg: RunConfig): RunResult =
    reactors.typelevel.Runtime.run(r, cfg).unsafeRunSync()
  private def zio(r: Reactor, cfg: RunConfig): RunResult =
    reactors.zio.Runtime.run(r, cfg).block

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
    val z = zio(make(), fast)
    if sameTrace then
      assertEquals(z.trace, t.trace, name)
      assertEquals(z.finalTag, t.finalTag, name)

  Examples.conformance.foreach { f =>
    val name = f.getFileName.toString.stripSuffix(".lf")
    test(s"conformance on both runtimes: $name"):
      val prog = LfProgram.load(f).fold(ds => fail(ds.mkString("\n")), identity)
      val main = prog.mainClass.getOrElse(fail(s"$f: no main reactor")).name
      val (make, cfg) = Examples.mainOf(f, main)
      check(name, make, cfg, sameTrace = !timingDependent(prog))
  }

  Examples.named.foreach { n =>
    test(s"example on both runtimes: $n"):
      val (make, cfg) = Examples.example(n)
      check(n, make, cfg, sameTrace = true)
  }

  reactors.SupervisionPrograms.deterministic.foreach { (n, make) =>
    test(s"supervision on both runtimes: $n"):
      val cfg = RunConfig(timeout = Some(75.ms))
      check(n, make, cfg, sameTrace = true)
      check(n, make, cfg.copy(workers = 4), sameTrace = true)
  }

  reactors.InterplayPrograms.deterministic.foreach { (n, make) =>
    test(s"interplay on both runtimes, 1 and 4 workers: $n"):
      val cfg = RunConfig(fast = true, timeout = Some(75.ms))
      val t1 = typelevel(make(), cfg)
      val runs = Vector(
        typelevel(make(), cfg.copy(workers = 4)),
        zio(make(), cfg),
        zio(make(), cfg.copy(workers = 4))
      )
      runs.foreach { r =>
        assertEquals(r.trace, t1.trace, n)
        assertEquals(r.finalTag, t1.finalTag, n)
      }
  }
