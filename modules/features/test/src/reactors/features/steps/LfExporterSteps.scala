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
  final class Src extends Reactor:
    val out = output[Int]
    reaction(startup).effects(out)(out.set(1))

  final class Dst extends Reactor:
    val in = input[Int]
    val seen = output[Int]
    reaction(in).effects(seen)(seen.set(in.get)).tardy(seen.set(-1))

  final class Fed extends Federation(Coordination.Centralized, Host("10.0.0.1", 15100)):
    val s = federate(Src(), at = Host("10.0.0.2", 15101), maxwait = Some(10.ms))
    val d = federate(Dst())
    link(s.out(_.out), d.in(_.in), Some(5.ms), absentAfter = 2.ms)

  final class One extends Reactor:
    val out = output[Int]
    reaction(startup).effects(out)(out.set(1))

  final class OneFed extends Federation():
    val a = federate(One())

  final class FailingFed extends Federation():
    val a = federate(One(), onUnhandledFault = OnUnhandledFault.FailFederate)
    val b = federate(Dst())
    link(a.out(_.out), b.in(_.in))

  final class Hello extends Reactor:
    val out = output[Int]
    val t = timer(Duration.Zero, 10.ms)
    val n = state(0)
    reaction(t).effects(out) {
      n.update(_ + 1)
      out.set(n.get)
    }

  final class Top extends Reactor:
    val h = child(Hello())

  final class Dog extends Reactor:
    val a = logicalAction[Unit]()
    val n = state(0)
    val w = watchdog(5.ms, a)(n.update(_ + 1))
    reaction(startup).effects(w)(w.start())
    reaction(w)(())
    reaction(a)(())

  final class Leaf extends Reactor:
    val o = output[Int]

  final class EnclaveTop extends Reactor:
    val s = enclave(Leaf())

  final class Pulse extends Reactor:
    val t = timer()
    reaction(t)(())

  final class MaxwaitTop extends Reactor:
    val a = enclave(Pulse(), 20.ms)

  final class FaultR extends Reactor:
    val t = timer()
    reaction(t)(()).deadlineFault(3.ms)

  final class FaultTop extends Reactor:
    val r = child(FaultR())
    val sup = supervise(r)

  final class DeadlineR extends Reactor:
    val t = timer()
    reaction(t)(()).deadline(3.ms)(())

  final class DeadlineTop extends Reactor:
    val r = child(DeadlineR())

  final class PhysicalTop extends Reactor:
    val t = timer()
    reaction(t)(())
    reaction(t).withPhysicalTime(sleep(1.ms))

  val programs: Map[String, () => Reactor] = Map(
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
