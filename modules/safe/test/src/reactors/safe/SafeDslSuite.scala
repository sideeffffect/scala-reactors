package reactors.safe

import Compile.{errors, safe}

/** What the safe DSL accepts and rejects at compile time. */
class SafeDslSuite extends munit.FunSuite:
  override val munitTimeout = scala.concurrent.duration.Duration(5, "min")

  private def accepts(src: String)(using munit.Location): Unit =
    assertEquals(errors(src), Vector.empty)

  private def rejects(src: String, fragment: String)(using munit.Location): Unit =
    val es = errors(src)
    assert(es.exists(_.contains(fragment)), s"no error contains '$fragment':\n${es.mkString("\n")}")

  test("a reactor with state and a declared effect compiles in safe mode") {
    accepts(safe("""
      |class Doubler extends SafeReactor:
      |  val in = input[Int]
      |  val out = output[Int]
      |  val count = state(0)
      |  reaction(in).effects(out) {
      |    count.update(_ + 1)
      |    out.set(in.get * 2)
      |  }
      |""".stripMargin))
  }

  test("modes, actions, children, connections and deadlines compile in safe mode") {
    accepts(safe("""
      |import reactors.safe.time.*
      |class Blinker extends SafeReactor:
      |  val t = timer(Zero, 1.ms)
      |  val next = logicalAction[Int]()
      |  val out = output[Int]
      |  val on = initialMode
      |  val off = mode
      |  inMode(on) {
      |    reaction(t).effects(next, off.reset) {
      |      next.schedule(1)
      |      off.reset.switch()
      |    }
      |  }
      |  inMode(off) {
      |    reaction(t).effects(on.history) { on.history.switch() }
      |  }
      |  reaction(next).effects(out) { out.set(next.get + elapsed.toNanos.toInt) }
      |    .deadline(5.ms) { requestStop() }
      |class Top extends SafeReactor:
      |  val a = child(Blinker())
      |  val b = child(Sink())
      |  connect(a.out, b.in)
      |class Sink extends SafeReactor:
      |  val in = input[Int]
      |  val total = state(0L)
      |  reaction(in, startup) { if in.isPresent then total.update(_ + in.get) }
      |""".stripMargin))
  }

  test("a physical reaction reads physical time") {
    accepts(safe("""
      |class Sensor extends SafeReactor:
      |  val a = physicalAction[Int]()
      |  val out = output[Long]
      |  physicalReaction(a).effects(out) { out.set(physicalNow - physicalTime) }
      |""".stripMargin))
  }

  test("a logical reaction cannot read physical time") {
    rejects(
      safe("""
        |class Clocked extends SafeReactor:
        |  val t = timer()
        |  val out = output[Long]
        |  reaction(t).effects(out) { out.set(physicalNow) }
        |""".stripMargin),
      "PhysicalCtx"
    )
  }

  test("a write to a port that is not a declared effect does not compile") {
    rejects(
      safe("""
        |class Undeclared extends SafeReactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  reaction(in) { out.set(1) }
        |""".stripMargin),
      "No given instance of type reactors.safe.Handle"
    )
  }

  test("a var in a safe reactor does not compile") {
    rejects(
      safe("""
        |class Counter extends SafeReactor:
        |  val in = input[Int]
        |  var n = 0
        |  reaction(in) { n += 1 }
        |""".stripMargin),
      "Mutable variable n"
    )
  }

  test("I/O in a reaction body does not compile") {
    rejects(
      safe("""
        |class Printer extends SafeReactor:
        |  val in = input[Int]
        |  reaction(in) { println(in.get) }
        |""".stripMargin),
      "println"
    )
  }

  test("the context cannot be kept in a state") {
    rejects(
      safe("""
        |class LeakCtx extends SafeReactor:
        |  val in = input[Int]
        |  val box = state[Option[Ctx]](None)
        |  reaction(in) { box.set(Some(summon[Ctx])) }
        |""".stripMargin),
      "Ctx"
    )
  }

  test("an effect handle cannot be kept in a state") {
    rejects(
      safe("""
        |class LeakHandle extends SafeReactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  val box: State[Option[Handle[Output[Int]]]] = state(None)
        |  reaction(in).effects(out) { box.set(Some(summon[Handle[out.type]])) }
        |""".stripMargin),
      "cannot flow"
    )
  }

  for (label, tpe) <- Seq("pure" -> "Option[Ctx]", "capturing" -> "Option[Ctx^]") do
    test(s"the context cannot be kept in a state of explicit $label type") {
      rejects(
        safe(s"""
          |class LeakCtx extends SafeReactor:
          |  val in = input[Int]
          |  val box: State[$tpe] = state(None)
          |  reaction(in) { box.set(Some(summon[Ctx])) }
          |""".stripMargin),
        "cannot flow"
      )
    }

  test("a closure over the context cannot be kept in a state") {
    rejects(
      safe("""
        |class LeakClosure extends SafeReactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  val later: State[Option[() -> Unit]] = state(None)
        |  reaction(in).effects(out) { later.set(Some(() => out.set(1))) }
        |""".stripMargin),
      "cannot flow"
    )
  }

  test("scala.util.Random in a reaction body does not compile") {
    rejects(
      safe("""
        |class Dice extends SafeReactor:
        |  val t = timer()
        |  val out = output[Int]
        |  reaction(t).effects(out) { out.set(scala.util.Random.nextInt(6)) }
        |""".stripMargin),
      "nondeterministic reaction body"
    )
  }

  test("java.time.Instant.now in a reaction body does not compile") {
    rejects(
      safe("""
        |class Clock extends SafeReactor:
        |  val t = timer()
        |  val out = output[Long]
        |  reaction(t).effects(out) { out.set(java.time.Instant.now().toEpochMilli) }
        |""".stripMargin),
      "nondeterministic reaction body"
    )
  }

  test("a mutable object cannot be shared by two safe reactors") {
    rejects(
      safe("""
        |class Cnt extends caps.Mutable:
        |  var n = 0
        |  update def inc(): Unit = n += 1
        |class Holder(c: Cnt^) extends SafeReactor:
        |  val t = timer()
        |  reaction(t) { c.inc() }
        |""".stripMargin),
      "Holder"
    )
  }

  test("a plain reactor cannot be used from safe code") {
    rejects(
      safe("""
        |class Plain extends reactors.Reactor
        |""".stripMargin),
      "safe"
    )
  }
