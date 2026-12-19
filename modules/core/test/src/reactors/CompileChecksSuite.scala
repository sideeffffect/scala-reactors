package reactors

import Compile.errors

/** What the core DSL accepts and rejects at compile time, in safe mode (as LF generates code) and
  * with capture checking only. See `docs/features/033-safe-dsl.md`.
  */
class CompileChecksSuite extends munit.FunSuite:
  override val munitTimeout = scala.concurrent.duration.Duration(5, "min")

  private def safe(body: String): String =
    s"""import language.experimental.safe
       |import reactors.*
       |
       |$body
       |""".stripMargin

  private def accepts(src: String)(using munit.Location): Unit =
    assertEquals(errors(src), Vector.empty)

  private def rejects(src: String, fragment: String)(using munit.Location): Unit =
    val es = errors(src)
    assert(es.exists(_.contains(fragment)), s"no error contains '$fragment':\n${es.mkString("\n")}")

  test("a reactor with state and a declared effect compiles in safe mode") {
    accepts(safe("""
      |class Doubler extends Reactor:
      |  val in = input[Int]
      |  val out = output[Int]
      |  val count = state(0)
      |  reaction(in).effects(out) {
      |    count.update(_ + 1)
      |    out.set(in.get * 2)
      |  }
      |  reaction(in).pure(v => count := v(count) + 1)
      |""".stripMargin))
  }

  test("modes, actions, children, connections and deadlines compile in safe mode") {
    accepts(safe("""
      |class Blinker extends Reactor:
      |  val t = timer(Duration.Zero, 1.ms)
      |  val next = logicalAction[Int]()
      |  val out = output[Int]
      |  val on = initialMode
      |  val off = mode
      |  inMode(on) {
      |    reaction(t).effects(next, off.reset) {
      |      next.schedule(1)
      |      setMode(off)
      |    }
      |  }
      |  inMode(off) {
      |    reaction(t).effects(on.history) { setMode(on) }
      |  }
      |  reaction(next).effects(out) { out.set(next.get + elapsed.toNanos.toInt) }
      |    .deadline(5.ms) { requestStop() }
      |class Sink extends Reactor:
      |  val in = input[Int]
      |  val total = state(0L)
      |  reaction(in, startup) { if in.isPresent then total.update(_ + in.get) }
      |class Top extends Reactor:
      |  val a = child(Blinker())
      |  val b = child(Sink())
      |  connect(a.out, b.in)
      |""".stripMargin))
  }

  test("multiports, banks, broadcast and interleaved compile in safe mode") {
    accepts(safe("""
      |class Gen(i: Int) extends Reactor:
      |  val out = output[Int]
      |  reaction(startup).effects(out) { out.set(i) }
      |class Sum extends Reactor:
      |  val in = multiInput[Int](3)
      |  val total = output[Int]
      |  reaction(in).effects(total) {
      |    total.set(in.values.flatten.sum + in.presentChannels.size)
      |  }
      |class Fan extends Reactor:
      |  val in = input[Int]
      |  val outs = multiOutput[Int](2)
      |  reaction(in).effects(outs) { for i <- 0 until outs.width do outs(i).set(in.get) }
      |class Top extends Reactor:
      |  val gens = bank(3)(i => Gen(i))
      |  val sum = child(Sum())
      |  val more = bank(2)(_ => Sum())
      |  connect(gens.ports(_.out), sum.in)
      |  broadcast(sum.total, interleaved(more.ports(_.in)))
      |  reaction(gens.ports(_.out)) { val _ = gens.ports(_.out).values }
      |""".stripMargin))
  }

  test("watchdogs, supervisors, enclaves, mutations and physical reactions compile") {
    accepts(safe("""
      |class Worker extends Reactor:
      |  val in = input[Int]
      |  val slow = input[Duration]
      |  val out = output[Int]
      |  val alarm = logicalAction[Int]()
      |  val dog = watchdog(10.ms, alarm) { alarm.schedule(1) }
      |  reaction(in).effects(dog, out) {
      |    dog.start()
      |    out.set(in.get + 1)
      |  }.tardy { () }
      |  reaction(alarm, dog).effects(dog) { if dog.isPresent then dog.stop() }
      |class Sensor extends Reactor:
      |  val a = physicalAction[Int]()
      |  val lag = output[Duration]
      |  physicalReaction(a).effects(lag) { lag.set(physicalNow - physicalTime) }
      |  reaction(a).withPhysicalTime { if checkDeadline(false) then sleep(1.ms) }
      |class Pool extends Reactor:
      |  val spawn = logicalAction[Int]()
      |  val w = enclave(Worker(), 5.ms)
      |  val s = supervise(Strategy.oneForOne.on(FaultKind.Crashed, Directive.Restart), w)
      |  val sensor = child(Sensor())
      |  connectPhysical(sensor.lag, w.slow)
      |  reaction(startup).effects(spawn) { spawn.schedule(0) }
      |  reaction(s.faults) { val _ = s.faults.get.size }
      |  mutation(spawn) {
      |    val x = Mutation.create(s"w${spawn.get}", Worker())
      |    Mutation.connect(x.out, w.in)
      |  }
      |""".stripMargin))
  }

  test("a read through uses compiles") {
    accepts(safe("""
      |class Reader extends Reactor:
      |  val a = input[Int]
      |  val b = input[Int]
      |  val out = output[Int]
      |  reaction(a).uses(b).effects(out) {
      |    out.set(a.get + b.getOption.getOrElse(0) + out.getOption.getOrElse(0))
      |  }
      |""".stripMargin))
  }

  test("a write to a port that is not a declared effect does not compile") {
    rejects(
      safe("""
        |class Undeclared extends Reactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  reaction(in) { out.set(1) }
        |""".stripMargin),
      "No given instance of type reactors.Ctx"
    )
  }

  test("a write to a multiport that is not a declared effect does not compile") {
    rejects(
      safe("""
        |class Fan extends Reactor:
        |  val in = input[Int]
        |  val outs = multiOutput[Int](2)
        |  reaction(in) { outs(0).set(in.get) }
        |""".stripMargin),
      "No given instance of type reactors.Ctx"
    )
  }

  test("a write to a port of another bank member's group does not compile") {
    rejects(
      safe("""
        |class Node extends Reactor:
        |  val in = input[Int]
        |class Top extends Reactor:
        |  val xs = bank(2)(_ => Node())
        |  val ys = bank(2)(_ => Node())
        |  reaction(startup).effects(xs.ports(_.in)) { ys(0).in.set(1) }
        |""".stripMargin),
      "No given instance of type reactors.Ctx"
    )
  }

  test("a watchdog cannot be started without declaring it") {
    rejects(
      safe("""
        |class Dog extends Reactor:
        |  val in = input[Int]
        |  val w = watchdog(1.ms) { () }
        |  reaction(in) { w.start() }
        |""".stripMargin),
      "No given instance of type reactors.Ctx"
    )
  }

  test("a var in a reactor does not compile in safe mode") {
    rejects(
      safe("""
        |class Counter extends Reactor:
        |  val in = input[Int]
        |  var n = 0
        |  reaction(in) { n += 1 }
        |""".stripMargin),
      "Mutable variable n"
    )
  }

  test("a mutable object cannot be shared by two reactors") {
    rejects(
      safe("""
        |class Cnt extends caps.Mutable:
        |  var n = 0
        |  update def inc(): Unit = n += 1
        |class Holder(c: Cnt^) extends Reactor:
        |  val t = timer()
        |  reaction(t) { c.inc() }
        |""".stripMargin),
      "Holder"
    )
  }

  test("I/O in a reaction body does not compile in safe mode") {
    rejects(
      safe("""
        |class Printer extends Reactor:
        |  val in = input[Int]
        |  reaction(in) { println(in.get) }
        |""".stripMargin),
      "from safe code"
    )
  }

  for (label, tpe) <- Seq("pure" -> "Option[Ctx[Nothing]]", "capturing" -> "Option[Ctx[Nothing]^]")
  do
    test(s"the context cannot be kept in a state of $label type") {
      rejects(
        safe(s"""
          |class LeakCtx extends Reactor:
          |  val in = input[Int]
          |  val box = state[$tpe](None)
          |  def grab(using c: Ctx[Nothing]): Ctx[Nothing]^{c} = c
          |  reaction(in) { box.set(Some(grab)) }
          |""".stripMargin),
        "cannot flow"
      )
    }

  test("a closure over the context cannot be kept in a state") {
    rejects(
      safe("""
        |class LeakClosure extends Reactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  val later = state[Option[() -> Unit]](None)
        |  reaction(in).effects(out) { later.set(Some(() => out.set(1))) }
        |""".stripMargin),
      "cannot flow"
    )
  }

  test("a deadline handler cannot keep its context either") {
    rejects(
      safe("""
        |class K extends Reactor:
        |  val in = input[Int]
        |  val box = state[Option[Ctx[Nothing]]](None)
        |  def grab(using c: Ctx[Nothing]): Ctx[Nothing]^{c} = c
        |  reaction(in)(()).deadline(1.ms)(box.set(Some(grab)))
        |""".stripMargin),
      "cannot flow"
    )
  }

  test("with capture checking only, a reactor cannot keep its context in a field") {
    rejects(
      Compile.checked("""
        |class K extends Reactor:
        |  val in = input[Int]
        |  var kept: Option[Ctx[Nothing]^] = None
        |  def grab(using c: Ctx[Nothing]): Ctx[Nothing]^{c} = c
        |  reaction(in) { kept = Some(grab) }
        |""".stripMargin),
      "cannot flow"
    )
  }

  private def plain(body: String): String = s"import reactors.*\n\n$body\n"

  for (label, stmt) <- Seq(
      "stored in a field" -> "kept = Some(summon[Ctx[Nothing]])",
      "bound to a local" -> "{ val c = summon[Ctx[Nothing]]; kept = None }",
      "passed as an explicit argument" -> "keep(summon[Ctx[Nothing]])"
    )
  do
    test(s"without capture checking, the context cannot be $label") {
      rejects(
        plain(s"""
          |class K extends Reactor:
          |  val in = input[Int]
          |  var kept: Option[Ctx[Nothing]] = None
          |  def keep(c: Ctx[Nothing]): Unit = kept = Some(c)
          |  reaction(in) { $stmt }
          |""".stripMargin),
        "reaction context used as a value"
      )
    }

  test("without capture checking, the context works as a using argument and a receiver") {
    accepts(plain("""
      |class K extends Reactor:
      |  val in = input[Int]
      |  val out = output[Int]
      |  def helper(x: Long)(using Ctx[out.type]): Unit = out.set(x.toInt)
      |  reaction(in).effects(out) {
      |    List(1, 2).foreach(x => out.set(x))
      |    helper(summon[Ctx[Nothing]].tag.microstep)
      |    if elapsed.isPositive then requestStop()
      |  }
      |""".stripMargin))
  }

  for (label, src) <- Seq(
      "an Executor in safe mode" -> safe("""
        |class K(ex: java.util.concurrent.Executor) extends Reactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  reaction(in).effects(out) { ex.execute(() => out.set(1)) }
        |""".stripMargin),
      "a ThreadPoolExecutor (an override)" -> Compile.checked("""
        |class K(ex: java.util.concurrent.ThreadPoolExecutor) extends Reactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  reaction(in).effects(out) { ex.execute(() => out.set(1)) }
        |""".stripMargin),
      "a Future" -> Compile.checked("""
        |import scala.concurrent.*
        |class K(ec: ExecutionContext) extends Reactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  reaction(in).effects(out) { val _ = Future(out.set(1))(using ec) }
        |""".stripMargin)
    )
  do
    test(s"a body cannot hand a closure over the context to $label") {
      rejects(src, "runs code on another thread")
    }

  test("a watchdog handler cannot update a deadline") {
    rejects(
      safe("""
        |class K extends Reactor:
        |  val w = watchdog(1.ms)(updateDeadline(1.ms))
        |""".stripMargin),
      "No given instance of type reactors.PhysicalCtx"
    )
  }

  for (label, decl, effect) <- Seq(
      ("a port", "val out = output[Int]", "out"),
      ("a mode transition", "val m = mode", "m.reset"),
      ("a watchdog", "val v = watchdog(1.ms)(())", "v")
    )
  do
    test(s"a watchdog handler cannot name $label as its effect") {
      rejects(
        safe(s"""
          |class K extends Reactor:
          |  $decl
          |  val w = watchdog(1.ms, $effect)(())
          |""".stripMargin),
        "Required: reactors.Action"
      )
    }

  test("a watchdog handler reads the clock and state, schedules its action and stops") {
    accepts(safe("""
      |class K extends Reactor:
      |  val a = logicalAction[Int]()
      |  val n = state(0)
      |  val w = watchdog(1.ms, a) {
      |    n.update(_ + 1)
      |    a.schedule(n.get)
      |    if (physicalNow - physicalTime).isPositive then requestStop()
      |  }
      |""".stripMargin))
  }

  test("scala.util.Random in a reaction body does not compile") {
    rejects(
      safe("""
        |class Dice extends Reactor:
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
        |class Clock extends Reactor:
        |  val t = timer()
        |  val out = output[Long]
        |  reaction(t).effects(out) { out.set(java.time.Instant.now().toEpochMilli) }
        |""".stripMargin),
      "reads the physical clock"
    )
  }

  test("Thread.sleep in a reaction body does not compile, also without safe mode") {
    rejects(
      Compile.checked("""
        |class Sleeper extends Reactor:
        |  val t = timer()
        |  reaction(t) { Thread.sleep(1) }
        |""".stripMargin),
      "nondeterministic reaction body"
    )
  }

  test("a logical reaction cannot read physical time") {
    rejects(
      safe("""
        |class Clocked extends Reactor:
        |  val t = timer()
        |  val out = output[PhysicalTime]
        |  reaction(t).effects(out) { out.set(physicalNow) }
        |""".stripMargin),
      "ClockCtx"
    )
  }

  test("sleep needs physical time") {
    rejects(
      safe("""
        |class Sleeper extends Reactor:
        |  val t = timer()
        |  reaction(t) { sleep(1.ms) }
        |""".stripMargin),
      "ClockCtx"
    )
  }

  test("a read of a port that the reaction does not declare does not compile") {
    rejects(
      safe("""
        |class Reader extends Reactor:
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
        |class Inner extends Reactor:
        |  val out = output[Int]
        |class Outer extends Reactor:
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
        |class Looper extends Reactor:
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
        |class Dog extends Reactor:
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
        |class Inner extends Reactor:
        |  val count = state(0)
        |class Outer extends Reactor:
        |  val c = child(Inner())
        |  val t = timer()
        |  reaction(t) { c.count.update(_ + 1) }
        |""".stripMargin),
      "state of another reactor: c.count"
    )
  }

  test("the source text of a body is kept for LF export") {
    class Doubler extends Reactor:
      val in = input[Int]
      val out = output[Int]
      val r = reaction(in).effects(out) { out.set(in.get * 2) }
      val d = reaction(in)(()).deadline(1.ms) { requestStop() }
    val d = new Doubler()
    assertEquals(d.r.body.source, "out.set(in.get * 2)")
    assertEquals(d.d.deadline.flatMap(_.handler).map(_.source), Some("requestStop()"))
  }
