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
  * (`parsers.tsv`). A missing reference is written from the family under test and the check fails,
  * so a new reference is always reviewed: delete a file and run the tests twice to regenerate it.
  */
object Reference:
  val dir: Path = Repo.features.resolve("028-cross-family-conformance/golden")
  val traces: Path = dir.resolve("traces")
  val parsers: Path = dir.resolve("parsers.tsv")

  /** A program of the cross-family check. */
  final case class Program(group: String, name: String, make: () => Reactor, cfg: RunConfig):
    def file: Path = traces.resolve(group).resolve(s"$name.trace")

  /** The trace as text: one line per executed reaction, then the final tag. */
  def show(r: RunResult): String =
    (r.trace.map(_.toString) :+ s"final ${r.finalTag}").mkString("", "\n", "\n")

  /** `None` when `got` equals the reference in `file`; otherwise what is wrong. */
  def compare(file: Path, got: String): Option[String] =
    if Files.exists(file) then
      val exp = Files.readString(file)
      Option.when(exp != got) {
        val (e, g) = (exp.linesIterator.toVector, got.linesIterator.toVector)
        val i = e.indices.find(i => g.lift(i) != e.lift(i)).getOrElse(e.size)
        s"${dir.relativize(file)}: line ${i + 1}: expected '${e.lift(i).getOrElse("<end>")}', " +
          s"got '${g.lift(i).getOrElse("<end>")}'"
      }
    else
      Files.createDirectories(file.getParent)
      Files.writeString(file, got)
      Some(s"${dir.relativize(file)}: no reference; written from this run, run again")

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
    Files.writeString(parsers, lines.mkString("", "\n", "\n"))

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
    Program("conformance", f.getFileName.toString.stripSuffix(".lf"), make, cfg)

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
        try compare(p.file, show(family.runSync(p.make(), p.cfg.copy(fast = true, workers = w))))
        catch case e: Exception => Some(s"${p.group}/${p.name}: $e")
    yield s"[$w workers] $problem"
    Steps.equal(problems, Vector.empty, "programs that differ from their reference")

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
          family.runSync(p.make(), p.cfg.copy(fast = true))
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

  /** Compares one column of the digests with the reference; writes missing rows. */
  private def checkDigests(column: ((String, String)) => String, what: String): Unit =
    val got = digests
    val ref = parserRows
    val missing = got.keySet -- ref.keySet
    if missing.nonEmpty then writeParserRows(ref ++ got.filter((k, _) => missing(k)))
    val wrong = got.toVector.sortBy(_._1).collect {
      case (f, d) if ref.get(f).exists(r => column(r) != column(d)) => s"$f: $what differs"
    }
    val stale = (ref.keySet -- got.keySet).toVector.sorted.map(f => s"$f: no such LF file")
    val fresh = missing.toVector.sorted.map(f => s"$f: no reference; written, run again")
    Steps.equal(wrong ++ stale ++ fresh, Vector.empty, s"$what of the family vs the reference")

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
