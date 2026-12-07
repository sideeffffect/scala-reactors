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

  test("multiports, banks, broadcast and interleaved compile in safe mode") {
    accepts(safe("""
      |class Gen(i: Int) extends SafeReactor:
      |  val out = output[Int]
      |  val k = param(i)
      |  reaction(startup).effects(out) { out.set(k) }
      |class Sum extends SafeReactor:
      |  val in = multiInput[Int](3)
      |  val total = output[Int]
      |  reaction(in).effects(total) {
      |    total.set(in.values.flatten.sum + in.presentChannels.size)
      |  }
      |class Fan extends SafeReactor:
      |  val in = input[Int]
      |  val outs = multiOutput[Int](2)
      |  reaction(in).effects(outs) { for i <- 0 until outs.width do outs.set(i, in.get) }
      |class Top extends SafeReactor:
      |  val gens = bank(3)(i => Gen(i))
      |  val sum = child(Sum())
      |  val more = bank(2)(_ => Sum())
      |  connect(gens.ports(_.out), sum.in)
      |  broadcast(sum.total, more.ports(_.in).interleaved)
      |  reaction(gens.ports(_.out)) { val _ = gens.ports(_.out).values }
      |""".stripMargin))
  }

  test("watchdogs and supervisors compile in safe mode") {
    accepts(safe("""
      |import reactors.safe.time.*
      |import reactors.safe.supervision.*
      |class Worker extends SafeReactor:
      |  val in = input[Int]
      |  val alarm = logicalAction[Int]()
      |  val dog = watchdog(10.ms).effects(alarm) { alarm.schedule(1) }
      |  reaction(in).effects(dog) { dog.start() }
      |  reaction(alarm, dog).effects(dog) { if dog.isPresent then dog.stop() }
      |class Boss extends SafeReactor:
      |  val w = child(Worker())
      |  val s = supervise(oneForOne.on(Crashed, Restart).restartAfter(1.ms), w)
      |  val crashes = state(0)
      |  reaction(s.faults) { crashes.update(_ + s.faults.get.count(_.kind == Crashed)) }
      |""".stripMargin))
  }

  test("mutations, enclaves, physical connections, tardy handlers and policies compile") {
    accepts(safe("""
      |import reactors.safe.time.*
      |import reactors.safe.mutations
      |class Worker extends SafeReactor:
      |  val in = input[Int]
      |  val out = output[Int]
      |  reaction(in).effects(out) { out.set(in.get + 1) }.tardy { () }
      |class Collector extends SafeReactor:
      |  val in = input[Int]
      |  reaction(in).withPhysicalTime { if checkDeadline(false) then sleep(1.ms) }
      |    .deadlineHint(3.ms)
      |class Pool extends SafeReactor:
      |  val spawn = logicalAction[Int](1.ms, Some(2.ms), policy.Drop)
      |  val e = enclave(Worker(), 5.ms)
      |  val col = child(Collector())
      |  connectPhysical(e.out, col.in)
      |  reaction(startup).effects(spawn) { spawn.schedule(0) }
      |  mutation(spawn) {
      |    for
      |      w <- mutations.create(s"w${spawn.get}", Worker())
      |      _ <- mutations.connect(w.out, col.in)
      |    yield ()
      |  }
      |""".stripMargin))
  }

  test("a read through uses compiles") {
    accepts(safe("""
      |class Reader extends SafeReactor:
      |  val a = input[Int]
      |  val b = input[Int]
      |  val out = output[Int]
      |  reaction(a).uses(b).effects(out) { out.set(a.get + b.getOption.getOrElse(0) + out.getOption.getOrElse(0)) }
      |""".stripMargin))
  }

  test("a read of a port that the reaction does not declare does not compile") {
    rejects(
      safe("""
        |class Reader extends SafeReactor:
        |  val a = input[Int]
        |  val b = input[Int]
        |  val out = output[Int]
        |  reaction(a).effects(out) { out.set(a.get + b.get) }
        |""".stripMargin),
      "undeclared read: the reaction reads b"
    )
  }

  test("a read of a port of a child that the reaction does not declare does not compile") {
    rejects(
      safe("""
        |class Inner extends SafeReactor:
        |  val out = output[Int]
        |class Outer extends SafeReactor:
        |  val c = child(Inner())
        |  val t = timer()
        |  reaction(t) { val _ = c.out.isPresent }
        |""".stripMargin),
      "undeclared read: the reaction reads c.out"
    )
  }

  test("a read of an action that is only an effect does not compile") {
    rejects(
      safe("""
        |class Looper extends SafeReactor:
        |  val a = logicalAction[Int]()
        |  val t = timer()
        |  reaction(t).effects(a) { a.schedule(a.getOption.getOrElse(0)) }
        |""".stripMargin),
      "undeclared read: the reaction reads a"
    )
  }

  test("a watchdog handler cannot read a port") {
    rejects(
      safe("""
        |import reactors.safe.time.*
        |class Dog extends SafeReactor:
        |  val in = input[Int]
        |  val n = state(0)
        |  val w = watchdog(1.ms) { n.set(in.get) }
        |""".stripMargin),
      "undeclared read: the reaction reads in"
    )
  }

  test("the state of another reactor cannot be used") {
    rejects(
      safe("""
        |class Inner extends SafeReactor:
        |  val count = state(0)
        |class Outer extends SafeReactor:
        |  val c = child(Inner())
        |  val t = timer()
        |  reaction(t) { c.count.update(_ + 1) }
        |""".stripMargin),
      "state of another reactor"
    )
  }

  test("a write to a multiport that is not a declared effect does not compile") {
    rejects(
      safe("""
        |class Fan extends SafeReactor:
        |  val in = input[Int]
        |  val outs = multiOutput[Int](2)
        |  reaction(in) { outs.set(0, in.get) }
        |""".stripMargin),
      "No given instance of type reactors.safe.Handle"
    )
  }

  test("a watchdog cannot be started without declaring it") {
    rejects(
      safe("""
        |import reactors.safe.time.*
        |class Dog extends SafeReactor:
        |  val in = input[Int]
        |  val w = watchdog(1.ms) { () }
        |  reaction(in) { w.start() }
        |""".stripMargin),
      "No given instance of type reactors.safe.Handle"
    )
  }

  test("sleep needs physical time") {
    rejects(
      safe("""
        |import reactors.safe.time.*
        |class Sleeper extends SafeReactor:
        |  val t = timer()
        |  reaction(t) { sleep(1.ms) }
        |""".stripMargin),
      "PhysicalCtx"
    )
  }

  test("the source text of a safe body is kept for LF export") {
    import time.*
    class Doubler extends SafeReactor:
      val in = input[Int]
      val out = output[Int]
      val r = reaction(in).effects(out) { out.set(in.get * 2) }
      val d = reaction(in) { () }.deadline(1.ms) { requestStop() }
    val d = Doubler()
    assertEquals(d.r.core.body.source, "out.set(in.get * 2)")
    assertEquals(d.d.core.deadline.flatMap(_.handler).map(_.source), Some("requestStop()"))
  }
