package reactors.tools

import munit.ScalaCheckSuite
import org.scalacheck.Prop.*
import reactors.*
import reactors.RandomNetworks.*

import scala.util.Try

/** Differential tests: the same random network built twice, once with the Scala DSL and
  * [[Assembly.of]], once as LF text through parser, validator and [[Elaborator]]. Both paths must
  * agree on causality loops, levels, precedence edges and connections. Each `lfs-*` module runs it
  * with its LF parser.
  */
abstract class DifferentialPropertySuite extends ScalaCheckSuite:
  given parser: reactors.lf.LfParser

  override def scalaCheckTestParameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(300)

  private def program(spec: NetSpec): LfProgram =
    LfProgram
      .fromString(toLf(spec))
      .fold(ds => fail(ds.mkString("\n") + "\n" + toLf(spec)), identity)

  private def levels(a: Assembly): Map[String, Int] =
    a.reactions.map(r => r.reaction.fqn -> r.level).toMap

  private def precedence(a: Assembly): Set[(String, String)] =
    a.precedence.map((x, y) => a.reactions(x).reaction.fqn -> a.reactions(y).reaction.fqn).toSet

  private def edges(a: Assembly): Set[(String, String, Option[Duration])] =
    a.edges.map(e => (a.ports(e.src).fqn, a.ports(e.dst).fqn, e.delay)).toSet

  property("validator reports a causality loop exactly when the Scala assembly does"):
    forAll(genNet(loops = true)) { spec =>
      val scalaLoop = Try(Assembly.of(RNet(spec))).failed.toOption.exists(
        _.getMessage.contains("causality loop")
      )
      val errs = Validator.validate(program(spec)).filter(_.isError).map(_.message)
      assertEquals(errs.exists(_.contains("causality loop")), scalaLoop, s"$errs\n${toLf(spec)}")
      assert(errs.forall(_.contains("causality loop")), s"$errs\n${toLf(spec)}")
    }

  property("elaborated LF and the Scala DSL give the same assembly"):
    forAll(genNet()) { spec =>
      val s = Assembly.of(RNet(spec))
      val l = Elaborator.assemble(program(spec)).fold(ds => fail(ds.mkString("\n")), identity)
      val clue = toLf(spec)
      assertEquals(levels(l), levels(s), clue)
      assertEquals(precedence(l), precedence(s), clue)
      assertEquals(edges(l), edges(s), clue)
    }

  property("LF exported from the Scala network validates and elaborates to the same levels"):
    forAll(genNet()) { spec =>
      val text = LfExporter.toLf(RNet(spec), None).fold(es => fail(es.mkString("\n")), identity)
      val prog =
        LfProgram.fromString(text).fold(ds => fail(ds.mkString("\n") + "\n" + text), identity)
      assertEquals(Validator.validate(prog).filter(_.isError), Vector.empty, text)
      val l = Elaborator.assemble(prog).fold(ds => fail(ds.mkString("\n")), identity)
      assertEquals(levels(l), levels(Assembly.of(RNet(spec))), text)
    }
