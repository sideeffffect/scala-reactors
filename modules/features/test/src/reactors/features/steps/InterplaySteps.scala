package reactors.features.steps

import examples.{Examples, ResilientDsl}
import reactors.*
import reactors.InterplayPrograms.*
import reactors.features.Steps

import java.util.concurrent.{CountDownLatch, TimeUnit}

import FederationSupport.*

object InterplaySteps:

  /** Sends one value at 50 ms, after the sink opened `gate`; opens `posted` at (50 ms, 1), when the
    * value has been sent (remote outputs leave at the end of the tag). The latches are a test
    * device that orders two federates on the real clock; the bodies block on them on purpose.
    */
  final class GatedOnce(gate: CountDownLatch, posted: CountDownLatch) extends Stateless:
    val t = Timer(50.ms)
    val sent = LogicalAction[Unit]()
    val out = Output[Int]
    val gated = Output[Boolean]
    override def timers = Vector(t)
    override def actions = Vector(sent)
    override def outputs = Vector(out, gated)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out, gated, sent)) { (s, _) =>
        val opened = gate.await(5, TimeUnit.SECONDS)
        (s, (gated := opened) ++ (out := 5) ++ sent.scheduled(()))
      },
      Reaction[S](on = Vector(sent)) { (s, _) =>
        posted.countDown()
        (s, Effects.none)
      }
    )

  /** `GuardedSink` that opens `gate` at its 60 ms tick, when it has left 50 ms (maxwait 0 lets it
    * run its ticks without the link), and at 100 ms waits for `posted` (`waited` tells whether it
    * opened).
    */
  final class GatedGuardedSink(gate: CountDownLatch, posted: CountDownLatch) extends Stateless:
    val in = Input[Int]
    val s = Child(FedPrograms.FedSink(10.ms))
    val sup = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), s)
    val log = Output[Vector[Fault]]
    val tick = Timer(Duration.Zero, 10.ms)
    val waited = Output[Boolean]
    override def inputs = Vector(in)
    override def outputs = Vector(log, waited)
    override def timers = Vector(tick)
    override def children = Vector(s)
    override def supervisors = Vector(sup)
    override def connections = Vector(in ~> s(_.in))
    override def reactions = Vector(
      Reaction[S](on = Vector(sup.faults), effects = Vector(log))((st, v) =>
        (st, log := v.get(sup.faults))
      ),
      Reaction[S](on = Vector(tick), effects = Vector(waited)) { (st, v) =>
        if v.elapsed == 60.ms then gate.countDown()
        val w = Effects.when(v.elapsed == 100.ms)(waited := posted.await(5, TimeUnit.SECONDS))
        (st, w)
      }
    )

  /** The guarded pipeline with one value, for 50 ms, that the sender holds until the sink has left
    * 50 ms: the value is tardy however loaded the machine is.
    */
  final class GatedGuardedPipeline extends Federation(Coordination.Decentralized):
    private val gate = CountDownLatch(1)
    private val posted = CountDownLatch(1)
    val src = Federate(GatedOnce(gate, posted))
    val sink = Federate(GatedGuardedSink(gate, posted), maxwait = Some(Duration.Zero))
    override def children = Vector(src, sink)
    override def connections = Vector(Federation.link(src.out(_.out), sink.in(_.in)))

  /** The programs of the interplay scenarios, by the name the scenarios use. */
  val programs: Map[String, () => Reactor] = Map(
    "watchdog nursery" -> (() => WdNursery()),
    "enclave bank" -> (() => EnclaveBank(true)),
    "bank without enclaves" -> (() => EnclaveBank(false)),
    "connect across enclaves" -> (() => CrossConnect()),
    "delete a reactor connected to an enclave" -> (() => DeleteLinked()),
    "create a reactor that contains an enclave" -> (() => CreateEnclave()),
    "supervised created child" -> (() => Hatchery(Strategy.oneForOne, Set.empty, Set(30.ms), None)),
    "one-for-all with a dynamic child" ->
      (() => Hatchery(Strategy.oneForAll, Set(30.ms), Set.empty, None)),
    "one-for-all after deleting the dynamic child" ->
      (() => Hatchery(Strategy.oneForAll, Set(40.ms), Set.empty, Some(25.ms))),
    "one-for-all after deleting the declared child" ->
      (() =>
        Hatchery(Strategy.oneForAll, Set.empty, Set(30.ms), Some(25.ms), deleteDeclared = true)
      ),
    "fickle host" -> (() => FickleHost()),
    "unsupervised fickle spawner" -> (() => Fickle(20.ms, 40.ms)),
    "pool host" -> (() => PoolHost(30.ms)),
    "crew with b failing" -> (() => Crew(Set(20.ms), Set.empty)),
    "crew with d1 failing" -> (() => Crew(Set.empty, Set(20.ms))),
    "supervised bank" -> (() => SupervisedBank(Vector(3, 13, 2, 1)))
  )

  def program(name: String): Reactor =
    programs.getOrElse(name, throw AssertionError(s"no interplay program $name"))()

  /** A fault as the scenarios write it: `Crashed(r, reaction, error)`. */
  def showFault(v: Any): String = v match
    case fs: Vector[?] => fs.map(showFault).mkString("; ")
    case f: Fault      => f.toString.replace(",", ", ")
    case other         => other.toString.replace(",", ", ")

  def showTag(t: Tag): String =
    val ms = t.time / 1000000L
    if t.microstep == 0 then s"$ms ms" else s"$ms ms microstep ${t.microstep}"

  def errorText(t: Throwable): String =
    Iterator.iterate(t)(_.getCause).takeWhile(_ != null).map(_.toString).mkString(" / ")

