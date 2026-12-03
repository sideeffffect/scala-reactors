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
