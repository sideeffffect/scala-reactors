package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.Prop
import reactors.*
import reactors.RandomNetworks.*
import reactors.features.Steps
import examples.Canon
import reactors.lf as ast
import reactors.tools.*

/** Scala programs that the scenarios of 024 export (in [[LfExporterPrograms]]). */
object LfExporterFixtures:
  import LfExporterPrograms.*
  val programs: Map[String, () => Any] = Map(
    "Fed" -> (() => Fed()),
    "OneFed" -> (() => OneFed()),
    "FailingFed" -> (() => FailingFed()),
    "Top" -> (() => Top()),
    "Dog" -> (() => Dog()),
    "EnclaveTop" -> (() => EnclaveTop()),
    "MaxwaitTop" -> (() => MaxwaitTop()),
    "FaultTop" -> (() => FaultTop()),
    "DeadlineTop" -> (() => DeadlineTop()),
    "PhysicalTop" -> (() => PhysicalTop())
  )

/** Steps of `features/024-lf-exporter`. */
trait LfExporterSteps extends LfToolsWorld:

  private var scalaProgram: Option[() => Any] = None

  private def exported: String = toolsLfSource

  private def unescape(s: String): String = s.replace("\\n", "\n")

  // The text after the name describes the fixture for the reader.
  Given("""^the Scala program "([^"]*)": .*$""") { (name: String) =>
    scalaProgram = Some(
      LfExporterFixtures.programs.getOrElse(name, throw AssertionError(s"no Scala program $name"))
    )
  }

  When("""the LF exporter exports it""") { () =>
    val main = cap.Program.coreOf(scalaProgram.getOrElse(sys.error("no Scala program"))())
    toolsLfText = Some(exportLf(main))
  }

  When("""the LF exporter exports it with RunConfig\(keepalive = true)""") { () =>
    val main = cap.Program.coreOf(scalaProgram.getOrElse(sys.error("no Scala program"))())
    toolsLfText = Some(exportLf(main, Some(RunConfig(keepalive = true))))
  }

  Then("""the exported LF contains {string}""") { (s: String) =>
    Steps.check(exported.contains(unescape(s)), s"missing '$s' in:\n$exported")
  }

  Then("""the exported LF does not contain {string}""") { (s: String) =>
    Steps.check(!exported.contains(unescape(s)), s"'$s' in:\n$exported")
  }

  Then("""the exported LF contains these lines:""") { (doc: String) =>
    doc.linesIterator.map(_.trim).filter(_.nonEmpty).foreach { s =>
      Steps.check(exported.contains(s), s"missing '$s' in:\n$exported")
    }
  }

  /** Invariant ExportRoundTrips for one program: the LF text parses back to the model that the
    * exporter built (in normal form), validates without errors, and generates back.
    */
  private def roundTrip(name: String, main: Reactor): Unit =
    val model = LfExporter
      .exportModel(main)
      .fold(es => throw AssertionError(s"$name: ${es.mkString("\n")}"), _.model)
    val text = ast.Formatter.format(model)
    val parsed = family.parser
      .parse(text)
      .fold(e => throw AssertionError(s"$name: ${e.message}\n$text"), identity)
    val canon = Canon(model.reactors)
    Steps.equal(
      parsed.reactors.map(canon.reactor),
      model.reactors.map(canon.reactor),
      s"$name: classes read back\n$text"
    )
    Steps.equal(canon.target(parsed.target), canon.target(model.target), s"$name: target")
    val prog = lfProgram(text)
    Steps.equal(
      Validator.validate(prog).filter(_.isError).map(_.message),
      Vector.empty,
      s"$name: validation errors\n$text"
    )
    val back = ScalaGenerator.generate(prog, ScalaGenerator.Options("my.runtime"))
    Steps.check(back.isRight, s"$name: ${back.left.toOption.mkString}\n$text")

  Then(
    """the exported LF parses back to the exported model, validates without errors, and the Scala generator generates it back"""
  ) { () =>
    roundTrip(
      "program",
      cap.Program.coreOf(scalaProgram.getOrElse(sys.error("no Scala program"))())
    )
  }

  Then(
    """every Scala program of these scenarios, exported to LF, parses back to the exported model, validates without errors, and generates back"""
  ) { () =>
    LfExporterFixtures.programs.toVector
      .sortBy(_._1)
      .foreach((n, make) => roundTrip(n, cap.Program.coreOf(make())))
  }

  Then("""the exported LF declares the reactor classes {string}""") { (cs: String) =>
    val m = family.parser
      .parse(exported)
      .fold(e => throw AssertionError(s"${e.message}\n$exported"), identity)
    Steps.equal(m.reactors.flatMap(_.name).toSet, LfValidatorSteps.names(cs).toSet, "classes")
  }

  Then(
    """for any random network, the LF exported from the Scala network validates and has the levels of the Scala network"""
  ) { () =>
    val prop = Prop.forAll(genNet()) { spec =>
      val text = exportLf(net(spec))
      val prog = lfProgram(text)
      val errs = Validator.validate(prog).filter(_.isError)
      Elaborator.assemble(prog) match
        case Left(ds) => Prop.falsified :| s"${ds.mkString("\n")}\n$text"
        case Right(l) =>
          Prop(
            errs.isEmpty &&
              LfValidatorSteps.levels(l) == LfValidatorSteps.levels(Assembly.of(net(spec)))
          ) :| s"$errs\n$text"
    }
    PropertyCheck.run("ExportKeepsLevels", prop, minSuccessfulTests = 300).orThrow
  }
