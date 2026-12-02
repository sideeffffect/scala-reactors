package reactors.lf

import munit.ScalaCheckSuite
import org.scalacheck.Prop.forAll
import org.scalacheck.Test.Parameters

/** Formatter laws on generated ASTs: `parse(format(m)) == m`, and `format` is idempotent. */
abstract class ParserPropertySuite extends ScalaCheckSuite with ParserUnderTest:
  import AstGen.given

  override def scalaCheckTestParameters: Parameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(300).withMaxDiscardRatio(10)

  private def reparse(out: String): Either[String, Model] =
    parser.parse(out).left.map(e => s"reparse failed: ${e.show}\n--- text ---\n$out")

  property("parse(format(m)) == m"):
    forAll(AstGen.model) { m =>
      val out = Formatter.format(m)
      reparse(out) match
        case Left(err) => fail(err)
        case Right(m2) => assertEquals(m2, m, s"--- text ---\n$out")
    }

  property("format is idempotent"):
    forAll(AstGen.model) { m =>
      val out = Formatter.format(m)
      reparse(out) match
        case Left(err) => fail(err)
        case Right(m2) => assertEquals(Formatter.format(m2), out)
    }

  property("single members round-trip inside a reactor"):
    forAll(AstGen.member) { mem =>
      val m = Model(
        None,
        Nil,
        Nil,
        List(Reactor(Nil, ReactorKind.Plain, false, Some("R"), Nil, Nil, None, Nil, List(mem))())
      )
      val out = Formatter.format(m)
      reparse(out) match
        case Left(err) => fail(err)
        case Right(m2) => assertEquals(m2, m, s"--- text ---\n$out")
    }
