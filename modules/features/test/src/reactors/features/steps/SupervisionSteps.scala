package reactors.features.steps

import reactors.*
import reactors.SupervisionPrograms.*
import reactors.features.Steps

import java.util.concurrent.{CountDownLatch, TimeUnit}

/** Programs of `features/013-supervision` that `SupervisionPrograms` does not have. */
object SupervisionSteps:

  /** Outputs the faults of `sup` on `log`. */
  private def logFaults[S](sup: Supervisor, log: Output[Vector[Fault]]): Reaction[S] =
    Reaction[S](on = Vector(sup.faults), effects = Vector(log)) { (s, v) =>
      (s, log := v.get(sup.faults))
    }

  private def idle[S](t: TriggerRef): Reaction[S] =
    Reaction[S](on = Vector(t))((s, _) => (s, Effects.none))

  /** A counting worker without a supervisor. */
  final class Lone(failAt: Set[Duration]) extends Stateless:
    val a = Child(SupervisionPrograms.Worker(failAt))
    override def children = Vector(a)

  /** Primary and backup as in `Controller`, with or without a supervisor that watches the primary's
    * watchdog. The primary hangs at 30 ms; its watchdog expires at 45 ms. On the expiry the
    * supervisor switches to the backup, or with `switch = false` resumes the primary.
    */
  final class WatchdogHost(supervised: Boolean, watched: Boolean, switch: Boolean = true)
      extends Stateless:
    val p = Child(Primary(30.ms, 25.ms, recordLag = false))
    val b = Child(Backup())
    val normal = Mode[Rec](initial = true)
    val degraded = Mode[Rec]()
    val log = Output[Vector[Fault]]
    private val sup = Option.when(supervised) {
      val directive = if switch then Directive.Switch(degraded.reset) else Directive.Resume
      val base = Strategy.oneForOne.on(FaultKind.WatchdogExpired, directive)
      Supervisor.named("sup", p.members, if watched then base.watching(p(_.wd)) else base)
    }
    val out = Output[Int]
    override def children = Vector(p, b)
    override def modes = Vector(normal, degraded)
    override def supervisors = sup.toVector
    override def outputs = Vector(log, out)
    override def reactions = sup.toVector.map(logFaults[S](_, log)) ++ Vector(
      Reaction[S](on = Vector(p(_.out)), effects = Vector(out), mode = Some(normal)) { (s, v) =>
        (s, out := v.get(p(_.out)))
      },
      Reaction[S](on = Vector(b(_.out)), effects = Vector(out), mode = Some(degraded)) { (s, v) =>
        (s, out := v.get(b(_.out)))
      }
    )

  /** A receiver with a plain 10 ms deadline: on a miss its handler outputs -1. */
  final class PlainReceiver extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in)))
        .deadline(10.ms)((s, _) => (s, out := -1))
    )

  /** `DeadlineHost` with a plain deadline; the receiver is supervised (resume). */
  final class PlainDeadlineHost extends Stateless:
    val s = Child(Slow())
    val r = Child(PlainReceiver())
    val sup = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), r)
    val log = Output[Vector[Fault]]
    override def children = Vector(s, r)
    override def connections = Vector(s(_.out) ~> r(_.in))
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(logFaults[S](sup, log))

  /** `TardyReceiver` without a supervisor. */
  final class BareReceiver extends Stateless:
    val in = Input[Int]
    val t = Timer(Duration.Zero, 50.ms)
    val k = Child(TardySink())
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def children = Vector(k)
    override def connections = Vector(in ~> k(_.in))
    override def reactions = Vector(idle[S](t))

  /** `TardyHost` whose receiver has no supervisor. */
  final class BareTardyHost(maxwait: Duration) extends Stateless:
    val s = Child(Slow(), enclave = true)
    val r = Child(BareReceiver(), enclave = true, maxwait = Some(maxwait))
    override def children = Vector(s, r)
    override def connections = Vector(s(_.out) ~> r(_.in))

  /** Sends one message, at 50 ms: it first waits for `gate` (at most 5 s) and writes whether the
    * gate opened on `gated`. At (50 ms, 1), after the end of 50 ms put the message in the
    * receiver's queue, it opens `posted`. The latches are test devices that block the thread.
    */
  final class GatedSender(gate: CountDownLatch, posted: CountDownLatch) extends Stateless:
    val t = Timer(50.ms)
    val after = LogicalAction[Unit]()
    val out = Output[Int]
    val gated = Output[Boolean]
    override def timers = Vector(t)
    override def actions = Vector(after)
    override def outputs = Vector(out, gated)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out, gated, after)) { (s, _) =>
        val opened = gate.await(5, TimeUnit.SECONDS)
        (s, (gated := opened) ++ (out := 1) ++ after.scheduled(()))
      },
      Reaction[S](on = Vector(after)) { (s, _) =>
        posted.countDown()
        (s, Effects.none)
      }
    )

  /** `TardyReceiver` that opens `gate` when it has begun 50 ms, and at 100 ms waits for `posted`
    * (at most 5 s; `waited` tells whether it opened). So the late message is in its queue before it
    * leaves 100 ms.
    */
  final class GatedReceiver(gate: CountDownLatch, posted: CountDownLatch) extends Stateless:
    val in = Input[Int]
    val t = Timer(Duration.Zero, 50.ms)
    val k = Child(TardySink())
    val sup = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), k)
    val log = Output[Vector[Fault]]
    val waited = Output[Boolean]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def children = Vector(k)
    override def connections = Vector(in ~> k(_.in))
    override def supervisors = Vector(sup)
    override def outputs = Vector(log, waited)
    override def reactions = Vector(
      logFaults[S](sup, log),
      Reaction[S](on = Vector(t), effects = Vector(waited)) { (s, v) =>
        if v.elapsed == 50.ms then gate.countDown()
        val w = Option.when(v.elapsed == 100.ms)(posted.await(5, TimeUnit.SECONDS))
        (s, w.fold(Effects.none)(waited := _))
      }
    )

  /** `TardyReceiver` that opens `ended` in its shutdown reaction, at its last tag. */
  final class ShutdownGatedReceiver(ended: CountDownLatch) extends Stateless:
    val in = Input[Int]
    val t = Timer(Duration.Zero, 50.ms)
    val k = Child(TardySink())
    val sup = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), k)
    val log = Output[Vector[Fault]]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def children = Vector(k)
    override def connections = Vector(in ~> k(_.in))
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(
      logFaults[S](sup, log),
      idle[S](t),
      Reaction[S](on = Vector(shutdown)) { (s, _) =>
        ended.countDown()
        (s, Effects.none)
      }
    )

  /** The sender enclave holds its only message (50 ms) until the receiver enclave has shut down:
    * the message comes after the receiver's last tag whatever the load of the machine.
    */
  final class ShutdownGatedHost(maxwait: Duration) extends Stateless:
    private val ended = CountDownLatch(1)
    val s = Child(GatedSender(ended, CountDownLatch(1)), enclave = true)
    val r = Child(ShutdownGatedReceiver(ended), enclave = true, maxwait = Some(maxwait))
    override def children = Vector(s, r)
    override def connections = Vector(s(_.out) ~> r(_.in))

  /** The sender enclave holds its only message (50 ms) until the receiver enclave has begun 50 ms
    * (which `maxwait` allows): the message is late whatever the load of the machine. The receiver
    * does not leave 100 ms before the message is in its queue: it is delivered by then, not after
    * the last tag. No other message exists that load could make late.
    */
  final class GatedTardyHost(maxwait: Duration) extends Stateless:
    private val gate = CountDownLatch(1)
    private val posted = CountDownLatch(1)
    val s = Child(GatedSender(gate, posted), enclave = true)
    val r = Child(GatedReceiver(gate, posted), enclave = true, maxwait = Some(maxwait))
    override def children = Vector(s, r)
    override def connections = Vector(s(_.out) ~> r(_.in))

  /** Supervises `a` twice and a grandchild. */
  final class Bad extends Stateless:
    val a = Child(SupervisionPrograms.Worker(Set.empty))
    val x = Child(Team(Strategy.oneForOne, Set.empty, Set.empty))
    val s1 = Supervisor(a)
    val s2 = Supervisor(a, x(_.a))
    override def children = Vector(a, x)
    override def supervisors = Vector(s1, s2)

  private val ScopeR = """(one-for-one|one-for-all|rest-for-one)""".r
  private val DefaultR = """default (resume|restart|stop|escalate)""".r
  private val AfterR = """restart after (\d+ \w+)""".r
  private val IntensityR = """at most (\d+) restarts? within (\d+ \w+)""".r

  /** `"one-for-one, default resume, restart after 15 ms, at most 2 restarts within 100 ms"`. */
  def strategy(s: String): Strategy =
    s.split(",").map(_.trim).filter(_.nonEmpty).foldLeft(Strategy()) { (st, part) =>
      part match
        case ScopeR("one-for-one") => st.copy(scope = RestartScope.OneForOne)
        case ScopeR("one-for-all") => st.copy(scope = RestartScope.OneForAll)
        case ScopeR(_)             => st.copy(scope = RestartScope.RestForOne)
        case DefaultR(d)           => st.otherwise(directive(d))
        case AfterR(d)             => st.restartAfter(Steps.duration(d))
        case IntensityR(n, d)      => st.intensity(n.toInt, Steps.duration(d))
        case other                 => sys.error(s"unknown strategy part: $other")
    }

  private def directive(d: String): Directive = d match
    case "resume"  => Directive.Resume
    case "restart" => Directive.Restart
    case "stop"    => Directive.Stop
    case _         => Directive.Escalate

  private val TagR = """(\d+) ms(?: microstep (\d+))?""".r

  /** `"20 ms"` or `"20 ms microstep 1"` as a relative tag. */
  def tag(s: String): Tag = s.trim match
    case TagR(ms, m) => Tag(ms.toLong * 1000000L, Option(m).fold(0)(_.toInt))
    case other       => sys.error(s"bad tag $other")

  /** `"1 at 0 ms; 2 at 20 ms microstep 1"` as (tag, value) pairs. */
  def counts(s: String): Vector[(Tag, Int)] =
    s.split(";").toVector.map(_.trim).filter(_.nonEmpty).map { p =>
      p.split(" at ", 2) match
        case Array(v, t) => tag(t) -> v.trim.toInt
        case _           => sys.error(s"bad count $p")
    }

  def crash(r: String): Fault =
    Fault.Crashed(r, s"$r.reaction_1", "java.lang.IllegalStateException: boom")

  def errorText(t: Throwable): String =
    Iterator.iterate(t)(_.getCause).takeWhile(_ != null).map(_.toString).mkString(" / ")

