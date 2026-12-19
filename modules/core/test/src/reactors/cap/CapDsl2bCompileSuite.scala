package reactors.cap

import reactors.Compile.errors

/** Phase 2b at compile time: split views, `par`, mutations, the frozen program. Each rejected
  * misuse asserts the error text. One misuse per snippet: the compiler reports separation errors
  * only when capture checking found none.
  */
class CapDsl2bCompileSuite extends munit.FunSuite:
  override val munitTimeout = scala.concurrent.duration.Duration(10, "min")

  private def sep(body: String): String =
    s"""import language.experimental.captureChecking
       |import language.experimental.separationChecking
       |import reactors.{Duration, ms}
       |import reactors.cap.*
       |
       |$body
       |""".stripMargin

  private def accepts(src: String)(using munit.Location): Unit =
    assertEquals(errors(src), Vector.empty)

  private def rejects(src: String, fragments: String*)(using munit.Location): Unit =
    val es = errors(src)
    assert(es.nonEmpty, "compiles, but should not")
    fragments.foreach(f =>
      assert(es.exists(_.contains(f)), s"no error contains '$f':\n${es.mkString("\n")}")
    )

  private val r = """
    |final class W(val i: Int) extends Reactor:
    |  val in = input[Int]
    |  val out = output[Int]
    |  reaction(in).effects(out)(out.set(in.get))
    |
    |final class R extends Reactor:
    |  val t = timer(Duration.Zero, 1.ms)
    |  val x = output[Int]
    |  val n = state(0)
    |  val k = state(0)
    |  val m = multiOutput[Int](2)
    |""".stripMargin

  test("split views, par, bank views and mutations compile") {
    accepts(sep(r + """
      |  val s = multiOutput[Int](2).split2()
      |  par(
      |    reaction(t).effects(s.c0).writes(n) { n.modify(_ + 1); s.c0.set(n.get) },
      |    reaction(t).effects(s.c1).writes(k) { k.modify(_ + 1); s.c1.set(k.get) }
      |  )
      |  par(reaction(t).reads(n)(()), reaction(t).reads(n)(()))
      |  val ws = bank(2)(i => W(i))
      |  val ins = ws.inputs[W](_.in).split2()
      |  val outs = ws.outputs[W](_.out)
      |  reaction(t).effects(ins.c0, ins.c1) { ins.c0.set(1); ins.c1.set(2) }
      |  reaction(outs).effects(x)(x.set(outs.values.flatten.sum))
      |  val w0: W^ = child(W(0))
      |  mutation(startup).changes(w0.out) {
      |    val w = Mut.create("w", W(1))
      |    Mut.connect(w0.out, w.in)
      |    Mut.delete(w)
      |  }
      |
      |def build(): Program = Program.of(R())
      |""".stripMargin))
  }

  test("par: two reactions that write one port are rejected") {
    rejects(
      sep(r + """
      |  par(reaction(t).effects(x)(x.set(1)), reaction(t).effects(x)(x.set(2)))
      |""".stripMargin),
      "Separation failure",
      "The two sets overlap at               : {R.this.x}"
    )
  }

  test("par: a write and a read of one state are rejected") {
    rejects(
      sep(r + """
      |  par(reaction(t).writes(n)(n.set(1)), reaction(t).reads(n)(()))
      |""".stripMargin),
      "Footprint set of second argument      : {R.this.t.rd, R.this.n.rd}",
      "The two sets overlap at               : {R.this.n}"
    )
  }

  test("par: a split channel and the whole multiport are rejected") {
    rejects(
      sep(r + """
      |  val s = multiOutput[Int](2).split2()
      |  par(reaction(t).effects(s.c0)(s.c0.set(1)), reaction(t).effects(s.all)(s.all.set(0, 2)))
      |""".stripMargin),
      "The two sets overlap at               : {R.this.s.c0}"
    )
  }

  test("a split multiport is consumed: using it afterwards is rejected") {
    rejects(
      sep(r + """
      |  val s = m.split2()
      |  reaction(t).effects(m)(m.set(0, 1))
      |""".stripMargin),
      "which was passed as a consume parameter to method split2",
      "is no longer available"
    )
  }

  test("a multiport is split once") {
    rejects(
      sep(r + """
      |  val s = m.split2()
      |  val u = m.split2()
      |""".stripMargin),
      "Illegal access to (R.this.m : reactors.cap.MultiOutput[Int]^), which was passed as a consume parameter to method split2"
    )
  }

  test("a deleted reactor cannot be used") {
    rejects(
      sep(r + """
      |  val w0: W^ = child(W(0))
      |  mutation(startup).changes(w0.out) {
      |    val w = Mut.create("w", W(1))
      |    Mut.delete(w)
      |    Mut.connect(w0.out, w.in)
      |  }
      |""".stripMargin),
      "Illegal access to w.in.rd, which was passed as a consume parameter to method delete"
    )
  }

  test("Mut.create outside a mutation is rejected") {
    rejects(
      sep(r + """
      |  reaction(t) { val w = Mut.create("w", W(1)) }
      |""".stripMargin),
      "this needs a mutation context: call it inside a `mutation` body"
    )
  }

  test("a mutation changes only what it declares") {
    rejects(
      sep(r + """
      |  val w0: W^ = child(W(0))
      |  mutation(startup) {
      |    val w = Mut.create("w", W(1))
      |    Mut.connect(w0.out, w.in)
      |  }
      |""".stripMargin),
      "Reference `R.this.w0.out.rd` is not included in the allowed capture set {R.this.startup.rd}"
    )
  }

  test("a reactor is frozen into one program: a second Program.of is rejected") {
    rejects(
      sep(r + """
      |def build(): Unit =
      |  val main = R()
      |  val p = Program.of(main)
      |  val q = Program.of(main)
      |""".stripMargin),
      "Illegal access to (main : R^), which was passed as a consume parameter to method of"
    )
  }

  test("a frozen reactor cannot be changed") {
    rejects(
      sep(r + """
      |def build(): Unit =
      |  val main = R()
      |  val p = Program.of(main)
      |  main.x
      |""".stripMargin),
      "Illegal access to (main.x : reactors.cap.Output[Int]^), which was passed as a consume parameter to method of"
    )
  }

  test("a bank view selects a port") {
    rejects(
      sep(r + """
      |  val ws = bank(2)(i => W(i))
      |  val v = ws.inputs[W](_.i)
      |""".stripMargin),
      "i is not an input port"
    )
  }

  test("a channel (m(i)) of an effect is written; of a trigger it is read") {
    accepts(sep(r + """
      |  val mi = multiInput[Int](2)
      |  reaction(t).effects(m) { m.set(0, 1); m.set(1, m(0).getOption.getOrElse(2)) }
      |  reaction(mi).effects(x) { if mi(0).isPresent then x.set(mi(0).get) }
      |  val ws = bank(2)(i => W(i))
      |  val ins = ws.inputs[W](_.in)
      |  reaction(t).effects(ins)(ins.set(1, 3))
      |  val outs = ws.outputs[W](_.out)
      |  reaction(outs).effects(x)(x.set(outs(0).get + outs.member(1)(0).get))
      |
      |def build(): Program = Program.of(R())
      |""".stripMargin))
  }

  test("a channel view (m(i)) is read-only, also of an effect") {
    rejects(
      sep(r + """
      |  reaction(t).effects(m)(m(0).set(1))
      |""".stripMargin),
      "Cannot call update method set of reactors.cap.Port[Int]^{R.this.m.rd}"
    )
  }

  test("writing a channel of a trigger multiport is rejected") {
    rejects(
      sep(r + """
      |  reaction(m).effects(x)(m.set(0, 1))
      |""".stripMargin),
      "Reference `R.this.m` is not included in the allowed capture set {R.this.m.rd, R.this.x}"
    )
  }

  test("a static reaction needs a capture-checked file; a dynamic one does not") {
    val plain = """import reactors.{Duration, ms}
      |import reactors.cap.*
      |final class R extends Reactor:
      |  val t = timer(Duration.Zero, 1.ms)
      |  val x = output[Int]
      |""".stripMargin
    rejects(
      plain + "  reaction(t).effects(x)(x.set(1))\n",
      "a reaction of the capability DSL needs capture checking"
    )
    accepts(plain + "  dynamicReaction(Vector(t)).effects(Vector(x))(x.set(1))\n")
  }
