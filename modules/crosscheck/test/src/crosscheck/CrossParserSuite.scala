package crosscheck

import reactors.lf.{LfParser, Model}
import reactors.tools.{LfProgram, ScalaGenerator}

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The LF files of the examples through both parsers: same AST, same generated Scala. Corpus-wide
  * parser equality is in `ParserDifferentialSuite`.
  */
class CrossParserSuite extends munit.FunSuite:
  private val root = Path.of(sys.env.getOrElse("REPO_ROOT", ".")).toAbsolutePath.normalize
  private val lfFiles: Vector[Path] =
    Files
      .walk(root.resolve("modules/examples/lf"))
      .iterator
      .asScala
      .filter(_.toString.endsWith(".lf"))
      .toVector
      .sortBy(_.toString)

  private def parse(p: LfParser, f: Path): Model =
    p.parse(Files.readString(f)).fold(e => fail(s"$f: ${e.show}"), identity)

  private def generate(p: LfParser, f: Path): String =
    given LfParser = p
    val prog = LfProgram.load(f).fold(ds => fail(ds.mkString("\n")), identity)
    ScalaGenerator
      .generate(prog, ScalaGenerator.Options("rt"))
      .fold(ds => fail(ds.mkString("\n")), identity)

  test("example LF files: both parsers give the same AST and the same generated Scala"):
    assert(lfFiles.size >= 90, lfFiles.size.toString)
    lfFiles.foreach { f =>
      val (t, z) = (reactors.lf.typelevel.Parser, reactors.lf.zio.Parser)
      assertEquals(parse(z, f), parse(t, f), f.toString)
      if !root.resolve("modules/examples/lf").relativize(f).toString.contains("lib/") then
        assertEquals(generate(z, f), generate(t, f), f.toString)
    }

  test("lfs-typelevel and lfs-zio accept and reject the same input"):
    val f = Files.createTempFile("p", ".lf")
    val tools = List(reactors.cli.typelevel.Main.lfs, reactors.cli.zio.Main.lfs)
    Files.writeString(f, "target C\nmain reactor { timer t }\n")
    tools.foreach(t => assertEquals(t.run(List("parse", f.toString)).code, 0))
    Files.writeString(f, "target C\nreactor R {\n")
    tools.foreach(t => assertEquals(t.run(List("parse", f.toString)).code, 1))
