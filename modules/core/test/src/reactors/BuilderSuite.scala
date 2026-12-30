package reactors

/** The typed builder: what it records (positive) and what capture checking and safe mode reject
  * (compile-fail snippets, `Compile.scala`).
  */
class BuilderSuite extends munit.FunSuite:
  import BuilderSuite.*
  override def munitTimeout = scala.concurrent.duration.Duration(5, "min")

  test("the builder records label, mode, footprint, deadline and tardy handler"):
    val c = reaction(0)
    assertEquals(c.label, Some("count"))
    assert(c.mode.contains(r.on))
    assertEquals(c.footprint, Some(Footprint(reads = Set("hits"), writes = Set("hits"))))
    assertEquals(
      c.deadline.map(d => (d.delay, d.handler.isDefined, d.fault)),
      Some((2.ms, true, false))
    )
    assert(c.tardyHandler.isDefined)
    assertEquals(c.triggers, Vector[TriggerRef](r.in))
    assertEquals(c.effects, Vector[EffectRef](r.out, r.a))

  test("deadline hint and fault, uses, watchdog handler"):
    assertEquals(reaction(1).deadline.map(d => (d.handler, d.fault)), Some((None, false)))
    assertEquals(reaction(1).sources, Vector[SourceRef](r.in))
    assertEquals(reaction(2).deadline.map(_.fault), Some(true))
    assert(r.wd.expiryHandler.isDefined)
    assertEquals(r.wd.effects, Vector[EffectRef](r.a))

  test("the body source is kept"):
    assertEquals(
      reaction(1).body.source,
      "(s, v) => (s, Effects.when(v(in).isEmpty)(late := v.get(a)))"
    )

  test("a reactor built with the builder elaborates"):
    val asm = Assembly.of(BuilderPrograms.Everything())
    assertEquals(asm.main.reactions.size, 3)

  // Compile-fail snippets. Each compiles a small reactor in safe mode with capture checking.

  private def reactorX(members: String): String = Compile.checked(
    s"""final class X extends Stateless:
       |  val in: Input[Int] = Input[Int]
       |  val out: Output[Int] = Output[Int]
       |  val out2: Output[Int] = Output[Int]
       |$members
       |""".stripMargin
  )

  private def assertRejected(src: String, expected: String, options: Seq[String] = Seq.empty)(using
      munit.Location
  ): Unit =
    val errs = Compile.errors(src, options)
    assert(errs.nonEmpty, s"compiled, expected an error:\n$src")
    assert(errs.exists(_.contains(expected)), s"expected '$expected' in:\n${errs.mkString("\n")}")

  test("compile: the snippet base compiles"):
    val src = reactorX(
      """  override def reactions = Vector(
        |    Reaction[S].on(in).effects(out, out2)((s, v) => (s, (out := v.get(in)) ++ (out2 := 1)))
        |  )""".stripMargin
    )
    assertEquals(Compile.errors(src), Vector.empty)

  test("compile: a port that is not declared is rejected"):
    assertRejected(
      reactorX("  override def reactions = Vector(Reaction[S].on(in)((s, v) => (s, out := 1)))"),
      "Effects^{X.this.out}"
    )

  test("compile: an undeclared effect through ++ is rejected"):
    assertRejected(
      reactorX(
        "  override def reactions = Vector(Reaction[S].on(in).effects(out)((s, v) => (s, (out := 1) ++ (out2 := 2))))"
      ),
      "X.this.out2"
    )

  test("compile: a captured var is rejected"):
    assertRejected(
      reactorX(
        """  override def reactions =
          |    var n = 0
          |    Vector(Reaction[S].on(in)((s, v) => { n += 1; (s, Effects.none) }))""".stripMargin
      ),
      "->{n}"
    )

  test("compile: a call of a reactor method is rejected"):
    assertRejected(
      reactorX(
        """  def helper(): Int = 1
          |  override def reactions =
          |    Vector(Reaction[S].on(in).effects(out)((s, v) => (s, out := helper())))""".stripMargin
      ),
      "->{X.this.out, X.this}"
    )

  test("compile: println is rejected in safe mode"):
    assertRejected(
      reactorX(
        "  override def reactions = Vector(Reaction[S].on(in)((s, v) => { println(1); (s, Effects.none) }))"
      ),
      "method println"
    )

  test("compile: asInstanceOf is rejected in safe mode"):
    assertRejected(
      reactorX(
        "  override def reactions = Vector(Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in).asInstanceOf[Int])))"
      ),
      "Cannot use asInstanceOf in safe mode"
    )

  test("compile: .state[F] with F not a supertype of S is rejected"):
    assertRejected(
      Compile.checked(
        """final class Y extends Reactor:
          |  type S <: Rec { val n: Int; def withN(v: Int): S }
          |  def initial: S = Rec.of[S](n = 0)
          |  val in: Input[Int] = Input[Int]
          |  override def reactions = Vector(
          |    Reaction[S].on(in).state[Rec { val m: Int }]((f, v) => (initial, Effects.none))
          |  )""".stripMargin
      ),
      "Cannot prove"
    )

  // `saferExceptions` tracks checked exceptions only (not `RuntimeException`s).
  private def thrower(exception: String): String =
    s"""import language.experimental.captureChecking
       |import language.experimental.saferExceptions
       |import reactors.*
       |
       |final class Declared extends Exception("declared")
       |final class Other extends Exception("other")
       |
       |final class Z extends Stateless:
       |  val in: Input[Int] = Input[Int]
       |  override def reactions = Vector(
       |    Reaction[S].on(in).throws[Declared] { (s, v) =>
       |      if v.get(in) < 0 then throw $exception()
       |      (s, Effects.none)
       |    }
       |  )
       |""".stripMargin

  test("compile: a declared exception compiles, an undeclared one is rejected"):
    assertEquals(Compile.errors(thrower("Declared"), throwing), Vector.empty)
    assertRejected(thrower("Other"), "capability to throw exception Other", throwing)

object BuilderSuite:
  private val r = BuilderPrograms.Everything()
  private def reaction(i: Int): Reaction[r.S] = r.reactions(i)
  private val throwing = Seq("-experimental")
