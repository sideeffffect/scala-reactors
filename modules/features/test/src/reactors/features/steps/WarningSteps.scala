package reactors.features.steps

import io.cucumber.datatable.DataTable
import reactors.*
import reactors.features.Steps
import reactors.tools.*

import scala.jdk.CollectionConverters.*

object WarningSteps:

  final class Narrow extends Stateless:
    val out = MultiPort.output[Int](2)
    override def outputs = Vector(out)

  final class Wide extends Stateless:
    val in = MultiPort.input[Int](3)
    override def inputs = Vector(in)

  final class Sized(width: Int) extends Stateless:
    val in = MultiPort.input[Int](width)
    override def inputs = Vector(in)

  /** Widths 2 and 3: a width mismatch. */
  final class Mismatch extends Stateless:
    val n = Child(Narrow())
    val w = Child(Wide())
    override def children = Vector(n, w)
    override def connections = Vector(n(_.out) ~> w(_.in))

  /** Widths 2 and `width`, the connection allowing `allow`. */
  final class Pair(width: Int, allow: Set[Warning]) extends Stateless:
    val n = Child(Narrow())
    val w = Child(Sized(width))
    override def children = Vector(n, w)
    override def connections = Vector((n(_.out) ~> w(_.in)).allowing(allow.toSeq*))

  /** Two instances of [[Pair]]: widths 2 and 2 (no warning), 2 and 3 (a width mismatch). */
  final class Pairs extends Stateless:
    val fits = Child(Pair(2, Set(Warning.WidthMismatch)))
    val wide = Child(Pair(3, Set(Warning.WidthMismatch)))
    override def children = Vector(fits, wide)

/** Steps of `features/033-warnings`. */
trait WarningSteps extends LfToolsWorld:
  import WarningSteps.*

  private var warnProgram = Option.empty[() => Reactor]
  private var warnFound = Vector.empty[Diagnostic]

  private def warnMain: Reactor = warnProgram.getOrElse(sys.error("no DSL program"))()

  private def warnAssembly: Vector[String] = Assembly.lenient(warnMain).warnings.map(_.toString)

  private def warnOne: String = warnAssembly match
    case Vector(w) => w
    case ws        => throw AssertionError(s"expected one warning: $ws")

  Given("""a DSL program that connects an output of width 2 to an input of width 3""") { () =>
    warnProgram = Some(() => Mismatch())
  }

  Given(
    """a DSL program that connects an output of width 2 to an input of width {int}, allowing {word}"""
  ) { (width: Int, id: String) =>
    val k = Warning.of(id).getOrElse(throw AssertionError(s"no kind $id"))
    warnProgram = Some(() => Pair(width, Set(k)))
  }

  Given("""a DSL program that connects an output of width 2 to an input of width 2""") { () =>
    warnProgram = Some(() => Pair(2, Set.empty))
  }

  Given(
    """a DSL program with instances of one reactor class of widths 2 and 3, whose connection allows width-mismatch"""
  ) { () =>
    warnProgram = Some(() => Pairs())
  }

  Then("""Assembly.of fails with {string}""") { (s: String) =>
    try
      val _ = Assembly.of(warnMain)
      throw AssertionError("Assembly.of succeeded")
    catch
      case e: AssemblyError =>
        Steps.check(e.errors.exists(_.contains(s)), s"'$s' not in ${e.errors}")
  }

  Then("""Assembly.of succeeds""") { () =>
    Assembly.of(warnMain)
  }

  Then("""Assembly.lenient lists {int} warning(s), allowed""") { (n: Int) =>
    val ws = Assembly.lenient(warnMain).warnings
    Steps.equal(ws.size, n, s"warnings: $ws")
    Steps.check(ws.forall(_.allowed), s"not allowed: $ws")
  }

  When("""the LF exporter exports the DSL program""") { () =>
    toolsLfText = Some(exportLf(warnMain))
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
