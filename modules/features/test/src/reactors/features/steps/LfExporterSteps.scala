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

/** Scala programs that the scenarios of 024 export. The class names appear in the LF. */
object LfExporterFixtures:
  final class Src extends Stateless:
    val out = Output[Int]
    override def outputs = Vector(out)
    override def reactions =
      Vector(Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 1)))

  final class Dst extends Stateless:
    val in = Input[Int]
    val seen = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(seen))((s, v) => (s, seen := v.get(in)))
        .tardy((s, _) => (s, seen := -1))
    )

  final class Fed extends Federation(Coordination.Centralized, Host("10.0.0.1", 15100)):
    val s = Federate(Src(), at = Host("10.0.0.2", 15101), maxwait = Some(10.ms))
    val d = Federate(Dst())
    override def children = Vector(s, d)
    override def connections =
      Vector(Federation.link(s.out(_.out), d.in(_.in), Some(5.ms), absentAfter = 2.ms))

  final class One extends Stateless:
    val out = Output[Int]
    override def outputs = Vector(out)
    override def reactions =
      Vector(Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 1)))

  final class OneFed extends Federation():
    val a = Federate(One())
    override def children = Vector(a)

  final class FailingFed extends Federation():
    val a = Federate(One(), onUnhandledFault = OnUnhandledFault.FailFederate)
    val b = Federate(Dst())
    override def children = Vector(a, b)
    override def connections = Vector(Federation.link(a.out(_.out), b.in(_.in)))

  /** LF `state n: Int = 0`, for the export (a Scala definition has no LF state of its own). */
  private val counterState = LfExtra.State(None, "n", "Int", "0", false)

  final class Hello extends Reactor:
    type S <: Rec { val n: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](n = 0)
    val out = Output[Int]
    val t = Timer(Duration.Zero, 10.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def lfExtras = Vector(counterState)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) =>
        (s.withN(s.n + 1), out := s.n + 1)
      )
    )

  final class Top extends Stateless:
    val h = Child(Hello())
    override def children = Vector(h)

  final class Dog extends Reactor:
    type S <: Rec { val n: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](n = 0)
    val a = LogicalAction[Unit]()
    val w =
      Watchdog(5.ms, effects = Vector(a)).onExpiry[S]((s, _) => (s.withN(s.n + 1), Effects.none))
    override def actions = Vector(a)
    override def watchdogs = Vector(w)
    override def lfExtras = Vector(counterState)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(w))((s, _) => (s, w.started())),
      Reaction[S](on = Vector(w))((s, _) => (s, Effects.none)),
      Reaction[S](on = Vector(a))((s, _) => (s, Effects.none))
    )

  final class Leaf extends Stateless:
    val o = Output[Int]
    override def outputs = Vector(o)

  final class EnclaveTop extends Stateless:
    val s = Child(Leaf(), enclave = true)
    override def children = Vector(s)

  final class Pulse extends Stateless:
    val t = Timer()
    override def timers = Vector(t)
    override def reactions = Vector(Reaction[S](on = Vector(t))((s, _) => (s, Effects.none)))

  final class MaxwaitTop extends Stateless:
    val a = Child(Pulse(), enclave = true, maxwait = Some(20.ms))
    override def children = Vector(a)

  final class FaultR extends Stateless:
    val t = Timer()
    override def timers = Vector(t)
    override def reactions =
      Vector(Reaction[S](on = Vector(t))((s, _) => (s, Effects.none)).deadlineFault(3.ms))

  final class FaultTop extends Stateless:
    val r = Child(FaultR())
    val sup = Supervisor(r)
    override def children = Vector(r)
    override def supervisors = Vector(sup)

  final class DeadlineR extends Stateless:
    val t = Timer()
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t))((s, _) => (s, Effects.none))
        .deadline(3.ms)((s, _) => (s, Effects.none))
    )

  final class DeadlineTop extends Stateless:
    val r = Child(DeadlineR())
    override def children = Vector(r)

  val programs: Map[String, () => Reactor] = Map(
    "Fed" -> (() => Fed()),
    "OneFed" -> (() => OneFed()),
    "FailingFed" -> (() => FailingFed()),
    "Top" -> (() => Top()),
    "Dog" -> (() => Dog()),
    "EnclaveTop" -> (() => EnclaveTop()),
    "MaxwaitTop" -> (() => MaxwaitTop()),
    "FaultTop" -> (() => FaultTop()),
    "DeadlineTop" -> (() => DeadlineTop())
  )

/** Steps of `features/024-lf-exporter`. */
trait LfExporterSteps extends LfToolsWorld:

  private var scalaProgram: Option[() => Reactor] = None

  private def exported: String = toolsLfSource

  private def unescape(s: String): String = s.replace("\\n", "\n")

  // The text after the name describes the fixture for the reader.
  Given("""^the Scala program "([^"]*)": .*$""") { (name: String) =>
    scalaProgram = Some(
      LfExporterFixtures.programs.getOrElse(name, throw AssertionError(s"no Scala program $name"))
    )
  }

  When("""the LF exporter exports it""") { () =>
    val main = scalaProgram.getOrElse(sys.error("no Scala program"))()
    toolsLfText = Some(exportLf(main))
  }

  When("""the LF exporter exports it with RunConfig\(keepalive = true)""") { () =>
    val main = scalaProgram.getOrElse(sys.error("no Scala program"))()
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
    roundTrip("program", scalaProgram.getOrElse(sys.error("no Scala program"))())
  }

  Then(
    """every Scala program of these scenarios, exported to LF, parses back to the exported model, validates without errors, and generates back"""
  ) { () =>
    LfExporterFixtures.programs.toVector.sortBy(_._1).foreach((n, make) => roundTrip(n, make()))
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
      val text = exportLf(RNet(spec))
      val prog = lfProgram(text)
      val errs = Validator.validate(prog).filter(_.isError)
      Elaborator.assemble(prog) match
        case Left(ds) => Prop.falsified :| s"${ds.mkString("\n")}\n$text"
        case Right(l) =>
          Prop(
            errs.isEmpty &&
              LfValidatorSteps.levels(l) == LfValidatorSteps.levels(Assembly.of(RNet(spec)))
          ) :| s"$errs\n$text"
    }
    PropertyCheck.run("ExportKeepsLevels", prop, minSuccessfulTests = 300).orThrow
  }
