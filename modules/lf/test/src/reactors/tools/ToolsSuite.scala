package reactors.tools

import munit.FunSuite
import reactors.*

/** LF tools with one LF parser; each `lfs-*` module runs it with its parser. */
abstract class ToolsSuite extends FunSuite:
  given parser: reactors.lf.LfParser

  private def prog(body: String, target: String = "Scala"): LfProgram =
    LfProgram.fromString(s"target $target\n$body").fold(ds => fail(ds.mkString("\n")), identity)

  private def errors(body: String): Vector[String] =
    Validator.validate(prog(body)).filter(_.isError).map(_.message)

  private def assertError(body: String, fragment: String)(using munit.Location): Unit =
    val es = errors(body)
    assert(es.exists(_.contains(fragment)), s"no error with '$fragment' in:\n${es.mkString("\n")}")

  private val pipeline =
    """reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      |reactor Dst { input in: int  reaction(in) {= () =} }
      |main reactor { s = new Src()  d = new Dst()  s.out -> d.in }
      |""".stripMargin

  test("valid program has no errors"):
    assertEquals(errors(pipeline), Vector.empty)

  test("unknown port"):
    assertError(
      """reactor A { output out: int }
        |main reactor { a = new A()  b = new A()  a.nope -> b.out }
        |""".stripMargin,
      "nope"
    )

  test("connection direction: output to output is an error"):
    val es = errors(
      """reactor A { output out: int }
        |main reactor { a = new A()  b = new A()  a.out -> b.out }
        |""".stripMargin
    )
    assert(es.nonEmpty, "expected an error")

  test("causality loop is detected, and `after` breaks it"):
    val loop =
      """reactor P { input in: int  output out: int  reaction(in) -> out {= out.set(in.get) =} }
        |main reactor { a = new P()  b = new P()  a.out -> b.in  b.out -> a.in%s }
        |""".stripMargin
    assertError(loop.format(""), "causality loop")
    assertEquals(errors(loop.format(" after 1 ms")), Vector.empty)

  test("bad time unit"):
    assertError("main reactor { timer t(0, 10 parsecs) }", "parsecs")

  test("two initial modes"):
    assertError(
      """main reactor {
        |  initial mode A { reaction(startup) {= () =} }
        |  initial mode B { reaction(startup) {= () =} }
        |}
        |""".stripMargin,
      "initial"
    )

  test("elaboration assigns levels along the data path"):
    val asm = Elaborator.assemble(prog(pipeline)).fold(ds => fail(ds.mkString), identity)
    val levels = asm.reactions.map(ri => ri.reaction.fqn -> ri.level).toMap
    assert(levels("main.s.reaction_1") < levels("main.d.reaction_1"), levels.toString)

  test("diagrams mention every instance"):
    val asm = Elaborator.assemble(prog(pipeline)).fold(ds => fail(ds.mkString), identity)
    val dot = Diagram.dot(asm)
    val mmd = Diagram.mermaid(asm)
    assert(dot.startsWith("digraph"), dot)
    assert(mmd.startsWith("flowchart"), mmd)
    List("s", "d").foreach { n =>
      assert(dot.contains(n), dot)
      assert(mmd.contains(n), mmd)
    }

  test("Scala generator rejects non-Scala targets"):
    assert(
      ScalaGenerator.generate(prog(pipeline, "C"), ScalaGenerator.Options("my.runtime")).isLeft
    )

  test("Scala generator emits classes, a main object and the package"):
    val src = ScalaGenerator
      .generate(prog(pipeline), ScalaGenerator.Options("my.runtime", "my.pkg"))
      .fold(ds => fail(ds.mkString), identity)
    List("package my.pkg", "class Src", "class Dst", "object ").foreach(s =>
      assert(src.contains(s), s"missing '$s' in:\n$src")
    )

  private def gen(body: String, target: String = "Scala"): Either[Vector[Diagnostic], String] =
    ScalaGenerator.generate(prog(body, target), ScalaGenerator.Options("my.runtime"))

  private val federated =
    """reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      |reactor Dst { input in: int  reaction(in) {= () =} tardy {= println(intendedTag(in)) =} }
      |federated reactor Fed at 10.0.0.1:15100 {
      |  @maxwait(10 ms) s = new Src() at user@10.0.0.2:15101;
      |  @maxwait(forever) d = new Dst() at [::1]:15102;
      |  @absent_after(forever) s.out -> d.in after 5 ms
      |}
      |""".stripMargin

  test("Scala generator: federated reactor, at, @maxwait, @absent_after, tardy, coordination"):
    val src = gen(federated).fold(ds => fail(ds.mkString("\n")), identity)
    List(
      "class Fed() extends Federation(Coordination.Decentralized, Host(\"10.0.0.1\", 15100)), Fed.Body",
      "trait Body extends Federation:",
      "val s = federateNamed(\"s\", Src(), Host(\"10.0.0.2\", 15101), Some(10.ms))",
      "val d = federateNamed(\"d\", Dst(), Host(\"::1\", 15102), None)",
      "link(s.out(_.out), d.in(_.in), Some(5.ms), absentAfter = Duration.Forever)",
      "}.tardy {",
      "LfMain.runFederation(program(), config, args)"
    ).foreach(x => assert(src.contains(x), s"missing '$x' in:\n$src"))
    val central = gen(federated, "Scala { coordination: centralized }")
      .fold(ds => fail(ds.mkString("\n")), identity)
    assert(central.contains("Federation(Coordination.Centralized"), central)
    assert(
      !central.contains("coordination"),
      central.linesIterator.filter(_.contains("coord")).mkString
    )

  test("Scala generator: what a federation cannot hold is an error"):
    def errs(body: String) = gen(body).fold(_.filter(_.isError).map(_.message), _ => Vector.empty)
    val bank = errs("reactor A { }\nfederated reactor { a = new[2] A() }")
    assert(bank.exists(_.contains("bank of federates")), bank)
    val reaction = errs("federated reactor { reaction(startup) {= () =} }")
    assert(reaction.exists(_.contains("only federates")), reaction)
    val inner = errs(
      "reactor A { output out: int }\nreactor B { input in: int }\n" +
        "federated reactor { a = new A()  b = new B()  a.out -> b.in }"
    )
    assertEquals(inner, Vector.empty)

  test("LF exporter: a Federation exports as a federated reactor and generates back"):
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
    val text = LfExporter.toLf(Fed(), None).fold(es => fail(es.mkString("\n")), identity)
    List(
      "coordination: centralized",
      "federated reactor Fed at 10.0.0.1:15100",
      "@maxwait(10 ms)",
      "at 10.0.0.2:15101;",
      "@absent_after(2 ms)",
      "after 5 ms",
      "tardy {="
    ).foreach(x => assert(text.contains(x), s"missing '$x' in:\n$text"))
    val exported =
      LfProgram.fromString(text).fold(ds => fail(ds.mkString("\n") + "\n" + text), identity)
    val back = ScalaGenerator.generate(exported, ScalaGenerator.Options("my.runtime"))
    assert(back.isRight, back.left.toOption.mkString)

  test("LF exporter: hand-written Scala reactor round-trips through the parser"):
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
    val text = LfExporter.toLf(Top(), None).fold(es => fail(es.mkString("\n")), identity)
    val m =
      parser.parse(text).fold(e => fail(s"${e.message}\n$text"), identity)
    assertEquals(m.reactors.flatMap(_.name).toSet, Set("Hello", "Top"))
    assert(text.contains("timer t(0, 10 ms)"), text)
    assert(text.contains("n.update(_ + 1)"), text)
    assertEquals(
      Validator.validate(prog(text.linesIterator.drop(1).mkString("\n"))).filter(_.isError),
      Vector.empty
    )

  test("watchdogs: LF export, validation, and trigger/effect resolution"):
    final class Dog extends Reactor:
      val a = logicalAction[Unit]()
      val n = state(0)
      val w = watchdog(5.ms, a)(n.update(_ + 1))
      reaction(startup).effects(w)(w.start())
      reaction(w)(())
      reaction(a)(())
    val text = LfExporter.toLf(Dog(), None).fold(es => fail(es.mkString("\n")), identity)
    assert(text.contains("watchdog w(5 ms) -> a"), text)
    assert(text.contains("reaction(startup) -> w"), text)
    assert(text.contains("reaction(w)"), text)
    assertEquals(
      Validator.validate(prog(text.linesIterator.drop(1).mkString("\n"))).filter(_.isError),
      Vector.empty
    )

  test("@enclave: elaboration marks enclaves (also bank members); export keeps the attribute"):
    val asm = Elaborator
      .assemble(prog("""
        reactor S { output o: int  timer t  reaction(t) -> o {= =} }
        reactor K { input i: int  reaction(i) {= =} }
        main reactor {
          @enclave
          s = new S()
          @enclave
          k = new[2] K()
          s.o -> k.i after 1 ms
        }"""))
      .fold(ds => fail(ds.mkString), identity)
    assertEquals(asm.enclaveCount, 4)
    assertEquals(asm.crossEdges.size, 1)
    final class Leaf extends Reactor:
      val o = output[Int]
    final class Top extends Reactor:
      val s = enclave(Leaf())
    val text = LfExporter.toLf(Top(), None).fold(es => fail(es.mkString("\n")), identity)
    assert(text.contains("@enclave\n  s = new Leaf()"), text)

  test("watchdog handler effect must be an action"):
    assertError(
      "main reactor { output o: int  watchdog w(1 ms) -> o {= =} }",
      "must be an action"
    )
