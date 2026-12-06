package examples

import reactors.*
import reactors.lf.{Formatter, LfParser}
import reactors.tools.*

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

  def example(name: String): (() => Reactor, RunConfig) = mainOf(lfDir.resolve(s"$name.lf"), name)

/** Behaviour of the examples on one runtime; each `examples-*` module runs it with a blocking
  * `runSync` and its LF parser.
  */
abstract class ExamplesContract extends munit.FunSuite:
  import Examples.*

  given parser: LfParser

  /** Runs `main` to the end and returns the result, or throws the run's error. */
  def runSync(main: Reactor, cfg: RunConfig): RunResult

  /** Runs all federates of `main` and the RTI in this process (in memory); merged result. */
  def runFederationSync(main: Federation, cfg: RunConfig): RunResult

  private def ms(n: Long) = Tag(n * 1000000L, 0)

  private def run(name: String): RunResult =
    val (make, cfg) = example(name)
    runSync(make(), cfg)

  private def load(f: Path): LfProgram =
    LfProgram.load(f).fold(ds => fail(ds.mkString("\n")), identity)

  test("all examples and conformance programs validate"):
    val files = lfFiles(lfDir)
    assert(files.size >= 90, files.size.toString)
    files.foreach { f =>
      assertEquals(Validator.validate(load(f)).filter(_.isError), Vector.empty, f.toString)
    }

  test("FederatedPipeline (generated from LF): federates, at, @maxwait, @absent_after, after"):
    val (make, cfg) = example("FederatedPipeline")
    val main = make()
    val asm = Assembly.of(main)
    assertEquals(asm.federates.map(_.name), Vector("src", "scale", "sink"))
    assertEquals(
      asm.federates.map(_.federateSpec.get),
      Vector(
        FederateSpec(Host("127.0.0.1", 15201), None),
        FederateSpec(Host("127.0.0.1", 15202), Some(10.ms)),
        FederateSpec(Host("127.0.0.1", 15203), None)
      )
    )
    assertEquals(Transport.addresses(asm)(Transport.Rti), Host("127.0.0.1", 15200))
    assertEquals(asm.links.map(_.link.get.absentAfter), Vector(Duration.Zero, 2.ms))
    val r = runFederationSync(main.asInstanceOf[Federation], cfg)
    val seen = r.valuesOf("main.sink.seen").map((t, v) => t.time / 1000000L -> v)
    assertEquals(seen, (0 until 10).toVector.map(k => (10L * k + 5) -> 3 * (k + 1)))
    assertEquals(r.valuesOf("main.sink.late"), Vector.empty)

  private def norm(r: RunResult): Vector[TraceEntry] =
    r.trace.sortBy(e => (e.tag.time, e.tag.microstep, e.reaction))

  private def resilient(): RunResult =
    val (make, cfg) = example("ResilientFederation")
    runFederationSync(make().asInstanceOf[Federation], cfg)

  test("ResilientFederation: a crashed job restarts the bank; a hang switches to the backup"):
    val r = resilient()
    assertEquals(r.unhandled, Vector.empty)
    def at(port: String) =
      r.valuesOf(port).map((t, v) => (t.time / 1000000L, t.microstep, v))
    // Request 13 crashes its job at 5 ms: the bank restarts empty; every other request is
    // answered (2 * req) 5 ms after it arrives.
    assertEquals(
      at("main.pool.log"),
      Vector(
        (
          5L,
          1L,
          Fault
            .Crashed(
              "main.pool.bank.r1",
              "main.pool.bank.r1.reaction_1",
              "java.lang.IllegalArgumentException: bad request 13"
            )
            .toString
        )
      )
    )
    assertEquals(
      r.valuesOf("main.pool.out").map((t, v) => (t.time / 1000000L, v)),
      Vector(5L -> 6, 15L -> 4, 20L -> 2, 25L -> 0, 30L -> 8, 35L -> 10, 40L -> 12)
    )
    // The primary hangs from 40 ms; its watchdog (armed at 30 ms) expires at 55 ms.
    assertEquals(
      at("main.ctl.log"),
      Vector((55L, 1L, Fault.WatchdogExpired("main.ctl.p", "main.ctl.p.alive").toString))
    )
    assertEquals(
      r.valuesOf("main.ctl.applied").map((t, v) => (t.time / 1000000L, v)),
      Vector(0L -> 0, 10L -> 12, 20L -> 4, 30L -> 16) ++ (60L to 90L by 10L).map(_ -> 12)
    )

  test("ResilientFederation: the Scala DSL twin with the library DynamicBank gives the same trace"):
    val (_, cfg) = example("ResilientFederation")
    val dsl = runFederationSync(ResilientDsl.ResilientFederation(), cfg)
    assertEquals(norm(dsl), norm(resilient()))
    val asm = Assembly.of(ResilientDsl.ResilientFederation())
    assertEquals(asm.federates.map(_.name), Vector("src", "pool", "ctl"))

  test("formatter round trip: formatted LF parses to the same program (normalized)"):
    (named ++ federated).foreach { name =>
      val file = s"$name.lf"
      val source = load(lfDir.resolve(file))
      val text = Formatter.format(source.model)
      val again = parser.parse(text).fold(e => fail(s"$file: ${e.message}\n$text"), identity)
      val canon = Canon(source.classes.values.map(_.cls))
      assertEquals(
        again.reactors.map(canon.reactor),
        source.model.reactors.map(canon.reactor),
        s"$file\n$text"
      )
      assertEquals(canon.target(again.target), canon.target(source.model.target), file)
    }

  test("HelloWorld runs"):
    assertEquals(
      run("HelloWorld").valuesOf("main.greeting").map(_._2),
      Vector(
        "Hello World #1 at 0",
        "Hello World #2 at 1 s",
        "Hello World #3 at 2 s",
        "Hello World #4 at 3 s"
      )
    )

  test("Pipeline: after 10 ms, scaled by 3"):
    val logs = run("Pipeline").valuesOf("main.p.log").map(_._2)
    assertEquals(logs.head, "(10000000, 0) 3")
    assertEquals(logs.size, 10)

  test("Modes: history and reset"):
    val got = run("Modes").valuesOf("main.m.out").map((t, v) => (t.time / 1000000L, t.microstep, v))
    assertEquals(
      got.map(_._3),
      Vector("one", "one", "one", "two", "two", "two", "one", "one", "one", "two")
    )
    assertEquals(got(3), (250L, 1L, "two"))
    assertEquals(got(6), (550L, 0L, "one"))

  test("BankMesh: interleaved mesh, broadcast, pure reaction"):
    val r = run("BankMesh")
    assertEquals(r.valuesOf("main.nodes[0].got").map(_._2), Vector("0,10,20"))
    assertEquals(r.valuesOf("main.nodes[2].got").map(_._2), Vector("2,12,22"))
    assertEquals(r.valuesOf("main.sum.total").map(_._2), Vector(21))

  test("Spacing: min_spacing defer and shutdown at starvation"):
    val r = run("Spacing")
    assertEquals(r.valuesOf("main.out"), Vector(ms(100) -> 1, ms(110) -> 2, ms(120) -> 3))
    assertEquals(r.valuesOf("main.late").map(_._2), Vector("done at 120 ms"))

  test("Sieve: a filter per prime, created at run time"):
    val r = run("Sieve")
    val primes = r.valuesOf("main.found.out").map(_._2)
    assertEquals(primes.take(10), Vector(2, 3, 5, 7, 11, 13, 17, 19, 23, 29))
    assertEquals(primes.size, 26) // numbers 2..102 at 0..100 ms; 26 primes up to 101
    assert(r.trace.exists(_.reaction == "main.f97.reaction_1"), "filter for 97 ran")

  test("ActorCreation: one actor per tick, each answers once, then the sink stops"):
    val r = run("ActorCreation")
    assertEquals(r.valuesOf("main.sink.total").map(_._2), Vector(45))
    (0 until 10).foreach { i =>
      assertEquals(r.valuesOf(s"main.a$i.out").map(_._2), Vector(i))
    }

  test("PrimaryBackup: restart after a crash, backup after a hang"):
    val r = run("PrimaryBackup")
    val applied = r.valuesOf("main.act.applied").map((t, v) => (t.time / 1000000L, v))
    // Primary (2 * reading) until it crashes at 40 ms (restart) and hangs from 120 ms; the
    // watchdog expires at 135 ms; the backup (1 * reading) from 140 ms.
    val primary =
      Vector(0, 10, 20, 30, 50, 60, 70, 80, 90, 100, 110).map(t => (t.toLong, 2 * (t / 10 + 1)))
    val backup = (140 to 200 by 10).map(t => (t.toLong, t / 10 + 1)).toVector
    assertEquals(applied, primary ++ backup)
    val log = r.valuesOf("main.log.line").map((t, v) => (t.time / 1000000L, t.microstep, v))
    assertEquals(
      log,
      Vector(
        (
          40L,
          1L,
          Fault
            .Crashed(
              "main.p",
              "main.p.reaction_1",
              "java.lang.IllegalArgumentException: bad reading -1"
            )
            .toString
        ),
        (135L, 1L, Fault.WatchdogExpired("main.p", "main.p.alive").toString)
      )
    )

  test("Scala -> LF round trip: exported LF equals the source LF (normalized)"):
    (named ++ federated).foreach { name =>
      val file = s"$name.lf"
      val (make, cfg) = example(name)
      val text = LfExporter.toLf(make(), Some(cfg)).fold(es => fail(es.mkString("\n")), identity)
      val exported = parser.parse(text).fold(e => fail(s"$file: ${e.message}\n$text"), identity)
      val source = load(lfDir.resolve(file))
      val sourceClasses = source.classes.values.map(_.cls).map(c => c.name -> c).toMap
      val canon = Canon(sourceClasses.values)
      exported.reactors.foreach { c =>
        val orig = sourceClasses.getOrElse(c.name, fail(s"$file: no class ${c.name}"))
        assertEquals(canon.reactor(c), canon.reactor(orig), s"$file: class ${c.name}\n$text")
      }
      assertEquals(
        canon.target(exported.target),
        canon.target(source.model.target),
        s"$file: target"
      )
    }

  test("all conformance programs are found"):
    assert(conformance.size >= 80, conformance.size.toString)

  /** LF tests ported from the C target. Each program checks itself and throws on a wrong result. */
  conformance.foreach { f =>
    test(s"conformance: ${f.getFileName.toString.stripSuffix(".lf")}"):
      val main = load(f).mainClass.getOrElse(fail(s"$f: no main reactor")).name
      val (make, cfg) = mainOf(f, main)
      runSync(make(), cfg.copy(fast = true))
  }
