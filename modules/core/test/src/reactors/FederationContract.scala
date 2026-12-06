package reactors

import munit.FunSuite

/** Federation programs used by the contract and the transport tests. */
object FedPrograms:

  final class Source(period: Duration, upto: Int, stopAt: Int = 0) extends Reactor:
    val t = timer(Duration.Zero, period)
    val n = state(0)
    val out = output[Int]
    reaction(t).effects(out) {
      n.update(_ + 1)
      if n.get <= upto then out.set(n.get)
      if n.get == stopAt then requestStop()
    }

  final class Relay extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(in).effects(out)(out.set(in.get * 10))

  /** Records inputs in `seen`, tardy inputs (intended tag, relative ms) in `late`; ticks locally.
    */
  final class FedSink(tick: Duration) extends Reactor:
    val in = input[Int]
    val local = timer(Duration.Zero, tick)
    val seen = output[Int]
    val late = output[Long]
    val ticks = output[Long]
    reaction(local).effects(ticks)(ticks.set(elapsed.toNanos / 1000000L))
    reaction(in)
      .effects(seen, late)(seen.set(in.get))
      .tardy(late.set(intendedTag(in).get.relativeTo(startTime).time / 1000000L))

  /** Source -> Relay -> Sink with `after` on the second link. */
  final class Pipeline(
      coord: Coordination,
      after: Option[Duration] = Some(5.ms),
      sinkMaxwait: Option[Duration] = None,
      stopAt: Int = 0
  ) extends Federation(coord):
    val src = federate(Source(10.ms, 6, stopAt))
    val relay = federate(Relay())
    val sink = federate(FedSink(10.ms), maxwait = sinkMaxwait)
    link(src.out(_.out), relay.in(_.in))
    link(relay.out(_.out), sink.in(_.in), after)

  final class PipelineTwin(after: Option[Duration] = Some(5.ms), stopAt: Int = 0) extends Reactor:
    val src = child(Source(10.ms, 6, stopAt))
    val relay = child(Relay())
    val sink = child(FedSink(10.ms))
    connect(src.out, relay.in)
    after match
      case Some(d) => connect(relay.out, sink.in, d)
      case None    => connect(relay.out, sink.in)

  /** LF handbook `DecentralizedZeroDelayLoop`: request and response at the same tag. */
  final class CountPrint extends Reactor:
    val t = timer(Duration.Zero, 10.ms)
    val n = state(0)
    val req = output[Int]
    val resp = input[Int]
    val got = output[Int]
    val late = output[Long]
    reaction(t).effects(req) {
      n.update(_ + 1)
      req.set(n.get)
    }
    reaction(resp)
      .effects(got, late)(got.set(resp.get))
      .tardy(late.set(intendedTag(resp).get.relativeTo(startTime).time / 1000000L))

  final class FedDoubler extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(in).effects(out)(out.set(in.get * 2))

  final class Loop(
      coord: Coordination,
      maxwait: Option[Duration] = None,
      absentAfter: Duration = Duration.Zero
  ) extends Federation(coord):
    val cp = federate(CountPrint(), maxwait = maxwait)
    val d = federate(FedDoubler())
    link(cp.out(_.req), d.in(_.in))
    link(d.out(_.out), cp.in(_.resp), absentAfter = absentAfter)

  final class LoopTwin extends Reactor:
    val cp = child(CountPrint())
    val d = child(FedDoubler())
    connect(cp.req, d.in)
    connect(d.out, cp.resp)

  /** Real-time stop consensus against the twin. Centralized: the same final tag and trace.
    * Decentralized (LF, reactor-c): the stop tag is the largest tag a federate had reached when the
    * query came, so it may be later than the twin's; all federates end at one tag, and the trace up
    * to the twin's final tag is the twin's.
    */
  def assertStoppedLikeTwin(c: Coordination, f: Vector[RunResult], t: RunResult): Unit =
    val tags = f.map(_.finalTag).distinct
    val all = Engine.merge(f.map(_.startTime).min, f)
    if c == Coordination.Centralized then
      munit.Assertions.assertEquals(tags, Vector(t.finalTag))
      munit.Assertions.assertEquals(norm(all), norm(t))
    else
      munit.Assertions.assertEquals(tags.size, 1, tags.toString)
      munit.Assertions.assert(Ordering[Tag].gteq(tags.head, t.finalTag), s"$tags < ${t.finalTag}")
      val upTo = norm(all).filter(e => Ordering[Tag].lteq(e.tag, t.finalTag))
      munit.Assertions.assertEquals(upTo, norm(t))

  /** Trace in a canonical order: by tag, then reaction name. */
  def norm(r: RunResult): Vector[TraceEntry] =
    r.trace.sortBy(e => (e.tag.time, e.tag.microstep, e.reaction))

