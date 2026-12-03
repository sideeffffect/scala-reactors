package reactors.cli

import munit.FunSuite

import java.nio.file.{Files, Path}

/** Behaviour of every `lfs-*` tool; each `lfs-*` module runs it with its `Lfs` instance. */
abstract class CliContract extends FunSuite:

  def lfs: Lfs

  /** The package of the `LfMain` that the tool's generated `main` calls. */
  def runtime: String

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
    assertEquals(lfs.run(List("--help")).code, 0)
    assertEquals(lfs.run(Nil).code, 2)
    assertEquals(lfs.run(List("parse")).code, 2)

  tmp.test("parse, check, levels"): d =>
    val f = write(d, "Top.lf", good)
    assertEquals(lfs.run(List("parse", f)), Outcome(0, "ok\n", ""))
    assertEquals(lfs.run(List("check", f)).code, 0)
    val lv = lfs.run(List("levels", f))
    assertEquals(lv.code, 0)
    assert(lv.out.contains("L0 main.s.reaction_1"), lv.out)

  tmp.test("parse error is reported with code 1"): d =>
    val o = lfs.run(List("parse", write(d, "Bad.lf", "target Scala\nmain reactor {")))
    assertEquals(o.code, 1)
    assert(o.err.nonEmpty)

  tmp.test("fmt --check, then --write fixes the file"): d =>
    val f = write(d, "Ugly.lf", good.replace("  s = new Src()", "s=new Src( )"))
    assertEquals(lfs.run(List("fmt", "--check", f)).code, 1)
    assertEquals(lfs.run(List("fmt", "--write", f)).code, 0)
    assertEquals(lfs.run(List("fmt", "--check", f)).code, 0)

  tmp.test("diagram: dot and mermaid"): d =>
    val f = write(d, "Top.lf", good)
    assert(lfs.run(List("diagram", f)).out.startsWith("digraph"))
    assert(lfs.run(List("diagram", "--mermaid", f)).out.startsWith("flowchart"))

  tmp.test("gen-scala writes one file per LF file"): d =>
    val f = write(d, "Top.lf", good)
    val out = d.resolve("gen")
    val o = lfs.run(List("gen-scala", f, "--package", "p", "--out", out.toString))
    assertEquals(o.code, 0, o.err)
    val src = Files.readString(out.resolve("Top.scala"))
    assert(src.contains("package p"), src)

  test("gen-lf: unknown class fails cleanly"):
    val o = lfs.run(List("gen-lf", "no.such.Clazz"))
    assertEquals(o.code, 1)
    assert(o.err.contains("no.such.Clazz"), o.err)

  test("gen-scala: the generated main calls the LfMain of the runtime"):
    val f = Files.createTempFile("R", ".lf")
    Files.writeString(f, "target Scala\nmain reactor R { timer t }\n")
    val out = lfs.run(List("gen-scala", f.toString)).out
    assert(out.contains(s"$runtime.LfMain.run("), out)

  tmp.test("gen-scala --tree: one package per file, imports resolved, same tree"): d =>
    Files.createDirectories(d.resolve("src/lib"))
    write(d, "src/lib/Src.lf", "target Scala\nreactor Src { output out: Int }\n")
    write(
      d,
      "src/Top.lf",
      "target Scala\nimport Src from \"lib/Src.lf\"\nmain reactor Top { s = new Src() }\n"
    )
    val out = d.resolve("gen")
    val o = lfs.run(
      List(
        "gen-scala",
        "--tree",
        d.resolve("src").toString,
        "--package",
        "p",
        "--out",
        out.toString
      )
    )
    assertEquals(o.code, 0, o.err)
    val top = Files.readString(out.resolve("Top.scala"))
    assert(top.contains("package p.top"), top)
    assert(top.contains("p.lib.src"), top)
    assert(Files.readString(out.resolve("lib/Src.scala")).contains("package p.lib.src"))
