package reactors.lf

import java.nio.file.{Files, Path, Paths}
import scala.jdk.CollectionConverters.*

/** Parse, round-trip and idempotence checks on real LF files. */
class CorpusSuite extends munit.FunSuite:
  override val munitTimeout = scala.concurrent.duration.Duration(10, "min")

  /** `None` when the file passes; otherwise a one-line reason. */
  def check(text: String): Option[String] =
    Parser.parse(text) match
      case Left(e)  => Some(s"parse ${e.line}:${e.column}: ${e.message}")
      case Right(m) =>
        val out = Formatter.format(m)
        Parser.parse(out) match
          case Left(e) =>
            Some(s"reparse ${e.line}:${e.column}: ${e.message} [${e.lineText.trim}]")
          case Right(m2) if m2 != m => Some("round trip changed the AST")
          case Right(m2)            =>
            if Formatter.format(m2) != out then Some("format is not idempotent") else None

  def lfFiles(root: Path): List[Path] =
    val s = Files.walk(root)
    try s.iterator.asScala.filter(_.toString.endsWith(".lf")).toList.sorted
    finally s.close()

  def run(root: Path): (Int, List[(Path, String)]) =
    val files = lfFiles(root)
    val failures = files.flatMap(f => check(Files.readString(f)).map(r => (root.relativize(f), r)))
    (files.size, failures)

  def report(name: String, total: Int, failures: List[(Path, String)]): String =
    (s"$name: ${total - failures.size}/$total pass" :: failures.map((f, r) => s"  $f: $r"))
      .mkString("\n")

  test("vendored corpus parses and round-trips"):
    val dir = sys.env
      .get("MILL_TEST_RESOURCE_DIR")
      .map(_.split(java.io.File.pathSeparator).head)
      .map(Paths.get(_).resolve("corpus"))
      .getOrElse(Paths.get(getClass.getResource("/corpus").toURI))
    val (total, failures) = run(dir)
    assert(total >= 15, s"only $total vendored files in $dir")
    assert(failures.isEmpty, report("vendored", total, failures))

  test("LF_CORPUS parses and round-trips"):
    val root = sys.env
      .get("LF_CORPUS")
      .map(Paths.get(_))
      .getOrElse(Paths.get(sys.props("user.home"), "Projects", "lingua-franca", "test"))
    assume(Files.isDirectory(root), s"no corpus at $root")
    val (total, failures) = run(root)
    println(report("LF_CORPUS", total, failures))
    assert(failures.isEmpty, report("LF_CORPUS", total, failures))
