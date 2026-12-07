package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

import java.util.concurrent.{Callable, Executors, TimeUnit}

/** Programs of `features/015-enclaves`. */
object EnclaveSteps:

  final class ESrc(period: Duration) extends Reactor:
    val t = timer(Duration.Zero, period)
    val n = state(0)
    val out = output[Int]
    reaction(t).effects(out) {
      n.update(_ + 1)
      out.set(n.get)
    }

  final class ESnk extends Reactor:
    val in = input[Int]
    val seen = output[Int]
    reaction(in).effects(seen)(seen.set(in.get))

  /** A 100 ms source and a sink; each may be an enclave. */
  final class Pair(srcEnclave: Boolean, snkEnclave: Boolean, after: Option[Duration])
      extends Reactor:
    val s = if srcEnclave then enclave(ESrc(100.ms)) else child(ESrc(100.ms))
    val k = if snkEnclave then enclave(ESnk()) else child(ESnk())
    after.fold(connect(s.out, k.in))(d => connect(s.out, k.in, d))

  final class Stopper(at: Duration) extends Reactor:
    val t = timer(at)
    val stopped = output[Long]
    reaction(t)(requestStop())
    reaction(shutdown).effects(stopped)(stopped.set(tag.microstep))

  /** Counts 1 ms timer ticks; reports the count at shutdown. */
  final class Runner extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val n = state(0)
    val ticks = output[Int]
    reaction(t)(n.update(_ + 1))
    reaction(shutdown).effects(ticks)(ticks.set(n.get))

  /** A stopper at 50 ms and a free-running 1 ms runner; both enclaves or both children. */
  final class StopAndRun(enclaves: Boolean) extends Reactor:
    val s = if enclaves then enclave(Stopper(50.ms)) else child(Stopper(50.ms))
    val f = if enclaves then enclave(Runner()) else child(Runner())

  final class TwoStoppers extends Reactor:
    val s1 = enclave(Stopper(500.ms))
    val s2 = enclave(Stopper(50.ms))

  final class Ping extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(startup).effects(out)(out.set(0))
    reaction(in).effects(out)(if in.get < 3 then out.set(in.get + 1))

  /** Two ping enclaves in a cycle with 10 ms delays, and an unconnected sink enclave. */
  final class Cycle(withSink: Boolean) extends Reactor:
    val a = enclave(Ping())
    val b = Option.when(withSink)(enclaveNamed("b", ESnk()))
    val c = enclave(Ping())
    connect(a.out, c.in, 10.ms)
    connect(c.out, a.in, 10.ms)

  final class Src5 extends Reactor:
    val t = timer(Duration.Zero, 5.ms)
    val n = state(0)
    val out = output[Int]
    reaction(t).effects(out) {
      n.update(_ + 1)
      out.set(n.get)
    }

  /** A 5 ms source and a sink enclave, and the ping cycle: coordination races. */
  final class Busy extends Reactor:
    val s = enclave(Src5())
    val k = enclave(ESnk())
    val a = enclave(Ping())
    val c = enclave(Ping())
    connect(a.out, c.in, 10.ms)
    connect(c.out, a.in, 10.ms)
    connect(s.out, k.in)

  final class Echo extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(in).effects(out)(out.set(in.get))

  final class ZeroCycle extends Reactor:
    val a = enclave(Echo())
    val b = enclave(Echo())
    connect(a.out, b.in)
    connect(b.out, a.in)

  final class Trespass extends Reactor:
    val k = enclave(ESnk())
    reaction(startup).effects(k.in)(k.in.set(1))

  final class Src100 extends Reactor:
    val t = timer(Duration.Zero, 100.ms)
    val out = output[Int]
    reaction(t).effects(out)(out.set(1))

  final class Quiet extends Reactor:
    val in = input[Int]
    reaction(in)(())

  final class Waiting extends Reactor:
    val s = enclave(Src100())
    val k = enclave(Quiet())
    connect(s.out, k.in)

  /** CPU time (ns) of application threads: JIT and GC threads are left out. */
  def appCpu(): Map[Long, Long] =
    val mx = java.lang.management.ManagementFactory.getThreadMXBean
    mx.getAllThreadIds.toVector
      .flatMap(id => Option(mx.getThreadInfo(id)).map(id -> _.getThreadName))
      .filterNot((_, n) =>
        n.startsWith("C1 ") || n.startsWith("C2 ") || n.startsWith("GC ") ||
          n.startsWith("G1 ") || n.contains("Compiler")
      )
      .map((id, _) => id -> mx.getThreadCpuTime(id))
      .filter(_._2 >= 0)
      .toMap

