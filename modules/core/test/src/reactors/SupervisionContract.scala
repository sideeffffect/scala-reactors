package reactors

import reactors.SupervisionPrograms.*

/** Supervision on one runtime: faults are logical events at defined tags. */
abstract class SupervisionContract extends munit.FunSuite:

  /** Runs `main` to the end and returns the result, or throws the run's error. */
  def runSync(main: Reactor, cfg: RunConfig): RunResult

  private val fast = RunConfig(fast = true, timeout = Some(45.ms))
  private def at(ms: Int, micro: Int = 0) = Tag(ms.toLong * 1000000L, micro)
  private def crash(r: String) =
    Fault.Crashed(r, s"$r.reaction_1", "java.lang.IllegalStateException: boom")
  private def ints(r: RunResult, port: String) =
    r.valuesOf(port).map((t, v) => t -> v.asInstanceOf[Int])

  test("supervision: an exception is a fault at the next microstep; the reaction has no effects"):
    val r =
      runSync(Team(Strategy.oneForOne.otherwise(Directive.Resume), Set(20.ms), Set.empty), fast)
    assertEquals(r.valuesOf("main.log"), Vector(at(20, 1) -> Vector(crash("main.a"))))
    val failed = r.trace.filter(e => e.reaction == "main.a.reaction_1" && e.tag == at(20))
    assertEquals(failed.map(_.writes), Vector(Vector("!" -> crash("main.a"))))
    // Resume: the failed reaction's state update is lost, the state is kept.
    assertEquals(ints(r, "main.a.out"), Vector(at(0) -> 1, at(10) -> 2, at(30) -> 3, at(40) -> 4))

  test("supervision: restart resets state, timers and startup at the next microstep"):
    val r = runSync(Team(Strategy.oneForOne, Set(20.ms), Set.empty), fast)
    assertEquals(
      ints(r, "main.a.out"),
      Vector(at(0) -> 1, at(10) -> 2, at(20, 1) -> 1, at(30) -> 2, at(40) -> 3)
    )
    assertEquals(ints(r, "main.b.out").map(_._2), Vector(1, 2, 3, 4, 5))

  test("supervision: one-for-all restarts all children, rest-for-one the later ones"):
    val all = runSync(Team(Strategy.oneForAll, Set.empty, Set(20.ms)), fast)
    val rest = runSync(Team(Strategy.restForOne, Set.empty, Set(20.ms)), fast)
    val one = runSync(Team(Strategy.oneForOne, Set.empty, Set(20.ms)), fast)
    val restarted = Vector(at(0) -> 1, at(10) -> 2, at(20, 1) -> 1, at(30) -> 2, at(40) -> 3)
    val untouched = Vector(at(0) -> 1, at(10) -> 2, at(20) -> 3, at(30) -> 4, at(40) -> 5)
    // Siblings already ran at the fault's tag; they restart one microstep later.
    val sibling =
      Vector(at(0) -> 1, at(10) -> 2, at(20) -> 3, at(20, 1) -> 1, at(30) -> 2, at(40) -> 3)
    assertEquals(ints(all, "main.a.out"), sibling)
    assertEquals(ints(all, "main.c.out"), sibling)
    assertEquals(ints(rest, "main.a.out"), untouched)
    assertEquals(ints(rest, "main.c.out"), sibling)
    assertEquals(ints(one, "main.a.out"), untouched)
    assertEquals(ints(one, "main.c.out"), untouched)
    assertEquals(ints(one, "main.b.out"), restarted)

  test("supervision: stop ends a child; the others go on"):
    val r = runSync(Team(Strategy.oneForOne.otherwise(Directive.Stop), Set(20.ms), Set.empty), fast)
    assertEquals(ints(r, "main.a.out"), Vector(at(0) -> 1, at(10) -> 2))
    assertEquals(ints(r, "main.b.out").size, 5)

  test("supervision: restartAfter keeps the child stopped until fault time + delay"):
    val r = runSync(Team(Strategy.oneForOne.restartAfter(15.ms), Set(20.ms), Set.empty), fast)
    assertEquals(ints(r, "main.a.out"), Vector(at(0) -> 1, at(10) -> 2, at(35) -> 1, at(45) -> 2))

  test("supervision: restart intensity in logical time escalates TooManyRestarts"):
    val cfg = fast.copy(timeout = Some(75.ms))
    val r = runSync(
      Nested(Strategy.oneForOne.intensity(2, 100.ms), Strategy.oneForOne, Set(20.ms, 40.ms, 60.ms)),
      cfg
    )
    val inner = r.valuesOf("main.team.log").map(_._1)
    // The third fault's event at (60 ms, 1) is lost: the outer supervisor restarts the team there.
    assertEquals(inner, Vector(at(20, 1), at(40, 1)))
    val outer = r.valuesOf("main.log")
    assertEquals(
      outer,
      Vector(
        at(60, 1) -> Vector(
          Fault.TooManyRestarts("main.team", "main.team.sup", 2, 100.ms, crash("main.team.a"))
        )
      )
    )
    // The outer supervisor restarted the whole team at (60 ms, 1): all counters start again.
    assertEquals(ints(r, "main.team.b.out").takeRight(2), Vector(at(60, 1) -> 1, at(70) -> 2))

  test("supervision: escalate passes the fault up; unsupervised escalation fails the run"):
    val r = runSync(
      Nested(Strategy.oneForOne.otherwise(Directive.Escalate), Strategy.oneForOne, Set(20.ms)),
      fast
    )
    assertEquals(
      r.valuesOf("main.log"),
      Vector(
        at(20, 1) -> Vector(Fault.Escalated("main.team", "main.team.sup", crash("main.team.a")))
      )
    )
    val err = intercept[Throwable](
      runSync(Team(Strategy.oneForOne.otherwise(Directive.Escalate), Set(20.ms), Set.empty), fast)
    )
    assert(clue(errorText(err)).contains("unsupervised fault"))

  test("supervision: watchdog expiry switches to the fallback mode"):
    val r = runSync(Controller(30.ms), fast.copy(timeout = Some(70.ms)))
    assertEquals(
      r.valuesOf("main.log"),
      Vector(at(45, 1) -> Vector(Fault.WatchdogExpired("main.p", "main.p.wd")))
    )
    assertEquals(
      ints(r, "main.out"),
      Vector(at(0) -> 1, at(10) -> 1, at(20) -> 1, at(50) -> 2, at(60) -> 2, at(70) -> 2)
    )

  test("supervision: watchdog expiry in real time switches to the fallback mode"):
    // Physical expiry: a wide margin (80 ms watchdog, 10 ms kicks) against CPU load.
    val r = runSync(Controller(30.ms, 80.ms, recordLag = true), RunConfig(timeout = Some(250.ms)))
    val faults = r.valuesOf("main.log").flatMap(_._2.asInstanceOf[Vector[Fault]])
    val expired = Fault.WatchdogExpired("main.p", "main.p.wd")
    // A kick more than 70 ms (80 - 10) behind its tag lets the previous kick expire: correct
    // watchdog behaviour on a stalled machine (seen under full-suite load), not an engine bug.
    val lags = r.valuesOf("main.p.lag").map(_._2.asInstanceOf[Long])
    if lags.forall(_ < 70.ms.toNanos) then assertEquals(faults, Vector(expired), lags)
    else assert(faults.nonEmpty && faults.forall(_ == expired), (faults, lags))
    assertEquals(ints(r, "main.out").last._2, 2)

  test("supervision: a failing watchdog handler is a fault; its writes are lost"):
    val r = runSync(HandlerHost(), fast)
    assertEquals(
      r.valuesOf("main.log"),
      Vector(
        at(5, 1) -> Vector(
          Fault.Crashed("main.h", "main.h.wd", "java.lang.IllegalStateException: handler")
        )
      )
    )
    assertEquals(ints(r, "main.h.out"), Vector(at(5) -> 0))

  test("supervision: a missed deadlineFault is a fault and the body does not run"):
    // Real time: the tick at 50 ms is 25 ms late. Under CPU load other ticks may miss too.
    val r = runSync(DeadlineHost(25), RunConfig(timeout = Some(160.ms)))
    val log = r.valuesOf("main.log")
    val faults = log.flatMap(_._2.asInstanceOf[Vector[Fault]])
    assert(log.map(_._1).contains(at(50, 1)), log)
    assert(faults.forall(_ == Fault.DeadlineMissed("main.r", "main.r.reaction_1")), faults)
    val outs = ints(r, "main.r.out")
    assert(!outs.map(_._1).contains(at(50)), outs)
    assertEquals(outs.map(_._2), (1 to outs.size).toVector) // a miss leaves the state as it was
    assertEquals(outs.size + faults.size, 4)

  test("supervision: with maxwait a late message is a Tardy fault at the next microstep"):
    // The sender blocks 80 ms at 50 ms; the receiver goes on at 70 ms. On a cold JVM other
    // messages may be late too.
    val r = runSync(TardyHost(80, Some(20.ms)), RunConfig(timeout = Some(200.ms)))
    val log = r.valuesOf("main.r.log")
    val faults = log.flatMap(_._2.asInstanceOf[Vector[Fault]])
    assert(faults.forall(_.kind == FaultKind.Tardy), faults)
    val late = faults.collect { case t: Fault.Tardy if t.intended == at(50) => t }
    val outs = r.valuesOf("main.r.k.out").map(_._1)
    val sent50 = r.valuesOf("main.s.sent").collectFirst { case (t, l: Long) if t == at(50) => l }
    val lag50 = r.valuesOf("main.r.lag").collectFirst { case (t, l: Long) if t == at(50) => l }
    val clue = (log, outs, sent50, lag50)
    // Each outcome is checked from the run itself; real time decides which one happens.
    if late.nonEmpty then
      assertEquals(late.map(t => (t.reactor, t.port)), Vector(("main.r.k", "main.r.k.in")), clue)
      val actual = late.head.actual
      assert(Ordering[Tag].lt(at(50), actual), actual)
      // Faults come one microstep after the receiver's tag, with the first late message (late
      // messages of one drain pile up at later microsteps).
      assert(
        log.exists((t, fs) => t == actual && fs.asInstanceOf[Vector[Fault]].contains(late.head)),
        log
      )
      // The late value is processed at `actual`.
      assert(outs.contains(actual), clue)
    else if !outs.contains(at(50)) then
      // Neither on time nor tardy: only legal if it arrived after the receiver's last tag (it
      // starts 200 ms no earlier than physical 200 ms), like LF drops messages after stop. Seen
      // once under full-suite load. 1 ms: `sent` is read just before the send.
      assert(sent50.exists(_ >= 199.ms.toNanos), clue)
    else
      // On time: the receiver began 50 ms only after the message came (`lag` is read when its
      // tick starts, after the begin; 1 ms as above).
      assert(sent50.zip(lag50).exists((s, l) => s <= 51.ms.toNanos + l), clue)

  test("supervision: a message after the receiver's last tag is dropped without a fault"):
    // The sender sends tag 50 at physical >= 250 ms; the receiver stops at 120 ms.
    val r = runSync(TardyHost(200, Some(20.ms)), RunConfig(timeout = Some(120.ms)))
    val sent50 = r.valuesOf("main.s.sent").collectFirst { case (t, l: Long) if t == at(50) => l }
    assert(sent50.exists(_ >= 250.ms.toNanos), sent50)
    assert(!r.valuesOf("main.r.k.out").exists(_._1.time == at(50).time), r.trace)
    val faults = r.valuesOf("main.r.log").flatMap(_._2.asInstanceOf[Vector[Fault]])
    assert(!faults.exists { case t: Fault.Tardy => t.intended == at(50); case _ => false }, faults)

  test("supervision: without maxwait the receiver waits; nothing is tardy"):
    val r = runSync(TardyHost(80, None), RunConfig(timeout = Some(160.ms)))
    assertEquals(r.valuesOf("main.r.log"), Vector.empty)
    assertEquals(r.valuesOf("main.r.k.out").map(_._1), Vector(at(0), at(50), at(100), at(150)))
    // Fast mode ignores maxwait.
    val f = runSync(TardyHost(80, Some(5.ms)), RunConfig(fast = true, timeout = Some(160.ms)))
    assertEquals(f.valuesOf("main.r.log"), Vector.empty)

  test("supervision: traces do not depend on the worker count"):
    deterministic.foreach { (name, make) =>
      val one = runSync(make(), fast.copy(timeout = Some(75.ms)))
      val four = runSync(make(), fast.copy(timeout = Some(75.ms), workers = 4))
      assertEquals(four.trace, one.trace, name)
    }

  test("supervision: assembly rejects bad supervisors"):
    final class Bad extends Reactor:
      val a = child(Worker(Set.empty))
      val x = child(Team(Strategy.oneForOne, Set.empty, Set.empty))
      val s1 = supervise(a)
      val s2 = supervise(a, x.a)
    val err = intercept[AssemblyError](Assembly.of(Bad()))
    assert(err.errors.exists(_.contains("two supervisors")), err.errors)
    assert(err.errors.exists(_.contains("is not a child of")), err.errors)

  private def errorText(t: Throwable): String =
    Iterator.iterate(t)(_.getCause).takeWhile(_ != null).map(_.toString).mkString(" / ")