/** Federation behaviour that both runtime families must have. */
abstract class FederationContract extends FunSuite:
  import FedPrograms.*

  override def munitTimeout = scala.concurrent.duration.Duration(60, "s")

  def runSync(main: Reactor, cfg: RunConfig): RunResult

  /** Runs all federates of `main` and the RTI in this JVM; one result per federate. */
  def runFederation(main: Federation, cfg: RunConfig, transport: Transport): Vector[RunResult]

  /** As [[runFederation]] on a daemon thread, with a time limit: a hang fails the test. */
  def federationSync(main: => Federation, cfg: RunConfig, transport: Transport): Vector[RunResult] =
    val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r =>
      val t = Thread(r)
      t.setDaemon(true)
      t
    }
    try
      pool
        .submit(() => runFederation(main, cfg, transport))
        .get(20, java.util.concurrent.TimeUnit.SECONDS)
    finally pool.shutdownNow().forEach(_ => ())

  def merged(rs: Vector[RunResult]): RunResult = Engine.merge(rs.map(_.startTime).min, rs)

  private val fast = RunConfig(fast = true, timeout = Some(100.ms))
  private val real = RunConfig(timeout = Some(60.ms))
  // Long enough that late messages still find the receiver running, even under load.
  private val longer = RunConfig(timeout = Some(200.ms))
  private def msgLatency(d: Duration) = InMemoryTransport((_, _, f) =>
    f match
      case _: Frame.Msg => d
      case _            => Duration.Zero
  )

  private def sameAsTwin(fed: => Federation, twin: => Reactor, cfg: RunConfig): Unit =
    val rs = federationSync(fed, cfg, InMemoryTransport())
    val f = merged(rs)
    val t = runSync(twin, cfg)
    assertEquals(norm(f), norm(t))
    // Every federate ends where the program without federates ends.
    assertEquals(rs.map(_.finalTag).distinct, Vector(t.finalTag), rs.map(_.finalTag).toString)

  for c <- Coordination.values do
    test(s"federation ($c, fast): same trace as the program without federates"):
      sameAsTwin(Pipeline(c), PipelineTwin(), fast)

    test(s"federation ($c, fast): links without after keep the tag"):
      sameAsTwin(Pipeline(c, after = None), PipelineTwin(after = None), fast)

    test(s"federation ($c, real time): same trace as fast mode and as the twin"):
      sameAsTwin(Pipeline(c), PipelineTwin(), real)

    test(s"federation ($c): stop consensus, every federate ends at one tag"):
      val rs = federationSync(Pipeline(c, stopAt = 3), fast, InMemoryTransport())
      assertEquals(rs.map(_.finalTag).distinct.size, 1, rs.map(_.finalTag).toString)
      assert(Ordering[Tag].gteq(rs.head.finalTag, Tag(20.ms.toNanos, 1)), rs.head.finalTag.toString)

    test(s"federation ($c, real time): stop consensus matches the twin"):
      val f = federationSync(Pipeline(c, stopAt = 3), real, InMemoryTransport())
      assertStoppedLikeTwin(c, f, runSync(PipelineTwin(stopAt = 3), real))

  for c <- Coordination.values do
    test(s"federation ($c, real time): a slow stop consensus (30 ms per frame)"):
      val slowStop = InMemoryTransport((_, _, f) =>
        f match
          case _: (Frame.StopRequest | Frame.StopQuery | Frame.StopReply | Frame.StopGranted) =>
            30.ms
          case _ => Duration.Zero
      )
      val f = federationSync(Pipeline(c, stopAt = 3), longer, slowStop)
      assertStoppedLikeTwin(c, f, runSync(PipelineTwin(stopAt = 3), longer))

  test("federation (Centralized, fast): zero-delay cycle between federates (PTAG)"):
    sameAsTwin(Loop(Coordination.Centralized), LoopTwin(), fast)

  test("federation: after delay shifts the tag at the receiver"):
    val r = merged(federationSync(Pipeline(Coordination.Decentralized), fast, InMemoryTransport()))
    val got = r.valuesOf("main.sink.seen").map((t, v) => t.time / 1000000L -> v)
    assertEquals(got, Vector(5L -> 10, 15L -> 20, 25L -> 30, 35L -> 40, 45L -> 50, 55L -> 60))

  test("federation (real time): maxwait forever waits for late messages; none is tardy"):
    val r = merged(
      federationSync(Pipeline(Coordination.Decentralized, after = None), real, msgLatency(15.ms))
    )
    assertEquals(r.valuesOf("main.sink.late"), Vector.empty)
    assertEquals(norm(r), norm(runSync(PipelineTwin(after = None), real)))

  test("federation (real time): maxwait 0 with latency gives tardy messages (CAL trade-off)"):
    // A message is on time only if the sink lags its tag by more than the latency. 15 ms was
    // too small under full-suite load (one message at 50 ms on time); 60 ms keeps the margin and
    // the last message (sent at 50 ms) still arrives well before the 200 ms timeout.
    val r = merged(
      federationSync(
        Pipeline(Coordination.Decentralized, after = None, sinkMaxwait = Some(Duration.Zero)),
        longer,
        msgLatency(60.ms)
      )
    )
    val late = r.valuesOf("main.sink.late")
    assert(late.nonEmpty, norm(r).mkString("\n"))
    // The handler runs one microstep after the tag the federate passed; it sees the intended tag.
    late.foreach((t, intended) => assert(t.time / 1000000L >= intended.asInstanceOf[Long], s"$t"))
    assertEquals(r.valuesOf("main.sink.seen"), Vector.empty)

  test("federation (real time): bounded maxwait above the latency gives no tardy message"):
    val r = merged(
      federationSync(
        Pipeline(Coordination.Decentralized, after = None, sinkMaxwait = Some(200.ms)),
        real,
        msgLatency(10.ms)
      )
    )
    assertEquals(r.valuesOf("main.sink.late"), Vector.empty)
    assertEquals(r.valuesOf("main.sink.seen").size, 6)

  test("federation (real time): maxwait 0 + absent_after forever keeps a zero-delay loop exact"):
    val r = merged(
      federationSync(
        Loop(Coordination.Decentralized, Some(Duration.Zero), Duration.Forever),
        real,
        msgLatency(5.ms)
      )
    )
    assertEquals(norm(r), norm(runSync(LoopTwin(), real)))

  test("federation (real time): maxwait 0 + absent_after 0 makes loop responses tardy"):
    val r = merged(
      federationSync(
        Loop(Coordination.Decentralized, Some(Duration.Zero)),
        longer,
        msgLatency(5.ms)
      )
    )
    assert(r.valuesOf("main.cp.late").nonEmpty, norm(r).mkString("\n"))

  test("federation: plain connections between federates are rejected"):
    final class Bad extends Federation():
      val a = federate(Relay())
      val b = federate(Relay())
      connect(a.reactor.out, b.reactor.in)
    val e = intercept[AssemblyError](Assembly.of(Bad()))
    assert(e.getMessage.contains("use `link`"), e.getMessage)

  test("federation: a federation runs only through the federated runners"):
    intercept[ReactorError](runSync(Pipeline(Coordination.Decentralized), fast))
