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
    Examples.mainOf(file(rel), mainName(rel))

  private def mainName(rel: String)(using LfParser): String =
    load(file(rel)).mainClass.getOrElse(throw AssertionError(s"$rel: no main reactor")).name

  /** The program of `rel` run as its generated `main` runs it: with its `@wcet` body times. */
  def run(family: reactors.features.Family, rel: String)(using LfParser): RunResult =
    val (make, cfg) = mainOf(rel)
    val p = make()
    family.runSync(p, cfg, Examples.bodyTimeOf(file(rel), mainName(rel))(p))

/** Steps that run an LF program of `modules/examples-common/lf/` by its path. The `Then` steps of
  * 027 (`the example port ...`) read its run.
  */
trait LfProgramSteps extends World:

  private given LfParser = family.parser

  When("""the LF program {string} runs""") { (rel: String) =>
    result = Some(LfPrograms.run(family, rel))
  }

  Then("""these LF programs run on this family without a fault:""") { (t: DataTable) =>
    val problems = ExampleSteps.rows(t).map(_.head).flatMap { rel =>
      try
        val r = LfPrograms.run(family, rel)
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
