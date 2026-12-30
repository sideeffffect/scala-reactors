package reactors

/** The typed builder: what it records. What capture checking and safe mode reject is in the
  * compile-fail scenarios of features 002, 010, 012, 013, 014, 034 and 035.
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

object BuilderSuite:
  private val r = BuilderPrograms.Everything()
  private def reaction(i: Int): Reaction[r.S] = r.reactions(i)
