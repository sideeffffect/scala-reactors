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
