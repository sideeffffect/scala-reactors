package crosscheck

import java.nio.file.{Files, Path, Paths}
import munit.ScalaCheckSuite
import org.scalacheck.Gen
import org.scalacheck.Prop.forAll
import org.scalacheck.Test.Parameters
import reactors.lf.*
import scala.jdk.CollectionConverters.*

/** The zio LF parser against the cats-parse (typelevel) reference: same acceptance, same AST, same
  * positions and same code text.
  */
class ParserDifferentialSuite extends ScalaCheckSuite:
  override val munitTimeout = scala.concurrent.duration.Duration(10, "min")
  override def scalaCheckTestParameters: Parameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(500)

  private val reference: LfParser = reactors.lf.typelevel.Parser
  private val underTest: LfParser = reactors.lf.zio.Parser

  /** Positions and raw code text, which `==` ignores, in traversal order. */
  private def details(a: Any): List[String] =
    val own = a match
      case x: TargetDecl => List(s"target@${x.pos}")
      case x: Import     => List(s"import@${x.pos}")
      case x: Reactor    => List(s"reactor@${x.pos}")
      case x: Member     => List(s"${x.getClass.getSimpleName}@${x.pos}")
      case x: VarRef     => List(s"ref@${x.pos}")
      case x: Code       => List(s"code:${x.raw}")
      case _             => Nil
    val children = a match
      case _: Code    => Nil
      case p: Product => p.productIterator.toList.flatMap(details)
      case _          => Nil
    own ++ children

  /** `None` when both parsers agree on `text`, else the difference. */
  private def diff(text: String): Option[String] =
    (underTest.parse(text), reference.parse(text)) match
      case (Left(_), Left(_))             => None
      case (Right(a), Right(b)) if a != b => Some(s"different AST:\n$a\n$b")
      case (Right(a), Right(b))           =>
        val (da, db) = (details(a), details(b))
        if da == db then None
        else
          da.zip(db).find(_ != _) match
            case Some((x, y)) => Some(s"different detail: $x vs $y")
            case None         => Some(s"different detail count: ${da.size} vs ${db.size}")
      case (Left(e), Right(_)) => Some(s"only the reference accepts: ${e.show}")
      case (Right(_), Left(e)) => Some(s"only this parser accepts; reference: ${e.show}")

  private def lfFiles(root: Path): List[Path] =
    val s = Files.walk(root)
    try s.iterator.asScala.filter(_.toString.endsWith(".lf")).toList.sorted
    finally s.close()

  private def checkAll(root: Path): Unit =
    val files = lfFiles(root)
    val failures =
      files.flatMap(f => diff(Files.readString(f)).map(d => s"${root.relativize(f)}: $d"))
    println(s"differential $root: ${files.size - failures.size}/${files.size} agree")
    assert(failures.isEmpty, failures.take(10).mkString("\n"))

  test("vendored corpus: same result as the reference"):
    checkAll(ParserUnderTest.corpusDir)

  test("LF_CORPUS: same result as the reference"):
    val root = sys.env
      .get("LF_CORPUS")
      .map(Paths.get(_))
      .getOrElse(Paths.get(sys.props("user.home"), "Projects", "lingua-franca", "test"))
    assume(Files.isDirectory(root), s"no corpus at $root")
    checkAll(root)

  property("formatted generated ASTs: both parsers give the same Right"):
    forAll(AstGen.model) { m =>
      val out = Formatter.format(m)
      assert(underTest.parse(out).isRight, out)
      diff(out).foreach(d => fail(s"$d\n--- text ---\n$out"))
    }

  private lazy val corpus: Vector[String] =
    lfFiles(ParserUnderTest.corpusDir).map(Files.readString).toVector

  private val snippets = List(
    "{",
    "}",
    "(",
    ")",
    "[",
    "]",
    "{=",
    "=}",
    "=",
    ";",
    ",",
    ".",
    "<",
    ">",
    "@",
    "\"",
    "'",
    "'''",
    "//",
    "/*",
    "*/",
    "#",
    "-",
    "+",
    "->",
    "~>",
    ":",
    "::",
    "\n",
    " ",
    "0",
    "5 ms",
    "1.5e",
    "x",
    "reactor",
    "main",
    "reaction",
    "mode",
    "after",
    "new",
    "state",
    "as",
    "reset",
    "interleaved",
    "STP",
    "deadline",
    "tardy",
    "-.5e3",
    "forever",
    "at",
    "R\""
  )

  /** A corpus file with a few deletions and insertions. */
  private val mutated: Gen[String] =
    val edit: Gen[String => String] = Gen.oneOf(
      Gen
        .zip(Gen.choose(0.0, 1.0), Gen.choose(1, 12))
        .map((at, len) => (s: String) => s.patch((at * s.length).toInt, "", len)),
      Gen
        .zip(Gen.choose(0.0, 1.0), Gen.oneOf(snippets))
        .map((at, t) => (s: String) => s.patch((at * s.length).toInt, t, 0))
    )
    for
      src <- Gen.oneOf(corpus)
      k <- Gen.choose(1, 3)
      es <- Gen.listOfN(k, edit)
    yield es.foldLeft(src)((s, e) => e(s))

  property("mutated corpus files: same acceptance and AST as the reference"):
    forAll(mutated)(text => diff(text).foreach(d => fail(s"$d\n--- input ---\n$text")))
