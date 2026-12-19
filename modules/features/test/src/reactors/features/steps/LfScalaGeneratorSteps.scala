package reactors.features.steps

import reactors.features.Steps
import reactors.tools.*

/** Steps of `features/023-lf-scala-generator`. */
trait LfScalaGeneratorSteps extends LfToolsWorld:

  private var generatedWith: Option[Either[Vector[Diagnostic], (String, Vector[Diagnostic])]] =
    None
  private def generated: Option[Either[Vector[Diagnostic], String]] =
    generatedWith.map(_.map(_._1))

  private def source: String =
    generated
      .getOrElse(sys.error("not generated"))
      .fold(ds => throw AssertionError(s"generation failed:\n${ds.mkString("\n")}"), identity)

  private def diagnostics: Vector[Diagnostic] =
    generatedWith.getOrElse(sys.error("not generated")).toOption.toVector.flatMap(_._2)

  private def warnings: Vector[String] = diagnostics.map(_.message)

  private def generate(pkg: String): Unit =
    generatedWith = Some(
      ScalaGenerator.generateWithWarnings(
        lfProgram(toolsLfSource),
        ScalaGenerator.Options("my.runtime", pkg)
      )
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

  Then("""the Scala generator warns {string}""") { (w: String) =>
    Steps.check(warnings.contains(w), s"no warning '$w' in: ${warnings.mkString("; ")}")
  }

  Then("""the Scala generator informs {string}""") { (w: String) =>
    val infos = diagnostics.filter(_.severity == Severity.Info).map(_.message)
    Steps.check(infos.contains(w), s"no info '$w' in: ${diagnostics.mkString("; ")}")
  }

  Then("""the Scala generator says nothing about keepalive""") { () =>
    Steps.equal(warnings.filter(_.contains("keepalive")), Vector.empty, "keepalive diagnostics")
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
