package reactors.features.steps

import reactors.features.Steps
import reactors.tools.*

import java.nio.file.{Files, Path}

/** Steps of `features/032-imports`: LF files in a temporary directory, loaded and validated. */
trait ImportSteps extends LfToolsWorld:

  private var importDir = Option.empty[Path]
  private var loaded = Option.empty[Either[Vector[Diagnostic], LfProgram]]
  private var importDiagnostics = Vector.empty[Diagnostic]

  private def dir: Path =
    importDir.getOrElse {
      val d = Files.createTempDirectory("imports")
      importDir = Some(d)
      d
    }

  After { (_: io.cucumber.scala.Scenario) =>
    importDir.foreach(CliSteps.delete)
  }

  private def loadedProgram: LfProgram =
    loaded
      .getOrElse(sys.error("no file loaded"))
      .fold(ds => throw AssertionError(s"loading failed:\n${ds.mkString("\n")}"), identity)

  private def messages(sev: Severity): Vector[String] =
    importDiagnostics.filter(_.severity == sev).map(_.message)

  Given("""the LF file {string}:""") { (name: String, text: String) =>
    val f = dir.resolve(name)
    Files.createDirectories(f.getParent)
    Files.writeString(f, text)
  }

  When("""the LF file {string} is loaded and validated""") { (name: String) =>
    val r = LfProgram.load(dir.resolve(name))
    loaded = Some(r)
    importDiagnostics = r.fold(identity, Validator.validate)
  }

  When("""the LF program file {string} is loaded and validated""") { (rel: String) =>
    val r = LfProgram.load(LfPrograms.file(rel))
    loaded = Some(r)
    importDiagnostics = r.fold(identity, Validator.validate)
  }

  When("""lfs runs {string} in the import directory""") { (line: String) =>
    val o = family.lfs.run(CliSteps.args(line, dir))
    Steps.equal(o.code, 0, s"lfs exit code (out: ${o.out}, err: ${o.err})")
  }

  Then("""the generated file {string} of the import directory contains {string}""") {
    (f: String, s: String) =>
      val text = Files.readString(dir.resolve(f))
      Steps.check(text.contains(s), s"no '$s' in $f:\n$text")
  }

  Then("""the generated file {string} of the import directory does not contain {string}""") {
    (f: String, s: String) =>
      val text = Files.readString(dir.resolve(f))
      Steps.check(!text.contains(s), s"'$s' in $f:\n$text")
  }

  Then("""loading fails with an error that mentions {string}""") { (frag: String) =>
    loaded.getOrElse(sys.error("no file loaded")) match
      case Right(_) =>
        throw AssertionError(s"loaded without error; diagnostics: $importDiagnostics")
      case Left(ds) =>
        Steps.check(
          ds.exists(d => d.isError && d.message.contains(frag)),
          s"no error with '$frag' in:\n${ds.mkString("\n")}"
        )
  }

  Then("""the loading error is reported at line {int} of {string}""") { (line: Int, f: String) =>
    val ds = loaded.flatMap(_.left.toOption).getOrElse(Vector.empty).filter(_.isError)
    Steps.check(
      ds.exists(d => d.pos.line == line && d.file.endsWith(f)),
      s"no error at $f:$line in:\n${ds.mkString("\n")}"
    )
  }

  Then("""the loaded program validates without errors""") { () =>
    val _ = loadedProgram
    Steps.equal(messages(Severity.Error), Vector.empty, "errors")
  }

  Then("""validation reports an error that mentions {string}""") { (frag: String) =>
    val _ = loadedProgram
    Steps.check(
      messages(Severity.Error).exists(_.contains(frag)),
      s"no error with '$frag' in:\n${importDiagnostics.mkString("\n")}"
    )
  }

  Then("""loading reports a warning that mentions {string}""") { (frag: String) =>
    Steps.check(
      messages(Severity.Warning).exists(_.contains(frag)),
      s"no warning with '$frag' in:\n${importDiagnostics.mkString("\n")}"
    )
  }

  Then("""loading reports no warning that mentions {string}""") { (frag: String) =>
    Steps.check(
      !messages(Severity.Warning).exists(_.contains(frag)),
      s"a warning with '$frag' in:\n${importDiagnostics.mkString("\n")}"
    )
  }

  Then("""in the loaded program, {string} is the class {string} of {string}""") {
    (local: String, cls: String, file: String) =>
      val c = loadedProgram.classes.getOrElse(local, throw AssertionError(s"no class $local"))
      Steps.equal((c.name, Path.of(c.file).getFileName.toString), (cls, file), s"class $local")
  }

  Then("""in the loaded program, no class is named {string}""") { (name: String) =>
    Steps.check(
      !loadedProgram.classes.contains(name),
      s"a class named $name: ${loadedProgram.classes(name)}"
    )
  }

  Then("""the run of {string} has the trace of {string}""") { (a: String, b: String) =>
    val (ma, ca) = LfPrograms.mainOf(a)
    val (mb, cb) = LfPrograms.mainOf(b)
    val (ra, rb) = (family.runSync(ma(), ca), family.runSync(mb(), cb))
    Steps.equal(ra.trace.map(_.toString), rb.trace.map(_.toString), s"trace of $a")
    Steps.equal(ra.finalTag, rb.finalTag, "final tag")
  }