/** Steps of `features/013-supervision`. */
trait SupervisionSteps extends VirtualClockSteps:
  import SupervisionSteps.*

  private var teamStrategy = Strategy()
  private var failA = Set.empty[Duration]
  private var failB = Set.empty[Duration]
  private var outer = Option.empty[Strategy]

  private def useTeam(): Unit =
    program = Some { () =>
      outer match
        case None    => Team(teamStrategy, failA, failB)
        case Some(o) =>
          Steps.check(failB.isEmpty, "a nested team fails only worker a")
          Nested(teamStrategy, o, failA)
    }

  /** The team's fqn prefix: `main` or `main.team` when nested. */
  private def team: String = if outer.isDefined then "main.team" else "main"

  private def ints(port: String): Vector[(Tag, Int)] =
    run.valuesOf(port).map((t, v) => t -> v.asInstanceOf[Int])

  private def faultsOf(port: String): Vector[(Tag, Vector[Fault])] =
    run.valuesOf(port).map((t, v) => t -> v.asInstanceOf[Vector[Fault]])

  // Given

  Given("""a team of counting workers "a", "b", "c" under a supervisor with strategy {string}""") {
    (s: String) =>
      teamStrategy = strategy(s)
      useTeam()
  }

  Given("""worker {string} of the team throws at {durations}""") {
    (w: String, ds: Vector[Duration]) =>
      w match
        case "a" => failA = ds.toSet
        case "b" => failB = ds.toSet
        case _   => sys.error(s"only workers a and b can fail, not $w")
      useTeam()
  }

  Given("""the team is supervised by an outer supervisor with strategy {string}""") { (s: String) =>
    outer = Some(strategy(s))
    useTeam()
  }

  Given("""a counting worker "a" without a supervisor that throws at {duration}""") {
    (d: Duration) => program = Some(() => Lone(Set(d)))
  }

  Given(
    """a controller whose primary kicks a watched {duration} watchdog every 10 ms until {duration}, with a backup as fallback mode"""
  ) { (wd: Duration, hang: Duration) => program = Some(() => Controller(hang, wd)) }

  Given(
    """a controller whose primary kicks a watched {duration} watchdog every 10 ms until {duration} and records its lag, with a backup as fallback mode"""
  ) { (wd: Duration, hang: Duration) =>
    program = Some(() => Controller(hang, wd, recordLag = true))
  }

  Given("""the same controller whose primary's watchdog is not watched by the supervisor""") { () =>
    program = Some(() => WatchdogHost(supervised = true, watched = false))
  }

  Given("""the same controller whose supervisor resumes the primary on a watchdog expiry""") { () =>
    program = Some(() => WatchdogHost(supervised = true, watched = true, switch = false))
  }

  Given("""the same controller without a supervisor""") { () =>
    program = Some(() => WatchdogHost(supervised = false, watched = false))
  }

  Given("""a supervised reactor whose watchdog handler writes state, then throws""") { () =>
    program = Some(() => HandlerHost())
  }

  Given(
    """a sender that blocks {int} ms at 50 ms and a supervised receiver with a 10 ms deadline fault"""
  ) { (block: Int) =>
    bodyCost = Slow.cost(block.ms)
    program = Some(() => DeadlineHost())
  }

  Given(
    """a sender that blocks {int} ms at 50 ms and a supervised receiver with a plain 10 ms deadline"""
  ) { (block: Int) =>
    bodyCost = Slow.cost(block.ms)
    program = Some(() => PlainDeadlineHost())
  }

  Given(
    """a sender enclave that holds its only message, at 50 ms, until the receiver enclave, with maxwait {duration}, has shut down; the sink is supervised"""
  ) { (mw: Duration) => program = Some(() => ShutdownGatedHost(mw)) }

  Given(
    """a sender enclave that holds its only message, at 50 ms, until the receiver enclave, with maxwait {duration}, has begun 50 ms; the sink is supervised"""
  ) { (mw: Duration) => program = Some(() => GatedTardyHost(mw)) }

  Given(
    """a sender enclave that blocks {int} ms at 50 ms and a receiver enclave with maxwait {duration} whose sink is not supervised"""
  ) { (block: Int, mw: Duration) =>
    bodyCost = Slow.cost(block.ms)
    program = Some(() => BareTardyHost(mw))
  }

  Given(
    """a pool that creates a worker every 10 ms, deletes its declared child at 10 ms and throws at {duration}"""
  ) { (d: Duration) =>
    program = Some(() => InterplayPrograms.PoolHost(d))
  }

  Given("""a reactor that supervises one child twice and supervises a grandchild""") { () =>
    program = Some(() => Bad())
  }

  // Then: faults

  Then("""the team supervisor receives only a crash of worker {string} at {string}""") {
    (w: String, t: String) =>
      Steps.equal(faultsOf(s"$team.log"), Vector(tag(t) -> Vector(crash(s"$team.$w"))), "faults")
  }

  Then("""the failed reaction of worker {string} at {duration} recorded only the fault""") {
    (w: String, d: Duration) =>
      val r = s"$team.$w"
      val failed =
        run.trace.filter(e => e.reaction == s"$r.reaction_1" && e.tag == Tag(d.toNanos, 0))
      Steps.equal(failed.map(_.writes), Vector(Vector("!" -> crash(r))), s"trace of $r at $d")
  }

  Then("""the team supervisor receives faults at the tags {string}""") { (ts: String) =>
    val exp = ts.split(";").toVector.map(_.trim).filter(_.nonEmpty).map(tag)
    Steps.equal(faultsOf(s"$team.log").map(_._1), exp, "tags of the team's faults")
  }

  Then(
    """the outer supervisor receives only "too many restarts" of the team at {string}, with limit {int} within {duration}, after a crash of worker {string}"""
  ) { (t: String, n: Int, d: Duration, w: String) =>
    val f = Fault.TooManyRestarts("main.team", "main.team.sup", n, d, crash(s"main.team.$w"))
    Steps.equal(faultsOf("main.log"), Vector(tag(t) -> Vector(f)), "outer faults")
  }

  Then(
    """the outer supervisor receives only an escalation from the team supervisor at {string}, of a crash of worker {string}"""
  ) { (t: String, w: String) =>
    val f = Fault.Escalated("main.team", "main.team.sup", crash(s"main.team.$w"))
    Steps.equal(faultsOf("main.log"), Vector(tag(t) -> Vector(f)), "outer faults")
  }

  Then("""the run fails because of an unhandled fault that mentions {string}""") { (s: String) =>
    Steps.check(result.isEmpty, s"the run succeeded: ${result.map(_.finalTag)}")
    val text = failure.fold("")(errorText)
    Steps.check(text.contains(s), s"error does not mention '$s': $text")
  }

  // Then: outputs

  Then("""worker {string} outputs the counts {string}""") { (w: String, cs: String) =>
    Steps.equal(ints(s"$team.$w.out"), counts(cs), s"outputs of worker $w")
  }

  Then("""worker {string} outputs the values {string}""") { (w: String, vs: String) =>
    val exp = vs.split(",").toVector.map(_.trim.toInt)
    Steps.equal(ints(s"$team.$w.out").map(_._2), exp, s"values of worker $w")
  }

  Then("""the last counts of worker {string} are {string}""") { (w: String, cs: String) =>
    val exp = counts(cs)
    Steps.equal(ints(s"$team.$w.out").takeRight(exp.size), exp, s"last outputs of worker $w")
  }

  // Then: watchdogs

  Then("""the controller supervisor receives only a watchdog expiry of the primary at {string}""") {
    (t: String) =>
      val f = Fault.WatchdogExpired("main.p", "main.p.wd")
      Steps.equal(faultsOf("main.log"), Vector(tag(t) -> Vector(f)), "controller faults")
  }

  Then("""the controller outputs {string}""") { (cs: String) =>
    Steps.equal(ints("main.out"), counts(cs), "controller outputs")
  }

  Then(
    """the controller supervisor receives only watchdog expiries of the primary, exactly one unless a kick lagged more than 70 ms"""
  ) { () =>
    val faults = faultsOf("main.log").flatMap(_._2)
    val expired = Fault.WatchdogExpired("main.p", "main.p.wd")
    // A kick more than 70 ms (80 - 10) behind its tag lets the previous kick expire: correct
    // watchdog behaviour on a stalled machine, not an engine bug.
    val lags = run.valuesOf("main.p.lag").map(_._2.asInstanceOf[Long])
    if lags.forall(_ < 70.ms.toNanos) then
      Steps.equal(faults, Vector(expired), s"faults, lags $lags")
    else Steps.check(faults.nonEmpty && faults.forall(_ == expired), s"$faults, lags $lags")
  }

  Then("""the controller ends on the backup""") { () =>
    Steps.equal(ints("main.out").lastOption.map(_._2), Some(2), "last controller output")
  }

  Then("""no fault is reported and the controller never switches to the backup""") { () =>
    Steps.equal(faultsOf("main.log"), Vector.empty, "faults")
    Steps.check(ints("main.out").nonEmpty, "the controller output nothing")
    Steps.check(ints("main.out").forall(_._2 == 1), s"outputs: ${ints("main.out")}")
  }

  Then("""the supervisor receives only a crash of the watchdog handler at {string}""") {
    (t: String) =>
      val f = Fault.Crashed("main.h", "main.h.wd", "java.lang.IllegalStateException: handler")
      Steps.equal(faultsOf("main.log"), Vector(tag(t) -> Vector(f)), "faults")
  }

  Then("""the watchdog's reaction outputs {string}""") { (cs: String) =>
    Steps.equal(ints("main.h.out"), counts(cs), "outputs of the watchdog reaction")
  }

  // Then: deadlines

  Then(
    """the miss at 50 ms is a deadline fault at 50 ms microstep 1, the body did not run then, and each tick either ran or missed"""
  ) { () =>
    // The tick at 50 ms is 25 ms late (the cost of the sender at 50 ms).
    val log = faultsOf("main.log")
    val faults = log.flatMap(_._2)
    Steps.check(log.map(_._1).contains(Tag(50000000L, 1)), s"log: $log")
    Steps.check(
      faults.forall(_ == Fault.DeadlineMissed("main.r", "main.r.reaction_1")),
      s"faults: $faults"
    )
    val outs = ints("main.r.out")
    Steps.check(!outs.map(_._1).contains(Tag(50000000L, 0)), s"outputs: $outs")
    // A miss leaves the state as it was.
    Steps.equal(outs.map(_._2), (1 to outs.size).toVector, "counts of the receiver")
    Steps.equal(outs.size + faults.size, 4, s"ticks that ran or missed: $outs, $faults")
  }

  Then("""the deadline handler ran at 50 ms and no fault is reported""") { () =>
    Steps.check(ints("main.r.out").contains(Tag(50000000L, 0) -> -1), s"${ints("main.r.out")}")
    Steps.equal(faultsOf("main.log"), Vector.empty, "faults")
  }

  // Then: tardy

  Then(
    """the message of 50 ms is a tardy fault of the sink at the tag of its late delivery, where the sink processes it"""
  ) { () =>
    val at50 = Tag(50000000L, 0)
    Steps.equal(run.valuesOf("main.s.gated"), Vector(at50 -> true), "the gate opened")
    Steps.equal(
      run.valuesOf("main.r.waited"),
      Vector(Tag(100000000L, 0) -> true),
      "the message was posted"
    )
    val log = faultsOf("main.r.log")
    val faults = log.flatMap(_._2)
    val outs = run.valuesOf("main.r.k.out").map(_._1)
    val clue = s"log $log, sink outputs $outs"
    faults match
      case Vector(t: Fault.Tardy) =>
        Steps.equal((t.reactor, t.port, t.intended), ("main.r.k", "main.r.k.in", at50), clue)
        Steps.check(Ordering[Tag].lt(at50, t.actual), s"actual ${t.actual}")
        // The fault comes with the late value, at the tag of its late delivery.
        Steps.check(log.exists((g, fs) => g == t.actual && fs == Vector(t)), clue)
        Steps.check(
          outs.contains(t.actual),
          s"the late value is not processed at ${t.actual}: $clue"
        )
        Steps.check(!outs.contains(at50), s"a value was processed at 50 ms: $clue")
      case other => throw AssertionError(s"expected one Tardy fault: $other; $clue")
  }

  Then(
    """the message of 50 ms was sent after the receiver's last tag and is dropped without a fault"""
  ) { () =>
    val at50 = Tag(50000000L, 0)
    Steps.equal(run.valuesOf("main.s.gated"), Vector(at50 -> true), "the receiver shut down first")
    Steps.equal(run.valuesOf("main.r.k.out"), Vector.empty, "sink outputs")
    Steps.equal(faultsOf("main.r.log"), Vector.empty, "faults of the receiver")
  }

  Then("""the unsupervised sink counts every value it gets, in order, and nothing fails""") { () =>
    failure.foreach(e => throw AssertionError(s"the run failed: $e", e))
    val outs = run.valuesOf("main.r.k.out").map(_._2.asInstanceOf[Int])
    // A late value is delivered later, not lost and not an error; one after the last tag is
    // dropped (as LF drops messages after stop).
    Steps.check(outs.nonEmpty, "the sink got nothing")
    Steps.equal(outs, (1 to outs.size).toVector, "counts of the sink")
  }

  // Then: determinism and assembly

  Then("""for every deterministic supervision program, 4 workers give the trace of 1 worker""") {
    () =>
      deterministic.foreach { (name, make) =>
        val cfg = RunConfig(fast = true, timeout = Some(75.ms))
        val one = family.runSync(make(), cfg)
        val four = family.runSync(make(), cfg.copy(workers = 4))
        Steps.equal(four.trace, one.trace, s"trace of $name")
      }
  }

  Then("""assembly fails with {string} and {string}""") { (a: String, b: String) =>
    val errs = failure match
      case Some(e: AssemblyError) => e.errors
      case other                  =>
        try
          Assembly.of(program.get())
          Vector(s"no assembly error, run: $other")
        catch case e: AssemblyError => e.errors
    Steps.check(errs.exists(_.contains(a)), s"no '$a' in $errs")
    Steps.check(errs.exists(_.contains(b)), s"no '$b' in $errs")
  }

  // Then: restart restores the declared structure

  Then("""the pool supervisor receives only a crash of the pool's second reaction at {string}""") {
    (t: String) =>
      val f =
        Fault.Crashed("main.pool", "main.pool.reaction_2", "java.lang.IllegalStateException: pool")
      Steps.equal(faultsOf("main.log"), Vector(tag(t) -> Vector(f)), "pool faults")
  }

  Then("""pool child {string} outputs {string}""") { (c: String, cs: String) =>
    Steps.equal(ints(s"main.pool.$c.out"), counts(cs), s"outputs of $c")
  }

  Then("""the pool shuts down {string}""") { (s: String) =>
    val exp = s.split(";").toVector.map(_.trim).filter(_.nonEmpty).map { p =>
      p.split(" at ", 2) match
        case Array(c, t) => tag(t) -> s"main.pool.$c.reaction_3"
        case _           => sys.error(s"bad shutdown $p")
    }
    val got = run.trace.filter(_.reaction.endsWith("reaction_3")).map(e => e.tag -> e.reaction)
    Steps.equal(got, exp, "shutdown reactions")
  }
