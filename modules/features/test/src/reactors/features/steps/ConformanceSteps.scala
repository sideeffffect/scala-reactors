package reactors.features.steps

import examples.Examples
import reactors.*
import reactors.features.{Repo, Steps, World}
import reactors.lf.LfParser
import reactors.tools.{LfProgram, ScalaGenerator}

import java.nio.file.{Files, Path}
import java.security.MessageDigest
import scala.jdk.CollectionConverters.*

/** The references of `features/028-cross-family-conformance/golden/`: a trace per deterministic
  * program (`traces/<group>/<name>.trace`) and the AST and generated-Scala digests per LF file
  * (`parsers.tsv`). A check never writes a reference: a missing or different reference fails.
  * Regenerate them explicitly from the Typelevel family (the reference family, as for 020) with
  * `CONFORMANCE_REFERENCE_UPDATE=1 ./mill features-typelevel.test`, then review the diff; the ZIO
  * family only compares.
  */
object Reference:
  val dir: Path = Repo.features.resolve("028-cross-family-conformance/golden")
  val traces: Path = dir.resolve("traces")
  val parsers: Path = dir.resolve("parsers.tsv")
  val UpdateHint = "regenerate with CONFORMANCE_REFERENCE_UPDATE=1 ./mill features-typelevel.test"

  /** True when the references are regenerated: only the reference family writes. */
  def updating(family: String): Boolean =
    family == "typelevel" && sys.env.get("CONFORMANCE_REFERENCE_UPDATE").contains("1")

  /** A program of the cross-family check. `bodyTime`: its LF `@wcet` body times. */
  final case class Program(
      group: String,
      name: String,
      make: () => Reactor,
      cfg: RunConfig,
      bodyTime: Reactor => BodyTime = _ => BodyTime.Real
  ):
    def file: Path = traces.resolve(group).resolve(s"$name.trace")

    /** Runs a fresh program with `cfg`. */
    def run(family: reactors.features.Family, cfg: RunConfig): RunResult =
      val p = make()
      family.runSync(p, cfg, bodyTime(p))

  /** The trace as text: one line per executed reaction, then the final tag. */
  def show(r: RunResult): String =
    (r.trace.map(_.toString) :+ s"final ${r.finalTag}").mkString("", "\n", "\n")

  /** `None` when `got` equals the reference in `file` (or `update` writes it); otherwise what is
    * wrong.
    */
  def compare(file: Path, got: String, update: Boolean): Option[String] =
    if update then
      if !Files.exists(file) || Files.readString(file) != got then
        Files.createDirectories(file.getParent)
        Files.writeString(file, got): Unit
      None
    else if Files.exists(file) then
      val exp = Files.readString(file)
      Option.when(exp != got) {
        val (e, g) = (exp.linesIterator.toVector, got.linesIterator.toVector)
        val i = e.indices.find(i => g.lift(i) != e.lift(i)).getOrElse(e.size)
        s"${dir.relativize(file)}: line ${i + 1}: expected '${e.lift(i).getOrElse("<end>")}', " +
          s"got '${g.lift(i).getOrElse("<end>")}'"
      }
    else Some(s"${dir.relativize(file)}: no reference; $UpdateHint")

  def sha256(s: String): String =
    MessageDigest
      .getInstance("SHA-256")
      .digest(s.getBytes("UTF-8"))
      .map(b => f"${b & 0xff}%02x")
      .mkString

  /** `path -> (ast digest, scala digest)` of `parsers.tsv`. */
  def parserRows: Map[String, (String, String)] =
    if !Files.exists(parsers) then Map.empty
    else
      Files
        .readAllLines(parsers)
        .asScala
        .toVector
        .filter(_.nonEmpty)
        .map(_.split("\t").toList)
        .collect { case List(p, a, s) => p -> (a, s) }
        .toMap

  def writeParserRows(rows: Map[String, (String, String)]): Unit =
    Files.createDirectories(dir)
    val lines = rows.toVector.sortBy(_._1).map { case (p, (a, s)) => s"$p\t$a\t$s" }
    Files.writeString(parsers, lines.mkString("", "\n", "\n")): Unit

  /** Programs whose fast-mode trace depends on thread timing: enclaves that run free and stop at
    * the max started tag, and physical actions scheduled from other threads.
    */
  def timingDependent(f: Path): Boolean =
    val text = Files.readString(f)
    text.contains("@enclave") || text.contains("physical action")

  private def mainOf(f: Path)(using LfParser): Program =
    val prog = LfProgram.load(f).fold(ds => throw AssertionError(ds.mkString("\n")), identity)
    val main = prog.mainClass.getOrElse(throw AssertionError(s"$f: no main reactor")).name
    val (make, cfg) = Examples.mainOf(f, main)
    val name = f.getFileName.toString.stripSuffix(".lf")
    Program("conformance", name, make, cfg, Examples.bodyTimeOf(f, main))

  def conformance(using LfParser): Vector[Program] = Examples.conformance.map(mainOf)

  def deterministicConformance(using LfParser): Vector[Program] =
    Examples.conformance.filterNot(timingDependent).map(mainOf)

  def timingDependentConformance(using LfParser): Vector[Program] =
    Examples.conformance.filter(timingDependent).map(mainOf)

  def examples: Vector[Program] = Examples.named.map { n =>
    val (make, cfg) = Examples.example(n)
    Program("examples", n, make, cfg)
  }

  private val cfg75 = RunConfig(timeout = Some(75.ms))

  def supervision: Vector[Program] =
    SupervisionPrograms.deterministic.map((n, make) => Program("supervision", n, make, cfg75))

  def interplay: Vector[Program] =
    InterplayPrograms.deterministic.map((n, make) => Program("interplay", n, make, cfg75))

