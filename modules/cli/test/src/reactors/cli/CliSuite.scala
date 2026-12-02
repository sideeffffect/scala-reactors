package reactors.cli

import munit.FunSuite

import java.nio.file.{Files, Path}

final class CliSuite extends FunSuite:

  private val good =
    """target Scala
      |
      |reactor Src {
      |  output out: Int
      |
      |  reaction(startup) -> out {= out.set(1) =}
      |}
      |
      |main reactor Top {
      |  s = new Src()
      |}
      |""".stripMargin

  private val tmp = FunFixture[Path](
    _ => Files.createTempDirectory("lfs-cli"),
    d => Files.walk(d).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
  )

  private def write(d: Path, name: String, text: String): String =
    Files.writeString(d.resolve(name), text).toString

  test("help and bad usage"):
    assertEquals(Cli.run(List("--help")).code, 0)
    assertEquals(Cli.run(Nil).code, 2)
    assertEquals(Cli.run(List("parse")).code, 2)

  tmp.test("parse, check, levels"): d =>
    val f = write(d, "Top.lf", good)
    assertEquals(Cli.run(List("parse", f)), Outcome(0, "ok\n", ""))
    assertEquals(Cli.run(List("check", f)).code, 0)
    val lv = Cli.run(List("levels", f))
    assertEquals(lv.code, 0)
    assert(lv.out.contains("L0 main.s.reaction_1"), lv.out)

  tmp.test("parse error is reported with code 1"): d =>
    val o = Cli.run(List("parse", write(d, "Bad.lf", "target Scala\nmain reactor {")))
    assertEquals(o.code, 1)
    assert(o.err.nonEmpty)

  tmp.test("fmt --check, then --write fixes the file"): d =>
    val f = write(d, "Ugly.lf", good.replace("  s = new Src()", "s=new Src( )"))
    assertEquals(Cli.run(List("fmt", "--check", f)).code, 1)
    assertEquals(Cli.run(List("fmt", "--write", f)).code, 0)
    assertEquals(Cli.run(List("fmt", "--check", f)).code, 0)

  tmp.test("diagram: dot and mermaid"): d =>
    val f = write(d, "Top.lf", good)
    assert(Cli.run(List("diagram", f)).out.startsWith("digraph"))
    assert(Cli.run(List("diagram", "--mermaid", f)).out.startsWith("flowchart"))

  tmp.test("gen-scala writes one file per LF file"): d =>
    val f = write(d, "Top.lf", good)
    val out = d.resolve("gen")
    val o = Cli.run(List("gen-scala", f, "--package", "p", "--out", out.toString))
    assertEquals(o.code, 0, o.err)
    val src = Files.readString(out.resolve("Top.scala"))
    assert(src.contains("package p"), src)

  test("gen-lf: unknown class fails cleanly"):
    val o = Cli.run(List("gen-lf", "no.such.Clazz"))
    assertEquals(o.code, 1)
    assert(o.err.contains("no.such.Clazz"), o.err)

class CliParserSuite extends munit.FunSuite:
  test("--parser selects the LF parser; both accept and reject the same input"):
    val f = java.nio.file.Files.createTempFile("p", ".lf")
    java.nio.file.Files.writeString(f, "target C\nmain reactor { timer t }\n")
    for p <- List("typelevel", "zio-blocks") do
      assertEquals(Cli.run(List("--parser", p, "parse", f.toString)), Outcome(0, "ok\n", ""), p)
    java.nio.file.Files.writeString(f, "target C\nreactor R {\n")
    for p <- List("typelevel", "zio-blocks") do
      assertEquals(Cli.run(List("--parser", p, "parse", f.toString)).code, 1, p)
    assertEquals(Cli.run(List("--parser", "nope", "parse", f.toString)).code, 2)

  test("gen-scala --runtime picks the LfMain of the runtime"):
    val f = java.nio.file.Files.createTempFile("R", ".lf")
    java.nio.file.Files.writeString(f, "target Scala\nmain reactor R { timer t }\n")
    def gen(extra: String*) = Cli.run(List("gen-scala", f.toString) ++ extra).out
    assert(gen().contains("reactors.typelevel.LfMain.run("), gen())
    assert(gen("--runtime", "zio-blocks").contains("reactors.zioblocks.LfMain.run("))
    assertEquals(Cli.run(List("gen-scala", f.toString, "--runtime", "x")).code, 2)
