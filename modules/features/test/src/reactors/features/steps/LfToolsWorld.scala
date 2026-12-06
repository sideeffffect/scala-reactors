package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}
import reactors.lf.LfParser
import reactors.tools.*

/** State and steps shared by the LF tool features (022 validator, 023 generator, 024 exporter, 025
  * diagrams): the LF text of the scenario and its elaborated assembly.
  */
trait LfToolsWorld extends World:
  given LfParser = family.parser

  /** The LF source of the scenario. */
  var toolsLfText: Option[String] = None
  var assembly: Option[Either[Vector[Diagnostic], Assembly]] = None

  def toolsLfSource: String =
    toolsLfText.getOrElse(sys.error("no LF program: a Given step must set one"))

  /** Parses `text`; a parse error fails the step. */
  def lfProgram(text: String): LfProgram =
    LfProgram
      .fromString(text)
      .fold(ds => throw AssertionError(ds.mkString("\n") + "\n" + text), identity)

  def lfErrors(text: String): Vector[String] =
    Validator.validate(lfProgram(text)).filter(_.isError).map(_.message)

  def assembled: Assembly =
    assembly
      .getOrElse(sys.error("not elaborated"))
      .fold(ds => throw AssertionError(s"elaboration failed: ${ds.mkString("\n")}"), identity)

  /** Exports `main` to LF; an export error fails the step. */
  def exportLf(main: Reactor, cfg: Option[RunConfig] = None): String =
    LfExporter.toLf(main, cfg).fold(es => throw AssertionError(es.mkString("\n")), identity)

  /** The program without its first line (`target Scala`), as the exporter writes it. */
  def withoutTarget(text: String): String = text.linesIterator.drop(1).mkString("\n")

  Given("""the LF program for the tools:""") { (doc: String) => toolsLfText = Some(doc) }

  When("""the elaborator assembles the program""") { () =>
    assembly = Some(Elaborator.assemble(lfProgram(toolsLfSource)))
  }

  Then("""elaboration fails with an error that mentions {string}""") { (frag: String) =>
    val ds = assembly.getOrElse(sys.error("not elaborated")).left.getOrElse(Vector.empty)
    Steps.check(ds.exists(_.message.contains(frag)), s"no elaboration error with '$frag' in $ds")
  }