/** Steps of `features/028-cross-family-conformance`. */
trait ConformanceSteps extends World:
  import Reference.*

  private given LfParser = family.parser

  private var conformanceDir = Option.empty[Path]

  private def inputDir: Path =
    conformanceDir.getOrElse {
      val d = Files.createTempDirectory("conformance")
      conformanceDir = Some(d)
      d
    }

  After { (_: io.cucumber.scala.Scenario) =>
    conformanceDir.foreach(CliSteps.delete)
  }

  /** Runs each program in fast mode with each worker count; fails with every mismatch. */
  private def checkAll(programs: Vector[Program], workers: Vector[Int]): Unit =
    Steps.check(programs.nonEmpty, "no programs")
    val problems = for
      p <- programs
      w <- workers
      problem <-
        try
          compare(
            p.file,
            show(p.run(family, p.cfg.copy(fast = true, workers = w))),
            updating(family.name)
          )
        catch case e: Exception => Some(s"${p.group}/${p.name}: $e")
    yield s"[$w workers] $problem"
    Steps.equal(problems, Vector.empty, "programs that differ from their reference")

  Then("""a check of a trace against a missing reference fails and writes no reference""") { () =>
    val f = inputDir.resolve("missing.trace")
    val got = compare(f, "(0, 0) main.reaction_1\nfinal (0, 0)\n", update = false)
    Steps.check(got.exists(_.contains("no reference")), s"check passed: $got")
    Steps.check(!Files.exists(f), "the check wrote a reference")
  }

  Then(
    """a regeneration writes a missing reference, a check of the same trace passes, and a check of another trace fails"""
  ) { () =>
    val f = inputDir.resolve("sub/regenerated.trace")
    val trace = "(0, 0) main.reaction_1\nfinal (0, 0)\n"
    Steps.equal(compare(f, trace, update = true), None, "regeneration")
    Steps.equal(Files.readString(f), trace, "written reference")
    Steps.equal(compare(f, trace, update = false), None, "check of the same trace")
    val other = compare(f, "(0, 0) main.reaction_2\nfinal (0, 0)\n", update = false)
    Steps.check(other.exists(_.contains("line 1")), s"a different trace passed: $other")
    Steps.equal(Files.readString(f), trace, "reference after a failed check")
  }

  Then(
    """each deterministic conformance program, run in fast mode with {int} worker(s), gives its reference trace and final tag"""
  ) { (w: Int) => checkAll(deterministicConformance, Vector(w)) }

  Then(
    """each example with a main reactor, run in fast mode with {int} worker(s), gives its reference trace and final tag"""
  ) { (w: Int) => checkAll(examples, Vector(w)) }

  Then(
    """each supervision program, run in fast mode with {int} and with {int} workers, gives its reference trace and final tag"""
  ) { (a: Int, b: Int) => checkAll(supervision, Vector(a, b)) }

  Then(
    """each interplay program, run in fast mode with {int} and with {int} workers, gives its reference trace and final tag"""
  ) { (a: Int, b: Int) => checkAll(interplay, Vector(a, b)) }

  Then("""the timing-dependent conformance programs are the {int} with enclaves""") { (n: Int) =>
    val names = timingDependentConformance.map(_.name)
    Steps.equal(names.size, n, s"timing-dependent programs: $names")
    Steps.check(names.forall(_.startsWith("Enclave")), s"timing-dependent programs: $names")
  }

  Then(
    """each timing-dependent conformance program runs in fast mode without error and has no reference trace"""
  ) { () =>
    val problems = timingDependentConformance.flatMap { p =>
      val run =
        try
          val _ = p.run(family, p.cfg.copy(fast = true))
          None
        catch case e: Exception => Some(s"${p.name}: $e")
      run ++ Option.when(Files.exists(p.file))(s"${p.name} has a reference trace")
    }
    Steps.equal(problems, Vector.empty, "timing-dependent programs")
  }

  Then(
    """every reference trace belongs to a deterministic program, and every deterministic program has one"""
  ) { () =>
    val programs = deterministicConformance ++ examples ++ supervision ++ interplay
    val expected = programs.map(p => traces.relativize(p.file).toString).toSet
    val stored =
      Files
        .walk(traces)
        .iterator
        .asScala
        .filter(Files.isRegularFile(_))
        .map { f =>
          traces.relativize(f).toString
        }
        .toSet
    Steps.equal(stored -- expected, Set.empty, "reference traces without a deterministic program")
    Steps.equal(expected -- stored, Set.empty, "deterministic programs without a reference trace")
  }

  private def lfFiles: Vector[Path] = Examples.lfFiles(Examples.lfDir)
  private def rel(f: Path): String = Examples.lfDir.relativize(f).toString

  /** The digests of the family for each LF file: (AST, generated Scala). */
  private def digests: Map[String, (String, String)] =
    lfFiles.map { f =>
      val model = family.parser
        .parse(Files.readString(f))
        .fold(e => throw AssertionError(s"$f: ${e.show}"), identity)
      val prog = LfProgram.load(f).fold(ds => throw AssertionError(ds.mkString("\n")), identity)
      val scala = ScalaGenerator
        .generate(prog, ScalaGenerator.Options("rt"))
        .fold(ds => throw AssertionError(ds.mkString("\n")), identity)
      rel(f) -> (sha256(model.toString), sha256(scala))
    }.toMap

  /** Compares one column of the digests with the reference (or rewrites them all when updating). */
  private def checkDigests(column: ((String, String)) => String, what: String): Unit =
    val got = digests
    if updating(family.name) then writeParserRows(got)
    val ref = parserRows
    val wrong = got.toVector.sortBy(_._1).collect {
      case (f, d) if ref.get(f).exists(r => column(r) != column(d)) => s"$f: $what differs"
    }
    val stale = (ref.keySet -- got.keySet).toVector.sorted.map(f => s"$f: no such LF file")
    val missing = (got.keySet -- ref.keySet).toVector.sorted.map(f => s"$f: no reference")
    val problems = wrong ++ stale ++ missing
    Steps.equal(problems, Vector.empty, s"$what of the family vs the reference ($UpdateHint)")

  Then("""every example LF file, parsed by the family's parser, gives the reference AST""") { () =>
    checkDigests(_._1, "AST")
  }

  Then("""every example LF file gives the reference generated Scala""") { () =>
    checkDigests(_._2, "generated Scala")
  }

  Given("""the conformance input file {string}:""") { (name: String, text: String) =>
    Files.writeString(inputDir.resolve(name), text + "\n")
  }

  Then("""lfs parse of {string} exits with code {int}""") { (name: String, code: Int) =>
    val o = family.lfs.run(List("parse", inputDir.resolve(name).toString))
    Steps.equal(o.code, code, s"lfs parse $name ($o)")
  }

  Then("""lfs parse of every example LF file exits with code {int}""") { (code: Int) =>
    lfFiles.foreach { f =>
      val o = family.lfs.run(List("parse", f.toString))
      Steps.equal(o.code, code, s"lfs parse ${rel(f)} ($o)")
    }
  }
