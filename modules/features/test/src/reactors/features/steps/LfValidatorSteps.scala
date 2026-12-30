package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import io.cucumber.datatable.DataTable
import org.scalacheck.Prop
import reactors.*
import reactors.RandomNetworks.*
import reactors.features.Steps
import reactors.tools.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*
import scala.util.Try

object LfValidatorSteps:
  def levels(a: Assembly): Map[String, Int] =
    a.reactions.map(r => r.fqn -> r.level).toMap

  def precedence(a: Assembly): Set[(String, String)] =
    a.precedence.map((x, y) => a.reactions(x).fqn -> a.reactions(y).fqn).toSet

  def edges(a: Assembly): Set[(String, String, Option[Duration])] =
    a.edges.map(e => (a.portFqn(e.src), a.portFqn(e.dst), e.delay)).toSet

  def names(s: String): Vector[String] = s.split(",").map(_.trim).filter(_.nonEmpty).toVector

/** Steps of `features/022-lf-validator`. */
trait LfValidatorSteps extends LfToolsWorld:
  import LfValidatorSteps.*

  private var diagnostics = Vector.empty[Diagnostic]

  private def errorMessages: Vector[String] = diagnostics.filter(_.isError).map(_.message)
  private def warningMessages: Vector[String] = diagnostics.filterNot(_.isError).map(_.message)

  /** Directory of the LF files of a scenario that imports. */
  private lazy val lfDir: Path = Files.createTempDirectory("lf-validator")

  private def reactorNamed(fqn: String): Instance =
    assembled.instances
      .find(_.fqn == fqn)
      .getOrElse(throw AssertionError(s"no reactor $fqn in ${assembled.reactors.map(_.fqn)}"))

  private def supervisorNamed(n: String): Supervisor =
    assembled.supervisors
      .find(_.name == n)
      .getOrElse(throw AssertionError(s"no supervisor $n in ${assembled.supervisors}"))

  private def reactionNamed(fqn: String): ReactionInfo =
    assembled.reactions
      .find(_.fqn == fqn)
      .getOrElse(throw AssertionError(s"no reaction $fqn in ${levels(assembled).keys}"))

  Given(
    """^a supervisor action with the attribute @supervise\((.*)\) over the child "([^"]*)" of class W in a reactor with the initial mode M$"""
  ) { (attr: String, child: String) =>
    toolsLfText = Some(
      s"""target Scala
         |reactor W { }
         |main reactor { $child = new W()  initial mode M { }  @supervise($attr) logical action s: Vector<Fault> }
         |""".stripMargin
    )
  }

  When("""the LF validator checks the program""") { () =>
    diagnostics = Validator.validate(lfProgram(toolsLfSource))
  }

  Given("""the LF file {string} for the tools:""") { (name: String, doc: String) =>
    val _ = Files.writeString(lfDir.resolve(name), doc)
  }

  When("""the LF validator checks the file {string}""") { (name: String) =>
    val prog = LfProgram
      .load(lfDir.resolve(name))
      .fold(ds => throw AssertionError(ds.mkString("\n")), identity)
    diagnostics = Validator.validate(prog)
  }

  Then("""the validator reports a warning that mentions {string}""") { (frag: String) =>
    Steps.check(
      warningMessages.exists(_.contains(frag)),
      s"no warning with '$frag' in:\n${diagnostics.mkString("\n")}"
    )
  }

  Then("""the validator reports no warning that mentions {string}""") { (frag: String) =>
    Steps.check(
      !warningMessages.exists(_.contains(frag)),
      s"a warning with '$frag' in:\n${warningMessages.mkString("\n")}"
    )
  }

  Then("""^each of these targets is known: (.*)$""") { (list: String) =>
    names(list).foreach { t =>
      val text = s"target $t\nmain reactor { reaction(startup) {= =} }\n"
      val errs = lfErrors(text).filter(_.contains("target"))
      Steps.equal(errs, Vector.empty, s"target errors of $t")
    }
  }

  Then("""^each of these spacing policies is valid: (.*)$""") { (list: String) =>
    names(list).foreach { p =>
      val text =
        s"target Scala\nmain reactor { logical action a(0, 10 ms, \"$p\")  reaction(a) {= () =} }\n"
      Steps.equal(lfErrors(text), Vector.empty, s"errors with policy $p")
    }
  }

  Then("""^each of these unhandled fault policies is valid on a federate: (.*)$""") {
    (list: String) =>
      names(list).foreach { p =>
        val text =
          s"""target Scala
             |reactor A { output out: int }
             |reactor B { input in: int }
             |federated reactor { @on_unhandled_fault("$p") a = new A()  b = new B()  a.out -> b.in }
             |""".stripMargin
        Steps.equal(lfErrors(text), Vector.empty, s"errors with policy $p")
      }
  }

  private def serializerText(target: String, s: String): String =
    s"""target $target
       |reactor A { output o: Int }
       |reactor B { input i: Int  reaction(i) {= () =} }
       |main reactor { a = new A()  b = new B()  a.o -> b.i serializer "$s" }
       |""".stripMargin

  Then("""^each of these serializers is valid: (.*)$""") { (list: String) =>
    names(list).foreach { s =>
      Steps.equal(lfErrors(serializerText("Scala", s)), Vector.empty, s"errors with serializer $s")
    }
  }

  Then("""with target Python the serializer {string} is valid""") { (s: String) =>
    val errs = lfErrors(serializerText("Python", s)).filter(_.contains("Serializer"))
    Steps.equal(errs, Vector.empty, s"serializer errors with $s")
  }

  Then("""the validator reports {int} warning(s) of kind {string}""") { (n: Int, id: String) =>
    Steps.equal(
      diagnostics.filter(_.kind.exists(_.id == id)).size,
      n,
      s"warnings of kind $id in:\n${diagnostics.mkString("\n")}"
    )
  }

  Then("""the validator reports no errors""") { () =>
    Steps.equal(errorMessages, Vector.empty, "errors")
  }

  // A regex, so that a fragment may contain quotes (`"__"`).
  Then("""^the validator reports an error that mentions "(.*)"$""") { (frag: String) =>
    Steps.check(
      errorMessages.exists(_.contains(frag)),
      s"no error with '$frag' in:\n${errorMessages.mkString("\n")}"
    )
  }

  Then("""the validator reports no error that mentions {string}""") { (frag: String) =>
    Steps.check(
      !errorMessages.exists(_.contains(frag)),
      s"an error with '$frag' in:\n${errorMessages.mkString("\n")}"
    )
  }

  Then("""each of these LF time units is valid in a timer, an after delay and a deadline:""") {
    (table: DataTable) =>
      val units = table.asList().asScala.toVector.flatMap(names)
      Steps.check(units.nonEmpty, "no units")
      units.foreach { u =>
        val text =
          s"""target Scala
             |reactor P { input in: int  output out: int  timer t(1 $u, 2 $u)
             |  reaction(t) -> out {= (s, _) => (s, out := 1) =} deadline(3 $u) {= () =} }
             |reactor Q { input in: int  reaction(in) {= () =} }
             |main reactor { p = new P()  q = new Q()  p.out -> q.in after 4 $u }
             |""".stripMargin
        Steps.equal(lfErrors(text), Vector.empty, s"errors with unit $u")
      }
  }

  Then("""reaction {string} has a lower level than reaction {string}""") { (a: String, b: String) =>
    val ls = levels(assembled)
    Steps.check(ls(a) < ls(b), s"levels: $ls")
  }

  Then("""the supervisor {string} supervises {string}""") { (n: String, cs: String) =>
    Steps.equal(
      supervisorNamed(n).children.map(c =>
        assembled.instances.find(_.definition eq c).fold("?")(_.fqn)
      ),
      names(cs),
      s"children of $n"
    )
  }

  Then("""the supervisor {string} watches {string}""") { (n: String, ws: String) =>
    Steps.equal(supervisorNamed(n).strategy.watched.map(assembled.fqn), names(ws), s"watched by $n")
  }

  Then(
    """the supervisor {string} has scope rest_for_one, restart delay {duration}, at most {int} restarts within {duration}"""
  ) { (n: String, delay: Duration, max: Int, within: Duration) =>
    val st = supervisorNamed(n).strategy
    Steps.equal(st.scope, RestartScope.RestForOne, "scope")
    Steps.equal((st.restartDelay, st.maxRestarts, st.within), (delay, max, within), "intensity")
  }

  Then(
    """the supervisor {string} resumes after a crash and switches mode after an expired watchdog"""
  ) { (n: String) =>
    val st = supervisorNamed(n).strategy
    Steps.equal(
      st.decide(Fault.Crashed("x", "y", Thrown("z", Vector.empty))),
      Directive.Resume,
      "crash"
    )
    Steps.check(
      st.decide(Fault.WatchdogExpired("x", "y")).isInstanceOf[Directive.Switch],
      "an expired watchdog does not switch mode"
    )
  }

  Then("""the elaborated program has one action {string}""") { (n: String) =>
    Steps.equal(assembled.actions.map(_.name).filter(_ == n), Vector(n), s"actions named $n")
  }

  Then("""the elaborated reactors with a maxwait are {string}""") { (s: String) =>
    val exp = names(s).map { kv =>
      val Array(k, v) = kv.split(" = ")
      k -> Steps.duration(v)
    }.toMap
    val got = assembled.instances.flatMap(r => r.placement.maxwait.map(r.fqn -> _)).toMap
    Steps.equal(got, exp, "maxwait")
  }

  Then("""reactor {string} is an enclave""") { (fqn: String) =>
    Steps.check(reactorNamed(fqn).isEnclave, s"$fqn is not an enclave")
  }

  Then("""there is no elaborated reactor {string}""") { (fqn: String) =>
    Steps.check(!assembled.reactors.exists(_.fqn == fqn), s"$fqn exists")
  }

  Then(
    """the elaborated program has {int} enclaves and {int} connection(s) between enclaves"""
  ) { (n: Int, cross: Int) =>
    Steps.equal(assembled.enclaveCount, n, "enclaves")
    Steps.equal(assembled.crossEdges.size, cross, "connections between enclaves")
  }

  Then("""reaction {string} turns a missed deadline into a fault""") { (fqn: String) =>
    Steps.check(reactionNamed(fqn).reaction.deadlineIsFault, s"$fqn: deadline is not a fault")
  }

  Then("""reaction {string} does not turn a missed deadline into a fault""") { (fqn: String) =>
    Steps.check(!reactionNamed(fqn).reaction.deadlineIsFault, s"$fqn: deadline is a fault")
  }

  Then(
    """for any random network, the validator reports a causality loop exactly when the Scala DSL assembly does, and exactly when the precedence graph of the network has a cycle"""
  ) { () =>
    val prop = Prop.forAll(genNet(loops = true)) { spec =>
      val scalaLoop =
        Try(Assembly.of(RNet(spec))).failed.toOption.exists(_.getMessage.contains("causality loop"))
      // Independent of Assembly: a cycle of the precedence graph built from the spec.
      val graphLoop = expectedLevels(spec).isEmpty
      val errs = lfErrors(toLf(spec))
      Prop(
        errs.exists(_.contains("causality loop")) == scalaLoop && scalaLoop == graphLoop &&
          errs.forall(_.contains("causality loop"))
      ) :| s"dsl $scalaLoop, graph $graphLoop, LF $errs\n${toLf(spec)}"
    }
    PropertyCheck.run("LoopVerdictAgreesWithDsl", prop, minSuccessfulTests = 300).orThrow
  }

  Then(
    """for any random network, every undelayed data dependency of the elaborated LF goes to a higher level"""
  ) { () =>
    val prop = Prop.forAll(genNet()) { spec =>
      Elaborator.assemble(lfProgram(toLf(spec))) match
        case Left(ds) => Prop.falsified :| ds.mkString("\n")
        case Right(a) =>
          val next = a.edges.filterNot(_.isDelayed).groupMap(_.src)(_.dst)
          def reach(p: Int, seen: Set[Int]): Set[Int] =
            next
              .getOrElse(p, Vector.empty)
              .filterNot(seen)
              .foldLeft(seen + p)((s, q) => reach(q, s))
          val bad = for
            w <- a.reactions
            p <- w.writePorts
            q <- reach(p, Set.empty)
            r <- a.reactions
            // readPorts also holds the reaction's own effects: those are not data from w.
            if (r.triggerPorts.contains(q) || r.readPorts(q)) && !r.writePorts(q)
            if r.rid != w.rid && w.level >= r.level
          yield s"${w.fqn} L${w.level} -> ${r.fqn} L${r.level}"
          Prop(bad.isEmpty) :| s"${bad.mkString("\n")}\n${toLf(spec)}"
    }
    PropertyCheck.run("LevelsFollowDataPath", prop, minSuccessfulTests = 300).orThrow
  }

  Then(
    """for any random network, the elaborated LF and the Scala DSL have the same levels, precedence and connections"""
  ) { () =>
    val prop = Prop.forAll(genNet()) { spec =>
      val s = Assembly.of(RNet(spec))
      Elaborator.assemble(lfProgram(toLf(spec))) match
        case Left(ds) => Prop.falsified :| ds.mkString("\n")
        case Right(l) =>
          Prop(levels(l) == levels(s) && precedence(l) == precedence(s) && edges(l) == edges(s)) :|
            toLf(spec)
    }
    PropertyCheck.run("ElaborationAgreesWithDsl", prop, minSuccessfulTests = 300).orThrow
  }