/** Steps of `features/015-enclaves`. */
trait EnclaveSteps extends World:
  import EnclaveSteps.*

  private val fast = RunConfig(fast = true, timeout = Some(1.sec))
  private def ms(n: Long) = Tag(n * 1000000L, 0)
  private def seen(r: RunResult) = r.valuesOf("main.k.seen")

  /** Runs `make` `n` times, at most 8 at a time on daemon threads (a livelock fails instead of
    * hanging the JVM); returns each run's result of `f`.
    */
  private def parallel[A](n: Int)(f: () => A): Vector[A] =
    val pool = Executors.newFixedThreadPool(
      8,
      r =>
        val t = Thread(r)
        t.setDaemon(true)
        t
    )
    try
      val fs = (1 to n).toVector.map(_ => pool.submit((() => f()): Callable[A]))
      fs.map(_.get(60, TimeUnit.SECONDS))
    finally
      val _ = pool.shutdownNow()

  Then(
    """the sink sees 11 values, and the same tags and values with the source an enclave, the sink an enclave, or both"""
  ) { () =>
    val ref = seen(family.runSync(Pair(false, false, None), fast))
    Steps.equal(ref.size, 11, "values without enclaves")
    for (s, k) <- Vector((true, false), (false, true), (true, true)) do
      Steps.equal(seen(family.runSync(Pair(s, k, None), fast)), ref, s"source $s, sink $k")
  }

  Then("""across enclaves, a connection after 50 ms delivers at 50 ms and 150 ms""") { () =>
    val d = seen(family.runSync(Pair(true, false, Some(50.ms)), fast))
    Steps.equal(d.take(2), Vector(ms(50) -> 1, ms(150) -> 2), "after 50 ms")
  }

  Then(
    """across enclaves, a connection after 0 delivers one microstep later, at 0 ms microstep 1 and 100 ms microstep 1"""
  ) { () =>
    val z = seen(family.runSync(Pair(false, true, Some(Duration.Zero)), fast))
    Steps.equal(z.take(2), Vector(Tag(0, 1) -> 1, Tag(100000000L, 1) -> 2), "after 0")
  }

  Then(
    """with both enclaves and a 10 ms delay, real time gives the values and tags of fast mode without enclaves"""
  ) { () =>
    val ref = seen(
      family.runSync(
        Pair(false, false, Some(10.ms)),
        RunConfig(fast = true, timeout = Some(300.ms))
      )
    )
    val rt = seen(family.runSync(Pair(true, true, Some(10.ms)), RunConfig(timeout = Some(300.ms))))
    Steps.equal(rt, ref, "real time with enclaves")
  }

  Given(
    """a stopper enclave that requests stop at 50 ms and a free-running enclave with a 1 ms timer"""
  ) { () => program = Some(() => StopAndRun(enclaves = true)) }

  private def stopRuns(cfg: RunConfig) =
    parallel(40)(() => family.runSync(StopAndRun(enclaves = true), cfg).trace.map(_.toString))

  Then(
    """in fast mode, 40 runs, 8 at a time, all stop at 50 ms microstep 1 with one trace, the trace without enclaves"""
  ) { () =>
    val cfg = RunConfig(fast = true, timeout = Some(1.sec))
    val twin = family.runSync(StopAndRun(enclaves = false), cfg)
    Steps.equal(twin.finalTag, Tag(50000000L, 1), "final tag without enclaves")
    Steps.equal(twin.valuesOf("main.f.ticks").map(_._2), Vector(51), "ticks without enclaves")
    val ref = twin.trace.map(_.toString)
    stopRuns(cfg).zipWithIndex.foreach((r, i) => Steps.equal(r, ref, s"run $i"))
  }

  Then(
    """in fast mode with stop lookahead 10 ms, 40 runs, 8 at a time, all stop at 60 ms microstep 0 with one trace"""
  ) { () =>
    val cfg = RunConfig(fast = true, timeout = Some(1.sec), stopLookahead = 10.ms)
    val one = family.runSync(StopAndRun(enclaves = true), cfg)
    Steps.equal(one.finalTag, Tag(60000000L, 0), "final tag")
    Steps.equal(one.valuesOf("main.f.ticks").map(_._2), Vector(61), "ticks")
    val ref = one.trace.map(_.toString)
    stopRuns(cfg).zipWithIndex.foreach((r, i) => Steps.equal(r, ref, s"run $i"))
  }

  Given("""two enclaves that request stop at 500 ms and at 50 ms""") { () =>
    program = Some(() => TwoStoppers())
  }

  Then("""both enclaves stop at 50 ms microstep 1, and so does the program""") { () =>
    val at = Tag(50000000L, 1)
    Steps.equal(run.finalTag, at, "final tag")
    Steps.equal(run.valuesOf("main.s1.stopped").map(_._1), Vector(at), "shutdown of s1")
    Steps.equal(run.valuesOf("main.s2.stopped").map(_._1), Vector(at), "shutdown of s2")
  }

  Given("""two ping enclaves in a cycle with 10 ms delays, and a sink enclave""") { () =>
    program = Some(() => Cycle(withSink = true))
  }

  When("""the enclave program runs in fast mode with timeout 1 s""") { () => runProgram(fast) }

  Then("""the first ping enclave outputs at 0 ms, 10 ms, 20 ms and 30 ms""") { () =>
    Steps.equal(
      run.valuesOf("main.a.out").map(_._1),
      Vector(ms(0), ms(10), ms(20), ms(30)),
      "tags of a.out"
    )
  }

  Then(
    """100 runs of the ping cycle and of the source and sink enclaves, 8 at a time, give the trace of one run"""
  ) { () =>
    def traces() =
      (
        family.runSync(Cycle(withSink = false), fast).trace.map(_.toString),
        family.runSync(Pair(true, true, None), fast).trace.map(_.toString)
      )
    val ref = traces()
    parallel(100)(traces).zipWithIndex.foreach((r, i) => Steps.equal(r, ref, s"run $i"))
  }

  Then(
    """100 runs of four enclaves with a 5 ms source, a sink and a ping cycle, 8 at a time, give the trace of one run"""
  ) { () =>
    val cfg = RunConfig(fast = true, timeout = Some(30.ms))
    val ref = parallel(1)(() => family.runSync(Busy(), cfg).trace).head
    parallel(100)(() => family.runSync(Busy(), cfg).trace).zipWithIndex.foreach { (t, i) =>
      Steps.equal(t, ref, s"run $i")
    }
  }

  Given("""two echo enclaves connected both ways without delay""") { () =>
    program = Some(() => ZeroCycle())
  }

  Given("""a reaction that writes the input port of a sink enclave directly""") { () =>
    program = Some(() => Trespass())
  }

  Then("""assembly fails with an enclave error that mentions {string}""") { (s: String) =>
    failure match
      case Some(e: AssemblyError) => Steps.check(e.getMessage.contains(s), e.getMessage)
      case other                  => throw AssertionError(s"no assembly error: $other")
  }

  Then(
    """a 1 s real-time run of a 100 ms source enclave and an idle sink enclave uses less than 100 ms of CPU"""
  ) { () =>
    // Busy-waiting used 2.8 to 7.9 s of CPU; waiting on wakes uses 9 to 13 ms (2026-12-06, both
    // families). Only application threads count: JIT and GC threads reached 1.1 s under
    // full-suite load.
    val _ = family.runSync(Waiting(), RunConfig(timeout = Some(200.ms))) // warm-up (JIT)
    val cpu0 = appCpu()
    val _ = family.runSync(Waiting(), RunConfig(timeout = Some(1.sec)))
    val cpuMs = appCpu().map((id, t) => t - cpu0.getOrElse(id, 0L)).sum / 1_000_000
    Steps.check(cpuMs < 100, s"$cpuMs ms of CPU in a 1 s run")
  }

  Given(
    """a sender enclave that blocks 80 ms at 50 ms and a supervised receiver enclave with {string}"""
  ) { (mw: String) =>
    val maxwait = mw match
      case "no maxwait" => None
      case s            => Some(Steps.duration(s.stripPrefix("maxwait ")))
    program = Some(() => SupervisionPrograms.TardyHost(80, maxwait))
  }

  Then("""the receiver gets every message at its own tag: 0 ms, 50 ms, 100 ms and 150 ms""") { () =>
    Steps.equal(
      run.valuesOf("main.r.k.out").map(_._1),
      Vector(ms(0), ms(50), ms(100), ms(150)),
      "tags of the receiver"
    )
  }

  Then("""no message is late""") { () =>
    Steps.equal(run.valuesOf("main.r.log"), Vector.empty, "faults of the receiver")
  }

  Then("""the sink gets the value 0 at a tag of 100 ms or later, after its 1 ms timer ran""") {
    () =>
      val got = run.valuesOf("main.sink.checked")
      Steps.check(got.size == 1, s"inputs of the sink: $got")
      val (t, checked) = got.head
      // `~>`: the tag comes from physical time at delivery, after the 100 ms sleep of the sender.
      Steps.check(t.time >= 100.ms.toNanos && t.time < 1.sec.toNanos, s"tag $t")
      Steps.equal(checked, true, "the 1 ms timer ran before the input (else LF: stalled)")
  }

  Then(
    """every tick of the main enclave from 0 ms to 1000 ms meets its deadline, and the print reactor gets 42 at 500 ms or later"""
  ) { () =>
    Steps.equal(
      run.valuesOf("main.tick"),
      (0 to 10).toVector.map(k => ms(100L * k) -> true),
      "ticks (false: deadline violated)"
    )
    val got = run.valuesOf("main.print.got")
    Steps.check(got.nonEmpty && got.forall(_._2 == 42), s"print got $got")
    Steps.check(got.head._1.time >= 500.ms.toNanos, s"print got $got")
  }
