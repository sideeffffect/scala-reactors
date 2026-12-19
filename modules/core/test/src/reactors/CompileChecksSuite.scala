package reactors

import Compile.errors

/** What the capability DSL accepts and rejects at compile time for the structure of a program
  * (banks, multiports, watchdogs, supervisors, enclaves, mutations) and what [[BodyCheck]] rejects
  * without capture checking. The element rules are in `cap.CapDslCompileSuite`. See
  * `docs/features/034-safe-dsl.md`.
  */
class CompileChecksSuite extends munit.FunSuite:
  override val munitTimeout = scala.concurrent.duration.Duration(5, "min")

  private def safe(body: String): String =
    s"""import language.experimental.safe
       |import reactors.{Duration, ms}
       |import reactors.cap.*
       |
       |$body
       |""".stripMargin

  private def cc(body: String): String =
    s"""import language.experimental.captureChecking
       |import reactors.{Duration, ms}
       |import reactors.cap.*
       |
       |$body
       |""".stripMargin

  private def plain(body: String): String =
    s"""import reactors.{Duration, ms}
       |import reactors.cap.*
       |
       |$body
       |""".stripMargin

  private def accepts(src: String)(using munit.Location): Unit =
    assertEquals(errors(src), Vector.empty)

  private def rejects(src: String, fragment: String)(using munit.Location): Unit =
    val es = errors(src)
    assert(es.exists(_.contains(fragment)), s"no error contains '$fragment':\n${es.mkString("\n")}")

  test("modes, actions, children, connections and deadlines compile in safe mode") {
    accepts(safe("""
      |class Blinker extends Reactor:
      |  val t = timer(Duration.Zero, 1.ms)
      |  val next = logicalAction[Int]()
      |  val out = output[Int]
      |  val on = initialMode
      |  val off = mode
      |  inMode(on)
      |  reaction(t).effects(next, off.reset) {
      |    next.schedule(1)
      |    off.reset.set()
      |  }
      |  inMode(off)
      |  reaction(t).effects(on.history)(on.history.set())
      |  noMode()
      |  reaction(next).effects(out)(out.set(next.get + elapsed.toNanos.toInt))
      |    .deadline(5.ms)(requestStop())
      |class Sink extends Reactor:
      |  val in = input[Int]
      |  val total = state(0L)
      |  reaction(in, startup).writes(total) { if in.isPresent then total.set(total.get + in.get) }
      |class Top extends Reactor:
      |  val a: Blinker^ = child(Blinker())
      |  val b: Sink^ = child(Sink())
      |  connect(a.out, b.in)
      |""".stripMargin))
  }

  test("multiports, banks, broadcast and interleaved compile in safe mode") {
    accepts(safe("""
      |class Gen(i: Int) extends Reactor:
      |  val out = output[Int]
      |  reaction(startup).effects(out)(out.set(i))
      |class Sum extends Reactor:
      |  val in = multiInput[Int](3)
      |  val total = output[Int]
      |  reaction(in).effects(total) {
      |    total.set(in.values.flatten.sum + in.presentChannels.size)
      |  }
      |class Fan extends Reactor:
      |  val in = input[Int]
      |  val outs = multiOutput[Int](2)
      |  reaction(in).effects(outs) { for i <- 0 until outs.width do outs.set(i, in.get) }
      |class Top extends Reactor:
      |  val gens: Bank^ = bank(3)(i => Gen(i))
      |  val sum: Sum^ = child(Sum())
      |  val more: Bank^ = bank(2)(_ => Sum())
      |  val outs: MultiOutput[Int]^ = gens.outputs[Gen](_.out)
      |  connect(outs, sum.in)
      |  broadcast(sum.total, interleaved(more.inputs[Sum](_.in)))
      |  reaction(outs) { val _ = outs.values }
      |""".stripMargin))
  }

  test("watchdogs, supervisors, enclaves, mutations and physical reactions compile") {
    accepts(safe("""
      |class Worker extends Reactor:
      |  val in = input[Int]
      |  val slow = input[Duration]
      |  val out = output[Int]
      |  val alarm = logicalAction[Int]()
      |  val dog = watchdog(10.ms).effects(alarm)(alarm.schedule(1))
      |  reaction(in).effects(dog, out) {
      |    dog.start()
      |    out.set(in.get + 1)
      |  }.tardy(())
      |  reaction(alarm, dog).effects(dog) { if dog.isPresent then dog.stop() }
      |class Sensor extends Reactor:
      |  val a = physicalAction[Int]()
      |  val lag = output[Duration]
      |  physicalReaction(a).effects(lag) { val d = physicalNow - physicalTime; lag.set(d) }
      |  reaction(a).withPhysicalTime { if checkDeadline(false) then sleep(1.ms) }
      |class Pool extends Reactor:
      |  val spawn = logicalAction[Int]()
      |  val w: Worker^ = enclave(Worker(), 5.ms)
      |  val s: Supervisor^ = supervise(Strategy.oneForOne.on(FaultKind.Crashed, Directive.Restart), w)
      |  val sensor: Sensor^ = child(Sensor())
      |  connectPhysical(sensor.lag, w.slow)
      |  reaction(startup).effects(spawn)(spawn.schedule(0))
      |  reaction(s.faults) { val _ = s.faults.get.size }
      |  mutation(spawn).changes(w) {
      |    val x = Mut.create(s"w${spawn.get}", Worker())
      |    Mut.connect(x.out, w.in)
      |  }
      |""".stripMargin))
  }

  test("a write to a multiport that is not a declared effect does not compile") {
    rejects(
      cc("""
        |class Fan extends Reactor:
        |  val in = input[Int]
        |  val outs = multiOutput[Int](2)
        |  reaction(in)(outs.set(0, in.get))
        |""".stripMargin),
      "Reference `Fan.this.outs` is not included in the allowed capture set {Fan.this.in.rd}"
    )
  }

  test("a write to a port of another bank does not compile") {
    rejects(
      cc("""
        |class Node extends Reactor:
        |  val in = input[Int]
        |class Top extends Reactor:
        |  val xs: Bank^ = bank(2)(_ => Node())
        |  val ys: Bank^ = bank(2)(_ => Node())
        |  val xin: MultiInput[Int]^ = xs.inputs[Node](_.in)
        |  val yin: MultiInput[Int]^ = ys.inputs[Node](_.in)
        |  reaction(startup).effects(xin)(yin.set(0, 1))
        |""".stripMargin),
      "Reference `Top.this.yin` is not included in the allowed capture set"
    )
  }

  test("a watchdog cannot be started without declaring it") {
    rejects(
      cc("""
        |class Dog extends Reactor:
        |  val in = input[Int]
        |  val w = watchdog(1.ms)(())
        |  reaction(in)(w.start())
        |""".stripMargin),
      "Reference `Dog.this.w` is not included in the allowed capture set {Dog.this.in.rd}"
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
      "Reference `Counter.this` is not included in the allowed capture set {Counter.this.in.rd}"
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
        |  reaction(t)(c.inc())
        |""".stripMargin),
      "Holder"
    )
  }

  test("a watchdog handler cannot read a port") {
    rejects(
      cc("""
        |class Dog extends Reactor:
        |  val in = input[Int]
        |  val n = state(0)
        |  val w = watchdog(1.ms).writes(n)(n.set(in.get))
        |""".stripMargin),
      "Reference `Dog.this.in.rd` is not included in the allowed capture set {Dog.this.n}"
    )
  }

  test("sleep needs physical time") {
    rejects(
      cc("""
        |class Nap extends Reactor:
        |  val in = input[Int]
        |  reaction(in)(sleep(1.ms))
        |""".stripMargin),
      "physical time needs `withPhysicalTime`"
    )
  }

  test("Thread.sleep in a reaction body does not compile, also without safe mode") {
    rejects(
      plain("""
        |class Nap extends Reactor:
        |  val in = input[Int]
        |  dynamicReaction().trigger(in)(Thread.sleep(1))
        |""".stripMargin),
      "nondeterministic reaction body"
    )
  }

  test("without capture checking, the context cannot be kept in a field") {
    rejects(
      plain("""
        |class Keep extends Reactor:
        |  val in = input[Int]
        |  var kept: Option[Ctx] = None
        |  dynamicReaction().trigger(in) { kept = Some(summon[Ctx]) }
        |""".stripMargin),
      "reaction context used as a value"
    )
  }

  test("without capture checking, the context works as a using argument and a receiver") {
    accepts(plain("""
      |object Use:
      |  def twice(o: Output[Int], x: Int)(using Ctx): Unit = o.set(2 * x)
      |class Use extends Reactor:
      |  val in = input[Int]
      |  val out = output[Int]
      |  dynamicReaction().trigger(in).effect(out) {
      |    List(1, 2).foreach(x => out.set(x))
      |    Use.twice(out, summon[Ctx].tag.microstep.toInt)
      |  }
      |""".stripMargin))
  }

  test("without capture checking, the state of another reactor cannot be used") {
    rejects(
      plain("""
        |class Counter extends Reactor:
        |  val count = state(0)
        |class Top extends Reactor:
        |  val c: Counter = child(Counter())
        |  dynamicReaction().trigger(startup)(c.count.set(1))
        |""".stripMargin),
      "state of another reactor: c.count belongs to c"
    )
  }

  test("the source text of a body is kept for LF export") {
    val rs = cap.Program.root(BodyText()).decls.collect { case Decl.ReactionDecl(r) => r }
    assertEquals(rs.map(_.body.source), Vector("out.set(in.get * 2)", "()"))
    assertEquals(rs(1).deadline.flatMap(_.handler).map(_.source), Some("requestStop()"))
  }

  for (label, src) <- Seq(
      "an Executor in safe mode" -> safe("""
        |class K(ex: java.util.concurrent.Executor) extends Reactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  reaction(in).effects(out)(ex.execute(() => out.set(1)))
        |""".stripMargin),
      "a ThreadPoolExecutor (an override)" -> cc("""
        |class K(ex: java.util.concurrent.ThreadPoolExecutor) extends Reactor:
        |  val in = input[Int]
        |  val out = output[Int]
        |  reaction(in).effects(out)(ex.execute(() => out.set(1)))
        |""".stripMargin),
      "a Future" -> cc("""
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
