package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import io.cucumber.scala.Scenario
import org.scalacheck.{Gen, Prop}
import org.scalacheck.Prop.propBoolean
import reactors.cli.Outcome
import reactors.features.{Steps, World}

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

object CliSteps:

  /** Splits a command line; a file argument (`*.lf`, or the value of `--out` / `--tree`) is
    * resolved in `dir`.
    */
  def args(line: String, dir: Path): List[String] =
    val words = line.trim.split(" +").toList.filter(_.nonEmpty)
    words.zipWithIndex.map { (w, i) =>
      val prev = if i == 0 then "" else words(i - 1)
      if w.endsWith(".lf") || prev == "--out" || prev == "--tree" then dir.resolve(w).toString
      else w
    }

  /** Deletes `dir` and everything under it. */
  def delete(dir: Path): Unit =
    if Files.exists(dir) then
      Files.walk(dir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)

/** Steps of `features/026-lfs-cli`. Files live in a fresh directory per scenario; outputs are shown
  * with paths relative to it.
  */
trait CliSteps extends World:
  import CliSteps.*

  private var lfsDir = Option.empty[Path]
  private var lfsLast = Option.empty[Outcome]
  private var lfsWritten = Map.empty[String, String]

  private def dir: Path =
    lfsDir.getOrElse {
      val d = Files.createTempDirectory("lfs-cli")
      lfsDir = Some(d)
      d
    }

  private def last: Outcome = lfsLast.getOrElse(sys.error("lfs has not run"))
  private def rel(s: String): String = lfsDir.fold(s)(d => s.replace(s"$d/", ""))
  private def out: String = rel(last.out)
  private def err: String = rel(last.err)
  private def usage: String = family.lfs.usage

  private def writeInput(name: String, text: String): Unit =
    val p = dir.resolve(name)
    Files.createDirectories(p.getParent)
    Files.writeString(p, text)
    lfsWritten += name -> text

  private def read(name: String): String = Files.readString(dir.resolve(name))

  After { (_: Scenario) =>
    lfsDir.foreach(delete)
  }

  // A doc string has no final newline; a file has one.
  Given("""the lfs input file {string}:""") { (name: String, text: String) =>
    writeInput(name, text + "\n")
  }

  Given("""the lfs input file {string} is {string}""") { (name: String, from: String) =>
    writeInput(name, read(from))
  }

  Given("""the lfs input file {string} is {string} with {string} replaced by {string}""") {
    (name: String, from: String, a: String, b: String) =>
      val text = read(from)
      Steps.check(text.contains(a), s"$from does not contain '$a'")
      writeInput(name, text.replace(a, b))
  }

  When("""lfs runs {string}""") { (line: String) =>
    lfsLast = Some(family.lfs.run(args(line, dir)))
  }

  Then("""lfs exits with code {int}""") { (code: Int) =>
    Steps.equal(last.code, code, s"exit code (out: $out, err: $err)")
  }

  Then("""the lfs output is the usage of the family's tool""") { () =>
    Steps.equal(last.out, usage, "standard output")
    Steps.check(
      usage.startsWith(s"usage: lfs-${family.name} "),
      s"the usage names lfs-${family.name}: $usage"
    )
  }

  Then("""the lfs error output is the usage""") { () =>
    Steps.equal(last.err, usage, "standard error")
  }

  Then("""the lfs output is empty""") { () =>
    Steps.equal(out, "", "standard output")
  }

  Then("""the lfs error output is empty""") { () =>
    Steps.equal(err, "", "standard error")
  }

  Then("""the lfs output is the line {string}""") { (s: String) =>
    Steps.equal(out, s + "\n", "standard output")
  }

  Then("""the lfs error output is the line {string}""") { (s: String) =>
    Steps.equal(err, s + "\n", "standard error")
  }

  Then("""the lfs output is:""") { (s: String) =>
    Steps.equal(out, s, "standard output")
  }

  Then("""the lfs output contains {string}""") { (s: String) =>
    Steps.check(out.contains(s), s"standard output does not contain '$s':\n$out")
  }

  Then("""the lfs output starts with {string}""") { (s: String) =>
    Steps.check(out.startsWith(s), s"standard output does not start with '$s':\n$out")
  }

  Then("""the lfs error output contains {string}""") { (s: String) =>
    Steps.check(err.contains(s), s"standard error does not contain '$s':\n$err")
  }

  Then("""the lfs error output does not contain {string}""") { (s: String) =>
    Steps.check(!err.contains(s), s"standard error contains '$s':\n$err")
  }

  Then("""the lfs input file {string} is unchanged""") { (name: String) =>
    Steps.equal(read(name), lfsWritten(name), s"text of $name")
  }

  Then("""the lfs input file {string} equals the lfs input file {string}""") {
    (a: String, b: String) => Steps.equal(read(a), read(b), s"$a vs $b")
  }

  Then("""lfs wrote the files {string}""") { (list: String) =>
    val names = list.split(", ").toVector
    Steps.equal(out, names.map(_ + "\n").mkString, "the written paths")
    names.foreach(n => Steps.check(Files.isRegularFile(dir.resolve(n)), s"$n not written"))
  }

  Then("""lfs wrote no file under {string}""") { (d: String) =>
    val p = dir.resolve(d)
    val files =
      if Files.exists(p) then Files.walk(p).iterator.asScala.filter(Files.isRegularFile(_)).toVector
      else Vector.empty
    Steps.equal(files, Vector.empty, s"files under $d")
  }

  Then("""the lfs generated file {string} contains {string}""") { (name: String, s: String) =>
    val text = read(name)
    Steps.check(text.contains(s), s"$name does not contain '$s':\n$text")
  }

  private def callsOwnRuntime(text: String, what: String): Unit =
    val call = s"${family.runtimePackage}.LfMain.run("
    Steps.check(text.contains(call), s"$what does not contain '$call':\n$text")
    val others = Vector("reactors.typelevel", "reactors.zio").filterNot(_ == family.runtimePackage)
    others.foreach(o => Steps.check(!text.contains(s"$o.LfMain"), s"$what calls $o.LfMain"))

  Then("""the lfs output calls the LfMain of the family's runtime""") { () =>
    callsOwnRuntime(out, "standard output")
  }

  Then("""the lfs generated file {string} calls the LfMain of the family's runtime""") {
    (name: String) => callsOwnRuntime(read(name), name)
  }

  Then(
    """for any lfs command line, the exit code is 0, 1 or 2, and code 2 prints only the usage"""
  ) { () =>
    writeInput(
      "Good.lf",
      "target Scala\n\nmain reactor Good {\n  timer t\n\n  reaction(t) {= =}\n}\n"
    )
    writeInput("Bad.lf", "target Scala\nmain reactor {\n")
    writeInput("Invalid.lf", "target Scala\nmain reactor R { reaction(nope) {= =} }\n")
    writeInput("C.lf", "target C\nmain reactor { timer t }\n")
    val words = Gen.oneOf(
      Vector("parse", "fmt", "check", "levels", "diagram", "gen-scala", "gen-lf", "--help", "-h") ++
        Vector("help", "bogus", "", "--check", "--write", "--mermaid", "--precedence") ++
        Vector("--class", "--package", "--out", "--tree", "Good", "R", "p", "out") ++
        Vector("Good.lf", "Bad.lf", "Invalid.lf", "C.lf", "Missing.lf") ++
        Vector("examples.helloworld.HelloWorldMain", "no.such.Clazz", "java.lang.Object")
    )
    val line = Gen.choose(0, 5).flatMap(n => Gen.listOfN(n, words)).map(_.mkString(" "))
    val prop = Prop.forAll(line) { l =>
      val o = family.lfs.run(args(l, dir))
      val codeOk = Set(0, 1, 2).contains(o.code)
      val usageOk = o.code != 2 || (o.out == "" && o.err == usage)
      (codeOk && usageOk) :| s"'$l' gave $o"
    }
    PropertyCheck.run("LfsExitCodes", prop, minSuccessfulTests = 200).orThrow
  }
