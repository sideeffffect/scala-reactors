package reactors.safe

import Compile.errors

/** The core DSL is capture-checked too: in a source compiled with capture checking (not safe mode),
  * a core reactor cannot keep its `ReactionContext` after the reaction.
  */
class CoreCaptureSuite extends munit.FunSuite:
  override val munitTimeout = scala.concurrent.duration.Duration(5, "min")

  private def cc(body: String): String =
    s"""import language.experimental.captureChecking
       |import reactors.*
       |
       |$body
       |""".stripMargin

  private def rejects(src: String)(using munit.Location): Unit =
    val es = errors(cc(src))
    assert(es.exists(_.contains("cannot flow")), s"no capture error:\n${es.mkString("\n")}")

  test("a core reactor that keeps to the rules compiles with capture checking") {
    assertEquals(
      errors(cc("""
        |class K extends Reactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  val n = state(0)
        |  reaction(in).effects(out) {
        |    n.update(_ + 1)
        |    out.set(in.get + n.get)
        |  }.deadline(1.ms)(out.set(0))
        |  val w = watchdog(1.ms)(requestStop())
        |  reaction(in).pure(v => n := v(n) + 1)
        |""".stripMargin)),
      Vector.empty
    )
  }

  test("a core reactor cannot keep its context in a state") {
    rejects("""
      |class K extends Reactor:
      |  val in = input[Int]
      |  val box = state[Option[ReactionContext]](None)
      |  reaction(in) { box.set(Some(summon[ReactionContext])) }
      |""".stripMargin)
  }

  test("a core reactor cannot keep its context in a field") {
    rejects("""
      |class K extends Reactor:
      |  val in = input[Int]
      |  var kept: Option[ReactionContext^] = None
      |  reaction(in) { kept = Some(summon[ReactionContext]) }
      |""".stripMargin)
  }

  test("a core reactor cannot keep a closure over its context") {
    rejects("""
      |class K extends Reactor:
      |  val in = input[Int]
      |  val out = output[Int]
      |  val later = state[Option[() -> Unit]](None)
      |  reaction(in).effects(out) { later.set(Some(() => out.set(1))) }
      |""".stripMargin)
  }

  test("a deadline handler cannot leak its context either") {
    rejects("""
      |class K extends Reactor:
      |  val in = input[Int]
      |  val box = state[Option[ReactionContext]](None)
      |  reaction(in)(()).deadline(1.ms)(box.set(Some(summon[ReactionContext])))
      |""".stripMargin)
  }
