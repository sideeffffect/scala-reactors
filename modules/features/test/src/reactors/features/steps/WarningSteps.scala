package reactors.features.steps

import io.cucumber.datatable.DataTable
import reactors.*
import reactors.features.Steps
import reactors.tools.*

import scala.jdk.CollectionConverters.*

object WarningSteps:

  final class Narrow extends Reactor:
    val out = multiOutput[Int](2)

  final class Wide extends Reactor:
    val in = multiInput[Int](3)

  /** Widths 2 and 3: a width mismatch. */
  final class Mismatch extends Reactor:
    val n = child(Narrow())
    val w = child(Wide())
    connect(n.out, w.in)

/** Steps of `features/033-warnings`. */
trait WarningSteps extends LfToolsWorld:
  import WarningSteps.*

  private var warnProgram = Option.empty[() => Reactor]
  private var warnFound = Vector.empty[Diagnostic]

  private def warnAssembly: Vector[String] =
    Assembly.of(warnProgram.getOrElse(sys.error("no DSL program"))()).warnings.map(_.toString)

  private def warnOne: String = warnAssembly match
    case Vector(w) => w
    case ws        => throw AssertionError(s"expected one warning: $ws")

  Given("""a DSL program that connects an output of width 2 to an input of width 3""") { () =>
    warnProgram = Some(() => Mismatch())
  }

  Then("""its assembly warning starts with {string}""") { (s: String) =>
    Steps.check(warnOne.startsWith(s), s"'$warnOne' does not start with '$s'")
  }

  Then("""its assembly warning ends with {string}""") { (s: String) =>
    Steps.check(warnOne.endsWith(s), s"'$warnOne' does not end with '$s'")
  }

  When("""the validator and the Scala generator check the program""") { () =>
    val prog = lfProgram(toolsLfSource)
    val gen = ScalaGenerator.generateWithWarnings(prog, ScalaGenerator.Options("rt", "p"))
    warnFound = Validator.validate(prog) ++ gen.fold(identity, _._2)
  }

  Then("""they report warnings of the kinds {string}""") { (list: String) =>
    val want = LfValidatorSteps.names(list).toSet
    val got = warnFound.filter(_.isWarning).flatMap(_.kind).map(_.id).toSet
    Steps.equal(got, want, s"kinds of:\n${warnFound.mkString("\n")}")
  }

  Then("""every warning they report has one of the kinds""") { () =>
    val ids = Warning.values.map(_.id).toSet
    warnFound.filter(_.isWarning).foreach { d =>
      Steps.check(d.kind.exists(k => ids(k.id)), s"no kind: $d")
      Steps.check(d.toString.startsWith(s"warning[${d.kind.fold("")(_.id)}]: "), s"shown as: $d")
    }
  }

  Then("""the warning kinds have exactly these ids:""") { (table: DataTable) =>
    val want = table.asList().asScala.toVector.map(_.trim)
    Steps.equal(Warning.values.toVector.map(_.id), want, "ids")
  }

  Then("""every warning id is kebab case and names one kind""") { () =>
    Warning.values.foreach { k =>
      Steps.check(k.id.matches("[a-z]+(-[a-z]+)*"), s"not kebab case: ${k.id}")
      Steps.equal(Warning.values.count(_.id == k.id), 1, s"kinds with id ${k.id}")
      Steps.equal(Warning.of(k.id), Some(k), s"kind of ${k.id}")
    }
  }