/** Steps of `features/019-feature-interplay`. */
trait InterplaySteps extends FederationSteps:
  import InterplaySteps.*

  private var interplay: Option[RunResult] = None
  private var blockTimer = false
  private var example: Option[(RunResult, RunConfig)] = None
  // Physical time a federation run took (ns): a real-time federate begins no tag after it.
  private var fedElapsed = 0L

  private def ir: RunResult = interplay.getOrElse(sys.error("no interplay run"))

  When(
    """the interplay program {string} runs in fast mode with timeout {duration} on 1 and 4 workers"""
  ) { (name: String, d: Duration) =>
    val c = RunConfig(fast = true, timeout = Some(d))
    val one = family.runSync(InterplaySteps.program(name), c)
    val four = family.runSync(InterplaySteps.program(name), c.copy(workers = 4))
    Steps.equal(four.trace, one.trace, "trace with 4 workers vs 1")
    fedConfig = Some(c)
    interplay = Some(one)
  }

  Given("""the watchdog timer thread is blocked for the whole run""") { () => blockTimer = true }

  When("""the interplay program {string} runs in real time with timeout {duration}""") {
    (name: String, d: Duration) =>
      val gate = CountDownLatch(1)
      if blockTimer then
        Engine.watchdogTimer.execute(() => {
          val _ = gate.await(5, TimeUnit.SECONDS)
        })
      try
        interplay = Some(family.runSync(InterplaySteps.program(name), RunConfig(timeout = Some(d))))
      finally gate.countDown()
  }

  Then("""interplay port {string} has the values {string}""") { (port: String, exp: String) =>
    Steps.equal(show(ints(ir, port)), show(tagged(exp)), s"values of $port")
  }

  Then("""the nursery kids together output {string}""") { (exp: String) =>
    val kids = (0 to 6).flatMap(i => ints(ir, s"main.k$i.out")).sortBy(_._1).toVector
    Steps.equal(show(kids), show(tagged(exp)), "outputs of the kids")
  }

  Then("""the trace equals the trace of the interplay program {string}""") { (name: String) =>
    val t = family.runSync(InterplaySteps.program(name), fedConfig.get)
    Steps.equal(norm(ir), norm(t), s"trace vs $name")
  }

  Then("""interplay port {string} has the lists {string}""") { (port: String, exp: String) =>
    val got = ir
      .valuesOf(port)
      .map((t, v) => s"${showTag(t)}: ${v.asInstanceOf[Vector[Int]].mkString(" ")}")
    Steps.equal(got.mkString(" | "), exp, s"lists on $port")
  }

  Then("""a reaction of {string} ran""") { (prefix: String) =>
    Steps.check(ir.trace.exists(_.reaction.startsWith(prefix)), s"no reaction of $prefix")
  }

  Then("""running the interplay program {string} fails with {string}""") {
    (name: String, text: String) =>
      try
        val _ = family.runSync(
          InterplaySteps.program(name),
          RunConfig(fast = true, timeout = Some(50.ms))
        )
        throw AssertionError(s"$name ran")
      catch case e: ReactorError => Steps.check(errorText(e).contains(text), errorText(e))
  }

  private def logged(r: RunResult, port: String): String =
    r.valuesOf(port).map((t, v) => s"${showTag(t)}: ${showFault(v)}").mkString(" | ")

  Then("""the supervisor log {string} is {string}""") { (port: String, exp: String) =>
    Steps.equal(logged(ir, port), exp, s"log $port")
  }

  Then("""the supervisor log {string} has faults at {string}""") { (port: String, exp: String) =>
    Steps.equal(ir.valuesOf(port).map((t, _) => showTag(t)).mkString(", "), exp, s"tags of $port")
  }

  Then(
    """fault {int} in the log {string} is a crash of {string} in {string} with an error containing {string}"""
  ) { (k: Int, port: String, r: String, reaction: String, text: String) =>
    ir.valuesOf(port)(k - 1)._2 match
      case Vector(Fault.Crashed(`r`, `reaction`, err)) => Steps.check(err.contains(text), err)
      case other                                       => throw AssertionError(s"fault $k: $other")
  }

  Then("""the shutdown reactions run at {string}""") { (exp: String) =>
    val got = ir.trace
      .filter(_.reaction.endsWith("reaction_3"))
      .map(e => s"${showTag(e.tag)}: ${e.reaction.stripSuffix(".reaction_3")}")
    Steps.equal(got.mkString(", "), exp, "shutdown reactions")
  }

  // Federation

  private def runInterplayFed(make: () => Federation, c: RunConfig, how: String): Unit =
    customFederation = Some(make)
    fedConfig = Some(c)
    val n = Assembly.of(make()).federates.size
    val began = System.nanoTime()
    try
      fedResults = how match
        case "in memory" => limited(30)(family.runFederation(make(), c, transport()))
        case "over TCP"  => limited(30)(family.runFederationTcp(make(), c, loopback(n)))
        case other       => throw AssertionError(s"no transport $other")
    catch case e: Exception => fedError = Some(e)
    fedElapsed = System.nanoTime() - began

  private def cfgOf(mode: String, d: Duration): RunConfig =
    if mode == "fast mode" then RunConfig(fast = true, timeout = Some(d))
    else RunConfig(timeout = Some(d))

  When(
    """the federated supervised bank runs with {word} coordination {interplayTransport} in {interplayMode} with timeout {duration}"""
  ) { (c: String, how: String, mode: String, d: Duration) =>
    runInterplayFed(() => FedBank(coordination(c)), cfgOf(mode, d), how)
  }

  When(
    """the escalating federation runs with {word} coordination {interplayTransport} in {interplayMode} with timeout {duration}"""
  ) { (c: String, how: String, mode: String, d: Duration) =>
    runInterplayFed(() => EscalatingFed(coordination(c)), cfgOf(mode, d), how)
  }

  When(
    """the failing-relay federation with policy {word} runs with {word} coordination {interplayTransport} in {interplayMode} with timeout {duration}"""
  ) { (policy: String, c: String, how: String, mode: String, d: Duration) =>
    val p = OnUnhandledFault.valueOf(policy)
    runInterplayFed(() => FailingRelayFed(coordination(c), p), cfgOf(mode, d), how)
  }

  When(
    """the thief federation runs with {word} coordination {interplayTransport} in {interplayMode} with timeout {duration}"""
  ) { (c: String, how: String, mode: String, d: Duration) =>
    runInterplayFed(() => ThiefFed(coordination(c)), cfgOf(mode, d), how)
  }

  When(
    """the guarded pipeline runs {interplayTransport} in {interplayMode} with timeout {duration}"""
  ) { (how: String, mode: String, d: Duration) =>
    runInterplayFed(() => GuardedPipeline(), cfgOf(mode, d), how)
  }

  When(
    """the gated guarded pipeline runs in memory in real time with timeout {duration}"""
  ) { (d: Duration) =>
    runInterplayFed(() => GatedGuardedPipeline(), RunConfig(timeout = Some(d)), "in memory")
  }

  Then("""the sender of the gated guarded pipeline sent after the sink opened the gate""") { () =>
    val f = fedMerged
    Steps.equal(showValues(f.valuesOf("main.src.gated")), "50 ms: true", "gate opened")
    Steps.equal(showValues(f.valuesOf("main.sink.waited")), "100 ms: true", "value posted")
  }

  ParameterType("interplayTransport", "in memory|over TCP") { (s: String) => s }
  ParameterType("interplayMode", "fast mode|real time") { (s: String) => s }

  Then(
    """the federation gives the trace and final tags of the supervised bank without federates"""
  ) { () =>
    val f = fedMerged
    val t = family.runSync(SupervisedBank(bankRequests), cfg)
    Steps.equal(norm(f), norm(t), "trace vs the supervised bank without federates")
    Steps.equal(fedResults.map(_.finalTag).distinct, Vector(t.finalTag), "final tags")
  }

  Then("""the bank's supervisor logs a fault""") { () =>
    Steps.check(fedMerged.valuesOf("main.host.log").nonEmpty, "no fault logged")
  }

  // Stop consensus ends every federate at max(requested tag, each federate's begun tag + 1
  // microstep when the query reached it). A free-running federate (no logical upstream) is as far
  // as physical time took it, and the requester may lag physical time without bound (load, a cold
  // JVM): the stop tag is (t, 1), t on the timer grid from the requested time, and no later than
  // the physical time of the run. An ignored stop ends at the timeout (microstep 0).
  Then(
    """every federate ends at one tag \(t, 1) with t a multiple of {duration} from {duration} up to the physical time the run took"""
  ) { (grid: Duration, from: Duration) =>
    fedError.foreach(e => throw AssertionError(s"the federation failed: $e", e))
    val tags = fedResults.map(_.finalTag).distinct
    Steps.equal(tags.size, 1, s"final tags $tags")
    val t = tags.head
    Steps.equal(t.microstep, 1L, s"microstep of the final tag $t")
    Steps.equal(t.time % grid.toNanos, 0L, s"final tag $t on the $grid grid")
    Steps.check(t.time >= from.toNanos, s"final tag $t before $from")
    Steps.check(t.time <= fedElapsed, s"final tag $t after the run's ${fedElapsed / 1000} us")
  }

  Then("""the federation reports one unhandled fault containing {string}""") { (text: String) =>
    val u = fedMerged.unhandled
    Steps.equal(u.size, 1, s"unhandled $u")
    Steps.check(u.head.contains(text), u.head)
  }

  Then("""the federation reports no unhandled fault""") { () =>
    Steps.equal(fedMerged.unhandled, Vector.empty, "unhandled faults")
  }

  Then("""federate {string} fails alone with an error containing {string}""") {
    (name: String, text: String) =>
      val asm = Assembly.of(federation())
      val idx = asm.federates.indexWhere(_.name == name)
      Steps.check(idx >= 0, s"no federate $name")
      fedError match
        case Some(FederationFailed(failed, results)) =>
          Steps.equal(failed.keySet, Set(idx), "failed federates")
          Steps.check(failed(idx).getMessage.contains(text), failed(idx).getMessage)
          // The steps that follow read the other federates.
          fedResults = results.toVector.sortBy(_._1).map(_._2)
          fedError = None
        case other => throw AssertionError(s"no federate failed: $other")
  }

  Then("""federates {string} and {string} end at one tag before {duration}""") {
    (a: String, b: String, d: Duration) =>
      val _ = fedMerged
      val asm = Assembly.of(federation())
      val tags = Vector(a, b).map { n =>
        val i = asm.federates.indexWhere(_.name == n)
        Steps.check(i >= 0, s"no federate $n")
        fedResults(i).finalTag
      }
      Steps.equal(tags.distinct.size, 1, s"final tags $tags")
      Steps.check(Ordering[Tag].lt(tags.head, Tag(d.toNanos, 0)), s"final tag ${tags.head}")
  }

  Then("""the other federates end at \({duration}, {int})""") { (d: Duration, m: Int) =>
    val _ = fedMerged
    Steps.equal(
      fedResults.map(_.finalTag).distinct,
      Vector(Tag(d.toNanos, m.toLong)),
      "final tags of the other federates"
    )
  }

  Then("""checking the federation result fails with {string}""") { (text: String) =>
    try
      val _ = Engine.checkUnhandled(fedMerged)
      throw AssertionError("the check passed")
    catch case e: ReactorError => Steps.check(e.getMessage.contains(text), e.getMessage)
  }

  Then(
    """each tardy message at the guarded sink is one Tardy fault of {string} at port {string} with its intended tag"""
  ) { (r: String, port: String) =>
    val f = fedMerged
    val late = f.valuesOf("main.sink.s.late").map(_._2.asInstanceOf[Tag])
    Steps.check(late.nonEmpty, norm(f).mkString("\n"))
    val faults = f.valuesOf("main.sink.log").flatMap(_._2.asInstanceOf[Vector[Fault]])
    val tardy = faults.collect { case Fault.Tardy(`r`, `port`, i, _) => i }
    Steps.equal(tardy, late, "intended tags of the Tardy faults vs the late messages")
  }

  Then("""the guarded sink gets no tardy message and its supervisor logs no fault""") { () =>
    val f = fedMerged
    Steps.equal(f.valuesOf("main.sink.s.late"), Vector.empty, "tardy messages")
    Steps.equal(f.valuesOf("main.sink.log"), Vector.empty, "faults")
    Steps.equal(f.valuesOf("main.sink.s.seen").size, 6, "values seen on time")
  }

  // The ResilientFederation example

  private def ex: RunResult = example.getOrElse(sys.error("the example has not run"))._1

  When("""the example ResilientFederation runs with all federates in this process""") { () =>
    val (make, c) = Examples.example("ResilientFederation")
    example = Some(limited(30)(family.runFederationSync(make().asInstanceOf[Federation], c)) -> c)
  }

  Then("""the example reports no unhandled fault""") { () =>
    Steps.equal(ex.unhandled, Vector.empty, "unhandled faults")
  }

  Then("""the example's port {string} logs {string}""") { (port: String, exp: String) =>
    Steps.equal(logged(ex, port), exp, s"log $port")
  }

  Then("""the example's port {string} has the values {string}""") { (port: String, exp: String) =>
    Steps.equal(show(ints(ex, port)), show(tagged(exp)), s"values of $port")
  }

  Then(
    """the Scala DSL twin of ResilientFederation gives the same trace, with the federates {string}"""
  ) { (names: String) =>
    val c = example.getOrElse(sys.error("the example has not run"))._2
    val dsl = limited(30)(family.runFederationSync(ResilientDsl.ResilientFederation(), c))
    Steps.equal(norm(dsl), norm(ex), "DSL twin trace vs the example")
    Steps.equal(
      Assembly.of(ResilientDsl.ResilientFederation()).federates.map(_.name).mkString(", "),
      names,
      "federates"
    )
  }
