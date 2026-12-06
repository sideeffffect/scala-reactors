package reactors

import munit.ScalaCheckSuite
import org.scalacheck.Gen
import org.scalacheck.Prop.forAll
import reactors.RandomNetworks.{*, given}

/** Behaviour every runtime module must have. Each runtime's tests extend it with a blocking
  * `runSync`. Cross-runtime trace equality on the LF conformance programs is in `crosscheck`.
  */
abstract class RuntimeContract extends ScalaCheckSuite:

  /** Runs `main` to the end and returns the result, or throws the run's error. */
  def runSync(main: Reactor, cfg: RunConfig): RunResult

  /** Starts `main`, calls `drive(schedule, stop)` on this thread, then waits for the result. */
  def startSync(main: Reactor, cfg: RunConfig)(
      drive: ((Action[Any], Any) => Unit, () => Unit) => Unit
  ): RunResult

  override def scalaCheckTestParameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(100).withMaxSize(8)

  private val timeout = 40.ms
  private val fast = RunConfig(fast = true, timeout = Some(timeout))

  test("contract: random networks equal the reference simulator"):
    forAll(genNet()) { spec =>
      val r = runSync(RNet(spec), fast)
      val (got, exp) = (fired(r.trace, "main", spec), expected(spec, timeout.toNanos))
      exp.keys.toVector.sorted.foreach(j => assertEquals(got(j), exp(j), s"n$j in $spec"))
    }

  test("contract: parallel workers give the same trace as one worker"):
    forAll(genNet(), Gen.oneOf(2, 4, 8)) { (spec, w) =>
      val seq = runSync(RNet(spec), fast)
      val par = runSync(RNet(spec), fast.copy(workers = w))
      assertEquals(par.trace, seq.trace, spec.toString)
    }

  test("contract: real time gives the tags and values of fast mode"):
    val cfg = RunConfig(timeout = Some(30.ms))
    val rt = runSync(Pipeline(Some(5.ms)), cfg)
    val fa = runSync(Pipeline(Some(5.ms)), cfg.copy(fast = true))
    assertEquals(rt.trace, fa.trace)
    assertEquals(rt.finalTag, fa.finalTag)

  test("contract: enclaves in parallel repeated runs give one trace (coordination races)"):
    final class Src extends Reactor:
      val t = timer(Duration.Zero, 5.ms)
      val n = state(0)
      val out = output[Int]
      reaction(t).effects(out) {
        n.update(_ + 1)
        out.set(n.get)
      }
    final class Ping extends Reactor:
      val in = input[Int]
      val out = output[Int]
      reaction(startup).effects(out)(out.set(0))
      reaction(in).effects(out)(if in.get < 3 then out.set(in.get + 1))
    final class Snk extends Reactor:
      val in = input[Int]
      val seen = output[Int]
      reaction(in).effects(seen)(seen.set(in.get))
    final class Top extends Reactor:
      val s = enclave(Src())
      val k = enclave(Snk())
      val a = enclave(Ping())
      val c = enclave(Ping())
      connect(a.out, c.in, 10.ms)
      connect(c.out, a.in, 10.ms)
      connect(s.out, k.in)
    val cfg = RunConfig(fast = true, timeout = Some(30.ms))
    // Daemon threads and timeouts: a livelock fails the test instead of hanging the JVM.
    val pool = java.util.concurrent.Executors.newFixedThreadPool(
      8,
      r =>
        val t = Thread(r)
        t.setDaemon(true)
        t
    )
    def trace() = pool.submit(() => runSync(Top(), cfg).trace)
    try
      val ref = trace().get(60, java.util.concurrent.TimeUnit.SECONDS)
      val runs = (1 to 100).map(_ => trace())
      runs.foreach(f => assertEquals(f.get(60, java.util.concurrent.TimeUnit.SECONDS), ref))
    finally pool.shutdownNow()

  test("contract: an enclave that waits for its upstream does not busy-wait"):
    final class Src extends Reactor:
      val t = timer(Duration.Zero, 100.ms)
      val out = output[Int]
      reaction(t).effects(out)(out.set(1))
    final class Snk extends Reactor:
      val in = input[Int]
      reaction(in)(())
    final class Top extends Reactor:
      val s = enclave(Src())
      val k = enclave(Snk())
      connect(s.out, k.in)
    // CPU of application threads only: process CPU also counts JIT and GC threads, which reached
    // 1.1 s in this 1 s run under full-suite load (no busy-wait).
    val mx = java.lang.management.ManagementFactory.getThreadMXBean
    def appCpu(): Map[Long, Long] =
      mx.getAllThreadIds.toVector
        .flatMap(id => Option(mx.getThreadInfo(id)).map(id -> _.getThreadName))
        .filterNot((_, n) =>
          n.startsWith("C1 ") || n.startsWith("C2 ") || n.startsWith("GC ") ||
            n.startsWith("G1 ") || n.contains("Compiler")
        )
        .map((id, _) => id -> mx.getThreadCpuTime(id))
        .filter(_._2 >= 0)
        .toMap
    val _ = runSync(Top(), RunConfig(timeout = Some(200.ms))) // warm-up (JIT)
    val cpu0 = appCpu()
    val _ = runSync(Top(), RunConfig(timeout = Some(1.sec)))
    // Busy-waiting used 2.8 to 7.9 s of CPU here; waiting on wakes uses well under 0.5 s.
    val cpuMs = appCpu().map((id, t) => t - cpu0.getOrElse(id, 0L)).sum / 1_000_000
    assert(cpuMs < 1000, s"$cpuMs ms of CPU in a 1 s run")

  test("contract: a failing reaction fails the run"):
    final class Boom extends Reactor:
      reaction(startup)(throw IllegalStateException("boom"))
    val e = intercept[ReactorError](runSync(Boom(), fast))
    assert(e.getMessage.contains("boom"), e.getMessage)

  test("contract: physical actions from outside, then stop"):
    final class Phys extends Reactor:
      val a = physicalAction[Int]()
      val out = output[Int]
      reaction(a).effects(out)(out.set(a.get))
    val p = Phys()
    val r = startSync(p, RunConfig(keepalive = true, timeout = Some(5.sec))) { (schedule, stop) =>
      Thread.sleep(20)
      schedule(p.a.asInstanceOf[Action[Any]], 1)
      Thread.sleep(20)
      schedule(p.a.asInstanceOf[Action[Any]], 2)
      Thread.sleep(20)
      stop()
    }
    assertEquals(r.valuesOf("main.out").map(_._2), Vector(1, 2))
    assert(r.finalTag.time < 5.sec.toNanos, r.finalTag.toString)
