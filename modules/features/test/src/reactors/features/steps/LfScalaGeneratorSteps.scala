package reactors.features.steps

import reactors.features.Steps
import reactors.tools.*

/** Steps of `features/023-lf-scala-generator`. */
trait LfScalaGeneratorSteps extends LfToolsWorld:

  private var generated: Option[Either[Vector[Diagnostic], String]] = None

  private def source: String =
    generated
      .getOrElse(sys.error("not generated"))
      .fold(ds => throw AssertionError(s"generation failed:\n${ds.mkString("\n")}"), identity)

  private def generate(pkg: String): Unit =
    generated = Some(
      ScalaGenerator.generate(lfProgram(toolsLfSource), ScalaGenerator.Options("my.runtime", pkg))
    )

  When("""the Scala generator generates the program""") { () => generate("generated") }

  When("""the Scala generator generates the program in package {string}""") { (p: String) =>
    generate(p)
  }

  Then("""the generated Scala contains {string}""") { (s: String) =>
    Steps.check(source.contains(s), s"missing '$s' in:\n$source")
  }

  Then("""the generated Scala does not contain {string}""") { (s: String) =>
    Steps.check(
      !source.contains(s),
      s"'$s' in:\n${source.linesIterator.filter(_.contains(s)).mkString("\n")}"
    )
  }

  Then("""the generated Scala contains these lines:""") { (doc: String) =>
    doc.linesIterator.map(_.trim).filter(_.nonEmpty).foreach { s =>
      Steps.check(source.contains(s), s"missing '$s' in:\n$source")
    }
  }

  Then("""the Scala generator reports no errors""") { () =>
    val errs = generated.getOrElse(sys.error("not generated")).left.toOption.toVector.flatten
    Steps.equal(errs.filter(_.isError), Vector.empty, "errors")
  }

  Then("""the Scala generator fails with an error that mentions {string}""") { (frag: String) =>
    generated.getOrElse(sys.error("not generated")) match
      case Right(src) => throw AssertionError(s"generated, expected an error:\n$src")
      case Left(ds)   =>
        val es = ds.filter(_.isError).map(_.message)
        Steps.check(es.exists(_.contains(frag)), s"no error with '$frag' in:\n${es.mkString("\n")}")
  }
