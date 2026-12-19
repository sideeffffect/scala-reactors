package reactors.cap

import reactors.Compile.errors

/** What the capability DSL accepts and rejects at compile time. Each rejected misuse asserts the
  * error text.
  */
class CapDslCompileSuite extends munit.FunSuite:
  override val munitTimeout = scala.concurrent.duration.Duration(10, "min")

  private def cc(body: String): String =
    s"""import language.experimental.captureChecking
       |import reactors.{Duration, ms}
       |import reactors.cap.*
       |
       |$body
       |""".stripMargin

  private def safe(body: String): String =
    s"""import language.experimental.safe
       |import reactors.{Duration, ms}
       |import reactors.cap.*
       |
       |$body
       |""".stripMargin

  private def exc(body: String): String =
    cc("import language.experimental.saferExceptions\n" + body)

  private def sep(body: String): String =
    safe("import language.experimental.separationChecking\n" + body)

  private def accepts(src: String)(using munit.Location): Unit =
    assertEquals(errors(src), Vector.empty)

  private def rejects(src: String, fragments: String*)(using munit.Location): Unit =
    val es = errors(src)
    assert(es.nonEmpty, "compiles, but should not")
    fragments.foreach(f =>
      assert(es.exists(_.contains(f)), s"no error contains '$f':\n${es.mkString("\n")}")
    )

  private val r = """
    |final class R extends Reactor:
    |  val a = input[Int]
    |  val b = input[Int]
    |  val x = output[Int]
    |  val y = output[Int]
    |  val n = state(0)
    |  val act = logicalAction[Int]()
    |  val m = mode
    |""".stripMargin

  private val child = """
    |final class Top extends Reactor:
    |  val r: R^ = child(R())
    |  val go = input[Int]
    |""".stripMargin

  test("declared triggers, sources, effects and state compile, also in safe mode") {
    val body = r + """
      |  reaction(a).sources(b).effects(x).writes(n) {
      |    n.set(n.get + 1)
      |    x.set(a.get + b.getOption.getOrElse(0) + n.get)
      |  }
      |  reaction(a, b).effects(x, y).reads(n) { x.set(n.get); y.set(2) }
      |  reaction(act).effects(m.reset) { m.reset.set() }
      |  reaction(startup).effects(act) { act.schedule(1, 2.ms) }
      |""".stripMargin + child + """
      |  reaction(go).effects(r.a)(r.a.set(go.get))
      |  reaction(r.x)(())
      |""".stripMargin
    accepts(cc(body))
    accepts(safe(body))
  }

  test("an undeclared write is rejected and names the port and the declared set") {
    rejects(
      cc(r + "  reaction(a).effects(x)(y.set(a.get))\n"),
      "Reference `R.this.y` is not included in the allowed capture set {R.this.a.rd, R.this.x}"
    )
  }

  test("an undeclared read is rejected") {
    rejects(
      cc(r + "  reaction(a).effects(x)(x.set(b.get))\n"),
      "Reference `R.this.b.rd` is not included in the allowed capture set {R.this.a.rd, R.this.x}"
    )
  }

  test("a trigger is read-only: writing it is rejected") {
    rejects(
      cc(r + "  reaction(x).effects(y)(x.set(1))\n"),
      "Reference `R.this.x` is not included in the allowed capture set {R.this.x.rd, R.this.y}"
    )
  }

  test("a source is read-only: writing it is rejected") {
    rejects(
      cc(r + "  reaction(a).sources(x)(x.set(1))\n"),
      "Reference `R.this.x` is not included in the allowed capture set {R.this.a.rd, R.this.x.rd}"
    )
  }

  test("undeclared state is rejected") {
    rejects(
      cc(r + "  reaction(a).effects(x)(x.set(n.get))\n"),
      "Reference `R.this.n.rd` is not included in the allowed capture set {R.this.a.rd, R.this.x}"
    )
  }

  test("state declared with reads cannot be written") {
    rejects(
      cc(r + "  reaction(a).reads(n)(n.set(a.get))\n"),
      "Reference `R.this.n` is not included in the allowed capture set {R.this.a.rd, R.this.n.rd}"
    )
  }

  test("a child's output is read-only in the parent unless declared") {
    rejects(
      cc(r + child + "  reaction(r.x)(r.x.set(1))\n"),
      "Reference `Top.this.r.x` is not included in the allowed capture set {Top.this.r.x.rd}"
    )
  }

  test("another reactor's state is rejected") {
    rejects(
      cc(r + child + "  reaction(go)(r.n.set(1))\n"),
      "is not included in the allowed capture set {Top.this.go.rd}"
    )
  }

  test("another reactor's state is rejected even if declared, outside its reactor") {
    rejects(
      cc(r + child + "  reaction(go).writes(r.n)(r.n.set(1))\n"),
      "Required: reactors.cap.State[?]{type Owner = (Top.this : Top)}"
    )
  }

  test("switching mode needs the transition declared") {
    rejects(
      cc(r + "  reaction(a)(m.reset.set())\n"),
      "Reference `R.this.m.reset` is not included in the allowed capture set {R.this.a.rd}"
    )
  }

  test("scheduling needs the action declared") {
    rejects(
      cc(r + "  reaction(a)(act.schedule(1))\n"),
      "Reference `R.this.act` is not included in the allowed capture set {R.this.a.rd}"
    )
  }

  test("an element cannot be used outside a reaction (no context)") {
    rejects(cc(r + "  x.set(1)\n"), "this needs a reaction context: call it inside a reaction body")
  }

  test("the context cannot escape the body") {
    rejects(
      cc(r + """
        |  val f = state[() -> reactors.Tag](() => reactors.Tag(0, 0))
        |  reaction(a).writes(f) { val c = summon[Ctx]; f.set(() => c.tag) }
        |""".stripMargin),
      "Found:    () ->{c} reactors.Tag"
    )
  }

  test("no context escapes: effects, physical, deadline and watchdog contexts") {
    Vector(
      "  reaction(a).uses[Io] { val g: () -> Unit = () => Io.println(1); () }" -> "Found:    () ->{x$2} Unit",
      "  reaction(a).withPhysicalTime { val g: () -> Boolean = () => checkDeadline(); () }" ->
        "Found:    () ->{x$1} Boolean",
      "  reaction(a)(()).deadline(1.ms) { val g: () -> Boolean = () => checkDeadline(); () }" ->
        "Found:    () ->{contextual$1} Boolean",
      "  val w = watchdog(1.ms) { val g: () -> reactors.Tag = () => tag; () }" ->
        "Found:    () ->{contextual$1} reactors.Tag"
    ).foreach((code, msg) => rejects(cc(r + code + "\n"), msg))
  }

  test("an untracked mutable field: capture checking misses it, safe mode rejects it") {
    val src = r + """
      |  val box = scala.collection.mutable.ArrayBuffer.empty[Int]
      |  reaction(a) { box += 1 }
      |""".stripMargin
    accepts(cc(src))
    rejects(safe(src), "Cannot refer to method empty in object ArrayBuffer from safe code")
  }

  test("a method of the reactor called in a body captures `this`: rejected") {
    rejects(
      cc(r + """
        |  def twice(v: Int): Int = v * 2
        |  reaction(a).effects(x)(x.set(twice(a.get)))
        |""".stripMargin),
      "Reference `R.this.rd` is not included in the allowed capture set"
    )
  }

  test("helpers: a companion-object method and a pure function val are fine") {
    accepts(cc(r + """
      |  private val inc: Int -> Int = _ + 1
      |  reaction(a).effects(x)(x.set(inc(R.twice(a.get))))
      |object R:
      |  def twice(v: Int): Int = v * 2
      |""".stripMargin))
  }

  test("I/O needs uses[Io]") {
    rejects(
      cc(r + "  reaction(a)(Io.println(a.get))\n"),
      "I/O needs `uses[Io]` on the reaction builder"
    )
    accepts(cc(r + "  reaction(a).uses[Io](Io.println(a.get))\n"))
  }

  test("random numbers need uses[Rng]") {
    rejects(
      cc(r + "  reaction(a).effects(x)(x.set(Rng.nextInt(3)))\n"),
      "random numbers need `uses[Rng]` on the reaction builder"
    )
    accepts(
      cc(
        r + "  reaction(a).effects(x).uses[Rng].uses[Io] { x.set(Rng.nextInt(3)); Io.println(1) }\n"
      )
    )
  }

  test("only Io and Rng are effect capabilities") {
    rejects(cc(r + "  reaction(a).uses[String](())\n"), "String is not an effect capability")
  }

  test("physical time needs withPhysicalTime or physicalReaction") {
    rejects(
      cc(r + "  reaction(a)(physicalNow)\n"),
      "physical time needs `withPhysicalTime` (or `physicalReaction`) on the reaction builder"
    )
    accepts(cc(r + "  reaction(a).withPhysicalTime { val _ = physicalNow; checkDeadline() }\n"))
    accepts(cc(r + "  physicalReaction(a) { val _ = physicalNow }\n"))
  }

  test("a deadline handler uses the body's declarations and may read physical time") {
    accepts(
      cc(
        r + "  reaction(a).effects(x)(x.set(1)).deadline(1.ms) { x.set(physicalNow.toNanos.toInt) }\n"
      )
    )
    rejects(
      cc(r + "  reaction(a).effects(x)(x.set(1)).deadline(1.ms)(y.set(1))\n"),
      "Reference `R.this.y` is not included in the allowed capture set {R.this.a.rd, R.this.x}"
    )
  }

  test("a watchdog handler may schedule its actions, not write ports") {
    accepts(
      cc(r + "  val w = watchdog(1.ms).effects(act).writes(n) { n.set(1); act.schedule(2) }\n")
    )
    rejects(
      cc(r + "  val w = watchdog(1.ms).effects(act)(x.set(1))\n"),
      "Reference `R.this.x` is not included in the allowed capture set {R.this.act}"
    )
  }

  test("a watchdog handler has no deadline operations") {
    rejects(
      cc(r + "  val w = watchdog(1.ms)(checkDeadline())\n"),
      "deadline operations need `withPhysicalTime` (or `physicalReaction`); a watchdog handler has none"
    )
  }

  test("a checked exception needs throws") {
    rejects(
      exc(r + "  reaction(a)(throw java.io.IOException(\"x\"))\n"),
      "The capability to throw exception java.io.IOException is missing"
    )
    accepts(
      exc(r + "  reaction(a).throws[java.io.IOException](throw java.io.IOException(\"x\"))\n")
    )
  }

  private val arrays = """
    |final class A extends Reactor:
    |  val in = input[Array[Int]]
    |  val out = output[Array[Int]]
    |  val got = output[Int]
    |""".stripMargin

  test("a received message is read-only; take gives a copy that may change") {
    rejects(
      sep(arrays + "  reaction(in)(in.get(0) = 1)\n"),
      "is not included in the allowed capture set {A.this.in.rd}"
    )
    accepts(
      sep(arrays + "  reaction(in).effects(got) { val c = in.take; c(0) = 1; got.set(c(0)) }\n")
    )
  }

  test("a given message cannot be used afterwards") {
    rejects(
      sep(
        arrays + "  reaction(startup).effects(out) { val c = Array(1); out.give(c); c(0) = 2 }\n"
      ),
      "Separation failure: Illegal access to (c : Array[Int]^), which was passed as a consume parameter to method give"
    )
    accepts(
      sep(arrays + "  reaction(startup).effects(out) { val c = Array(1); c(0) = 2; out.give(c) }\n")
    )
  }

  test("determinism: safe mode rejects I/O, the system clock and threads in a body") {
    Vector(
      "println(1)" -> "Cannot refer to method println in object Predef from safe code",
      "val _ = System.nanoTime()" -> "Cannot refer to method nanoTime in object System from safe code",
      "Thread(() => ()).start()" -> "Cannot refer to class Thread in package java.lang from safe code"
    ).foreach((code, msg) => rejects(safe(r + s"  reaction(a) { $code }\n"), msg))
  }

  test("determinism: BodyCheck rejects what safe mode allows (Random, java.time now)") {
    Vector(
      "val _ = scala.util.Random.nextInt()",
      "val _ = java.time.Instant.now()"
    ).foreach { code =>
      rejects(safe(r + s"  reaction(a) { $code }\n"), "nondeterministic reaction body")
      rejects(safe(r + s"  val w = watchdog(1.ms) { $code }\n"), "nondeterministic reaction body")
      rejects(
        cc(r + s"  reaction(a)(()).deadline(1.ms) { $code }\n"),
        "nondeterministic reaction body"
      )
    }
  }

  test("determinism without safe mode: BodyCheck rejects direct I/O") {
    rejects(cc(r + "  reaction(a)(println(1))\n"), "external I/O in a reaction body")
  }

  test("a reactor in another compilation unit: inferred element types are usable") {
    accepts(cc("""
      |final class Top extends Reactor:
      |  val d: CapPrograms.Doubler^ = child(CapPrograms.Doubler())
      |  val go = input[Int]
      |  reaction(go).effects(d.in)(d.in.set(go.get))
      |  reaction(d.out)(())
      |""".stripMargin))
  }
