package reactors.lf

import java.nio.file.{Files, Path, Paths}
import munit.ScalaCheckSuite
import org.scalacheck.{Gen, Shrink}
import org.scalacheck.Prop.forAll
import org.scalacheck.Test.Parameters
import scala.jdk.CollectionConverters.*

/** Mutation fuzzing on the vendored corpus, and token soup. The parser must never throw; when it
  * accepts the input, the formatter laws must hold; error positions must point into the text.
  */
class ParserFuzzSuite extends ScalaCheckSuite:

  override def scalaCheckTestParameters: Parameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(400)

  private lazy val corpus: Vector[(String, String)] =
    val dir = sys.env
      .get("MILL_TEST_RESOURCE_DIR")
      .map(_.split(java.io.File.pathSeparator).head)
      .map(Paths.get(_).resolve("corpus"))
      .getOrElse(Paths.get(getClass.getResource("/corpus").toURI))
    val s = Files.walk(dir)
    try
      s.iterator.asScala
        .filter(_.toString.endsWith(".lf"))
        .toVector
        .sorted
        .map((p: Path) => dir.relativize(p).toString -> Files.readString(p))
    finally s.close()

  /** One edit at a relative position `at` in [0, 1). */
  enum Mutation:
    case Delete(at: Double, len: Int)
    case Insert(at: Double, text: String)
    case Duplicate(at: Double, len: Int)
    case Swap(at: Double)
    case DeleteLine(at: Double)

  private def applyOne(src: String, m: Mutation): String =
    def idx(at: Double) = (at * src.length).toInt.min(src.length)
    m match
      case Mutation.Delete(at, len)    => src.patch(idx(at), "", len)
      case Mutation.Insert(at, text)   => src.patch(idx(at), text, 0)
      case Mutation.Duplicate(at, len) =>
        val i = idx(at)
        src.patch(i, src.slice(i, i + len), 0)
      case Mutation.Swap(at) =>
        val i = idx(at)
        if i + 1 >= src.length then src
        else src.patch(i, s"${src(i + 1)}${src(i)}", 2)
      case Mutation.DeleteLine(at) =>
        val lines = src.split("\n", -1)
        val i = (at * lines.length).toInt.min(lines.length - 1)
        lines.patch(i, Nil, 1).mkString("\n")

  private val significant = List(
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
    "\"\"\"",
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
    "x",
    "reactor",
    "main",
    "reaction",
    "mode",
    "after",
    "new",
    "state",
    "as",
    "interleaved",
    "STP",
    "deadline",
    "tardy",
    "-.5e3",
    "forever"
  )

  private val mutation: Gen[Mutation] =
    val at = Gen.choose(0.0, 0.9999)
    Gen.oneOf(
      Gen.zip(at, Gen.choose(1, 12)).map(Mutation.Delete(_, _)),
      Gen.zip(at, Gen.oneOf(significant)).map(Mutation.Insert(_, _)),
      Gen.zip(at, Gen.choose(1, 40)).map(Mutation.Duplicate(_, _)),
      at.map(Mutation.Swap(_)),
      at.map(Mutation.DeleteLine(_))
    )

  private val mutated: Gen[(String, List[Mutation])] = for
    file <- Gen.oneOf(corpus.indices)
    n <- Gen.choose(1, 4)
    ms <- Gen.listOfN(n, mutation)
  yield (corpus(file)._1, ms)

  /** Shrink to fewer mutations, keeping the file. */
  given Shrink[(String, List[Mutation])] = Shrink.withLazyList { (f, ms) =>
    LazyList.from(ms.indices).filter(_ => ms.size > 1).map(i => (f, ms.patch(i, Nil, 1)))
  }

  /** `None` when all laws hold, else the reason. */
  private def check(text: String): Option[String] =
    try
      Parser.parse(text) match
        case Left(e) =>
          val lines = text.split("\n", -1)
          if e.line < 1 || e.line > lines.length || e.column < 1 then
            Some(s"bad error position ${e.line}:${e.column} (${lines.length} lines)")
          else if e.lineText != lines(e.line - 1) then Some(s"error line text mismatch: ${e.show}")
          else None
        case Right(m) =>
          val out = Formatter.format(m)
          Parser.parse(out) match
            case Left(e)              => Some(s"reparse failed: ${e.show}\n--- text ---\n$out")
            case Right(m2) if m2 != m => Some(s"round trip changed the AST\n--- text ---\n$out")
            case Right(m2) if Formatter.format(m2) != out => Some("format is not idempotent")
            case _                                        => None
    catch case t: (Exception | StackOverflowError) => Some(s"threw $t")

  test("corpus is present"):
    assert(corpus.size >= 15, s"only ${corpus.size} files")

  property("mutated corpus files: no exception, laws hold when accepted"):
    forAll(mutated) { (file, ms) =>
      val src = corpus.find(_._1 == file).get._2
      val text = ms.foldLeft(src)(applyOne)
      check(text).foreach(r => fail(s"$file with $ms: $r\n--- input ---\n$text"))
    }

  private val soup: Gen[String] =
    Gen.choose(0, 60).flatMap(Gen.listOfN(_, Gen.oneOf(significant))).map(_.mkString(" "))

  property("token soup: no exception, laws hold when accepted"):
    forAll(soup)(text => check(text).foreach(r => fail(s"$r\n--- input ---\n$text")))

  property("arbitrary strings: no exception"):
    forAll(Gen.asciiStr)(text => check(text).foreach(r => fail(s"$r\n--- input ---\n$text")))
