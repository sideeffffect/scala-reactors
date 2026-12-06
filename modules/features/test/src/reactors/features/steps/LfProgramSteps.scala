package reactors.features.steps

import examples.Examples
import io.cucumber.datatable.DataTable
import reactors.*
import reactors.features.{Steps, World}
import reactors.lf.LfParser
import reactors.tools.LfProgram

import java.nio.file.Path

/** The LF programs under `modules/examples-common/lf/` by path (features 030-032): generated at
  * build time by the family (`examples-*`) and run on its runtime.
  */
object LfPrograms:

  def file(rel: String): Path = Examples.lfDir.resolve(s"$rel.lf")

  def load(f: Path)(using LfParser): LfProgram =
    LfProgram.load(f).fold(ds => throw AssertionError(ds.mkString("\n")), identity)

  /** The generated `<Main>Main` object of `rel` (`inheritance/DiamondOrder`). */
  def mainOf(rel: String)(using LfParser): (() => Reactor, RunConfig) =
    val f = file(rel)
    val main = load(f).mainClass.getOrElse(throw AssertionError(s"$rel: no main reactor")).name
    Examples.mainOf(f, main)

/** Steps that run an LF program of `modules/examples-common/lf/` by its path. The `Then` steps of
  * 027 (`the example port ...`) read its run.
  */
trait LfProgramSteps extends World:

  private given LfParser = family.parser

  When("""the LF program {string} runs""") { (rel: String) =>
    val (make, cfg) = LfPrograms.mainOf(rel)
    result = Some(family.runSync(make(), cfg))
  }

  Then("""these LF programs run on this family without a fault:""") { (t: DataTable) =>
    val problems = ExampleSteps.rows(t).map(_.head).flatMap { rel =>
      try
        val (make, cfg) = LfPrograms.mainOf(rel)
        val r = family.runSync(make(), cfg)
        Option.when(r.unhandled.nonEmpty)(s"$rel: ${r.unhandled.mkString("; ")}")
      catch case e: Exception => Some(s"$rel: $e")
    }
    Steps.equal(problems, Vector.empty, "programs with a fault")
  }

  Then("""the reactions at the tag \({duration}, {int}) ran in the order:""") {
    (d: Duration, m: Int, t: DataTable) =>
      Steps.equal(
        run.trace.filter(_.tag == Tag(d.toNanos, m.toLong)).map(_.reaction),
        ExampleSteps.rows(t).map(_.head),
        "reactions in commit order"
      )
  }
