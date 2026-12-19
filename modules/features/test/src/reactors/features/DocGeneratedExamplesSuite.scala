package reactors.features

import reactors.lf.LfParser
import reactors.tools.{LfProgram, ScalaGenerator}

import java.nio.file.Files
import scala.jdk.CollectionConverters.*

/** A ```scala block of docs/features that starts with `package` (after `//` lines) shows generated
  * code: it equals the output of the Scala generator for the ```lf block before it. Each family
  * runs it with its parser.
  */
abstract class DocGeneratedExamplesSuite(using LfParser) extends munit.FunSuite:

  /** An LF block followed (after any text) by a generated-code Scala block. */
  private val Generated =
    """(?s)```lf\n((?:(?!```).)*)```(?:(?!```).)*```scala\n((?://[^\n]*\n)*package (\S+)\n.*?)```""".r

  test("every generated-Scala example in docs/features equals the generator's output") {
    val pairs = Files
      .list(Repo.root.resolve("docs/features"))
      .iterator
      .asScala
      .filter(_.toString.endsWith(".md"))
      .toVector
      .sortBy(_.toString)
      .flatMap(f => Generated.findAllMatchIn(Files.readString(f)).map(m => (f.getFileName, m)))
    assert(pairs.nonEmpty, "no generated-code examples")
    pairs.foreach { (f, m) =>
      val prog = LfProgram
        .fromString(m.group(1))
        .fold(ds => fail(s"$f: the LF example does not parse: ${ds.mkString("; ")}"), identity)
      val got = ScalaGenerator
        .generate(prog, ScalaGenerator.Options("my.runtime", m.group(3)))
        .fold(ds => fail(s"$f: generation failed: ${ds.mkString("; ")}"), identity)
      assertEquals(
        m.group(2).trim,
        got.trim,
        s"$f: the generated-code example is stale; the generator gives:\n$got"
      )
    }
  }
