package reactors.capports

import reactors.Compile.errors

/** What the capability-style DSL accepts and rejects at compile time. */
class CapCompileSuite extends munit.FunSuite:
  override val munitTimeout = scala.concurrent.duration.Duration(5, "min")

  private def cc(body: String): String =
    s"""import language.experimental.captureChecking
       |import reactors.{Duration, ms}
       |import reactors.capports.*
       |
       |$body
       |""".stripMargin

  private def safe(body: String): String =
    s"""import language.experimental.safe
       |import reactors.{Duration, ms}
       |import reactors.capports.*
       |
       |$body
       |""".stripMargin

  private def accepts(src: String)(using munit.Location): Unit =
    assertEquals(errors(src), Vector.empty)

  private def rejects(src: String, fragments: String*)(using munit.Location): Unit =
    val es = errors(src)
    fragments.foreach(f =>
      assert(es.exists(_.contains(f)), s"no error contains '$f':\n${es.mkString("\n")}")
    )

  private val doubler = """
    |final class R extends CapReactor:
    |  val a: Port[Int]^ = input[Int]
    |  val b: Port[Int]^ = input[Int]
    |  val x: Port[Int]^ = output[Int]
    |  val y: Port[Int]^ = output[Int]
    |  val n: State[Int]^{local} = state(0)
    |""".stripMargin

  test("declared reads, writes, sources and state compile") {
    accepts(cc(doubler + """
      |  reaction(a).uses(b).effects(x) {
      |    n.set(n.get + 1)
      |    x.set(a.get + b.get + n.get)
      |  }
      |  reaction(a, b).effects(x, y) { x.set(1); y.set(2) }
      |""".stripMargin))
  }

  test("the examples compile in safe mode") {
    accepts(safe(doubler + """
      |  reaction(a).uses(b).effects(x)(x.set(a.get + b.get + n.get))
      |final class Top extends CapReactor:
      |  val r: R^ = child(R())
      |  val go: Port[Int]^ = input[Int]
      |  reaction(go).effects(r.a)(r.a.set(go.get))
      |""".stripMargin))
  }

  test("an undeclared write is rejected and names the port and the declared set") {
    rejects(
      cc(doubler + "  reaction(a).effects(x)(y.set(a.get))\n"),
      "Reference `R.this.y` is not included in the allowed capture set {R.this.a.rd, R.this.local, R.this.x}"
    )
  }

  test("an undeclared read is rejected") {
    rejects(
      cc(doubler + "  reaction(a).effects(x)(x.set(b.get))\n"),
      "Reference `R.this.b.rd` is not included in the allowed capture set {R.this.a.rd, R.this.local, R.this.x}"
    )
  }

  test("a trigger is read-only: writing it is rejected") {
    rejects(
      cc(doubler + "  reaction(x).effects(y)(x.set(1))\n"),
      "Reference `R.this.x` is not included in the allowed capture set {R.this.x.rd, R.this.local, R.this.y}"
    )
  }

  test("a child's output is read-only in the parent unless declared") {
    rejects(
      cc(doubler + """
        |final class Top extends CapReactor:
        |  val r: R^ = child(R())
        |  reaction(r.x)(r.x.set(1))
        |""".stripMargin),
      "Reference `Top.this.r.x` is not included in the allowed capture set {Top.this.r.x.rd, Top.this.local}"
    )
  }

  test("another reactor's state is rejected") {
    rejects(
      cc(doubler + """
        |final class Top extends CapReactor:
        |  val r: R^ = child(R())
        |  val go: Port[Int]^ = input[Int]
        |  reaction(go)(r.n.set(1))
        |""".stripMargin),
      "is not included in the allowed capture set {Top.this.go.rd, Top.this.local}"
    )
  }

  test("a port cannot be used outside a reaction (no Ctx)") {
    rejects(
      cc(doubler + "  x.set(1)\n"),
      "No given instance of type reactors.capports.Ctx"
    )
  }

  test("a method of the reactor called in a body captures `this`: rejected") {
    rejects(
      cc(doubler + """
        |  def twice(v: Int): Int = v * 2
        |  reaction(a).effects(x)(x.set(twice(a.get)))
        |""".stripMargin),
      "Reference `R.this.rd` is not included in the allowed capture set"
    )
  }

  test("a helper in an object is fine") {
    accepts(cc(doubler + """
      |  reaction(a).effects(x)(x.set(R.twice(a.get)))
      |object R:
      |  def twice(v: Int): Int = v * 2
      |""".stripMargin))
  }

  // Other files need the explicit type (`Port[Int]^`): "value out needs an explicit type because the
  // inferred type does not conform to the type that is externally visible" (see Examples.scala).
  test("inside one file, fields may have inferred types") {
    accepts(cc("""
      |final class R extends CapReactor:
      |  val a = input[Int]
      |  val x = output[Int]
      |  reaction(a).effects(x)(x.set(a.get))
      |""".stripMargin))
  }
