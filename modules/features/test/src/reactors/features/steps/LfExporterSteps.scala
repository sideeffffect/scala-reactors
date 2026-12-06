package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.Prop
import reactors.*
import reactors.RandomNetworks.*
import reactors.features.Steps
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

  val programs: Map[String, () => Reactor] = Map(
    "Fed" -> (() => Fed()),
    "OneFed" -> (() => OneFed()),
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

  Then("""the exported LF parses, and the Scala generator generates it back""") { () =>
    val back = ScalaGenerator.generate(lfProgram(exported), ScalaGenerator.Options("my.runtime"))
    Steps.check(back.isRight, s"${back.left.toOption.mkString}\n$exported")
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
