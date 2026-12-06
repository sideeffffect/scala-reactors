package reactors

import reactors.InterplayPrograms.*

/** How mutations, watchdogs, enclaves, supervision and federation compose, on one runtime. See the
  * wiki, Feature Interplay.
  */
abstract class InterplayContract extends munit.FunSuite:

  override def munitTimeout = scala.concurrent.duration.Duration(90, "s")

  def runSync(main: Reactor, cfg: RunConfig): RunResult

  /** All federates and the RTI in this JVM; one result per federate. */
  def runFederation(main: Federation, cfg: RunConfig, transport: Transport): Vector[RunResult]

  /** As [[runFederation]] over TCP sockets at `addresses`. */
  def runFederationTcp(
      main: Federation,
      cfg: RunConfig,
      addresses: Map[Int, Host]
  ): Vector[RunResult]

  /** Runs `f` on a daemon thread with a time limit: a hang fails the test. */
  private def limited[A](f: => A): A =
    val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r =>
      val t = Thread(r)
      t.setDaemon(true)
      t
    }
    try pool.submit(() => f).get(30, java.util.concurrent.TimeUnit.SECONDS)
    finally pool.shutdownNow().forEach(_ => ())

  private def loopback(n: Int): Map[Int, Host] =
    val sockets = (0 to n).map(_ => java.net.ServerSocket(0))
    try
      (Transport.Rti +: (0 until n))
        .zip(sockets)
        .map((i, s) => i -> Host("127.0.0.1", s.getLocalPort))
        .toMap
    finally sockets.foreach(_.close())

  private def fast(ms: Int) = RunConfig(fast = true, timeout = Some(ms.ms))
  private def at(ms: Int, micro: Int = 0) = Tag(ms.toLong * 1000000L, micro)
  private def ints(r: RunResult, port: String) =
    r.valuesOf(port).map((t, v) => t -> v.asInstanceOf[Int])
  private def crash(r: String, reaction: String = "reaction_1", msg: String = "boom") =
    Fault.Crashed(r, s"$r.$reaction", s"java.lang.IllegalStateException: $msg")
  private def merged(rs: Vector[RunResult]) = Engine.merge(rs.map(_.startTime).min, rs)
  private def errorText(t: Throwable): String =
    Iterator.iterate(t)(_.getCause).takeWhile(_ != null).map(_.toString).mkString(" / ")

  /** Both worker counts give the same trace; returns the one-worker result. */
  private def run1and4(make: () => Reactor, cfg: RunConfig): RunResult =
    val one = runSync(make(), cfg)
    assertEquals(runSync(make(), cfg.copy(workers = 4)).trace, one.trace)
    one

  // Mutations and watchdogs

  test("interplay: a reassembly keeps armed watchdogs; created ones fire, deleted ones never"):
    val r = run1and4(() => WdNursery(), fast(50))
    assertEquals(ints(r, "main.out"), Vector(at(25) -> -1))
    val kids = (0 to 5).flatMap(i => ints(r, s"main.k$i.out")).sortBy(_._1)
    assertEquals(kids.toVector, Vector(at(5) -> 0, at(25) -> 2, at(45) -> 4))

  test("interplay (real time): watchdog handler threads across reassemblies"):
    val r = runSync(WdNursery(), RunConfig(timeout = Some(60.ms)))
    // Expiries are at their logical expiration even if a handler thread lags: the loop claims an
    // expiry before it begins a later tag. So real time gives the fast-mode tags.
    assertEquals(ints(r, "main.out"), Vector(at(25) -> -1))
    val kids = (0 to 6).flatMap(i => ints(r, s"main.k$i.out")).sortBy(_._1)
    assertEquals(kids.toVector, Vector(at(5) -> 0, at(25) -> 2, at(45) -> 4))

  test("interplay (real time): a blocked watchdog timer thread neither loses nor moves expiries"):
    val gate = java.util.concurrent.CountDownLatch(1)
    Engine.watchdogTimer.execute(() => {
      val _ = gate.await(5, java.util.concurrent.TimeUnit.SECONDS)
    })
    val r =
      try runSync(WdNursery(), RunConfig(timeout = Some(60.ms)))
      finally gate.countDown()
    // No handler thread fires: the loop claims every expiry at its logical expiration.
    assertEquals(ints(r, "main.out"), Vector(at(25) -> -1))
    val kids = (0 to 6).flatMap(i => ints(r, s"main.k$i.out")).sortBy(_._1)
    assertEquals(kids.toVector, Vector(at(5) -> 0, at(25) -> 2, at(45) -> 4))

  // Mutations and enclaves

  test("interplay: mutations inside an enclave give the trace of the program without enclaves"):
    val e = run1and4(() => EnclaveBank(true), fast(30))
    val twin = runSync(EnclaveBank(false), fast(30))
    assertEquals(FedPrograms.norm(e), FedPrograms.norm(twin))
    // The bank's answers (see the dynamic bank test), 1 ms later.
    assertEquals(
      e.valuesOf("main.sink.got").map((t, v) => (t.time / 1000000L, v)),
      Vector(
        (2L, Vector(0)),
        (4L, Vector(6)),
        (5L, Vector(2, 4)),
        (5L, Vector(0)),
        (7L, Vector(0)),
        (10L, Vector(8))
      )
    )
    assert(e.trace.exists(_.reaction.startsWith("main.spawner.w2")), e.trace.mkString("\n"))

  test("interplay: connections between enclaves are static"):
    def rejected(r: Reactor, text: String) =
      val e = intercept[ReactorError](runSync(r, fast(10)))
      assert(clue(errorText(e)).contains(text))
    rejected(CrossConnect(), "crosses enclaves")
    rejected(DeleteLinked(), "has a connection to another enclave")
    rejected(CreateEnclave(), "contains enclave")

  // Mutations and supervision

  test("interplay: a reactor created by a mutation can be supervised"):
    val r = run1and4(() => Hatchery(Strategy.oneForOne, Set.empty, Set(30.ms), None), fast(45))
    assertEquals(
      ints(r, "main.d.out"),
      Vector(at(10) -> 1, at(20) -> 2, at(30, 1) -> 1, at(40) -> 2)
    )
    assertEquals(ints(r, "main.s0.out").map(_._2), Vector(1, 2, 3, 4, 5))
    assertEquals(r.valuesOf("main.log"), Vector(at(30, 1) -> Vector(crash("main.d"))))

  test("interplay: one-for-all restarts dynamic children; a deleted child is not restarted"):
    val all = run1and4(() => Hatchery(Strategy.oneForAll, Set(30.ms), Set.empty, None), fast(45))
    assertEquals(
      ints(all, "main.d.out"),
      Vector(at(10) -> 1, at(20) -> 2, at(30) -> 3, at(30, 1) -> 1, at(40) -> 2)
    )
    val restarted = Vector(at(0) -> 1, at(10) -> 2, at(20) -> 3, at(30, 1) -> 1, at(40) -> 2)
    assertEquals(ints(all, "main.s0.out"), restarted)
    // `d` deleted at 25 ms: a fault of `s0` at 40 ms restarts `s0` only.
    val del = run1and4(
      () => Hatchery(Strategy.oneForAll, Set(40.ms), Set.empty, Some(25.ms)),
      fast(45)
    )
    assertEquals(ints(del, "main.d.out"), Vector(at(10) -> 1, at(20) -> 2))
    assertEquals(
      ints(del, "main.s0.out"),
      Vector(at(0) -> 1, at(10) -> 2, at(20) -> 3, at(30) -> 4, at(40, 1) -> 1)
    )
    // The declared child deleted: it stays deleted when the dynamic one restarts.
    val decl = run1and4(
      () => Hatchery(Strategy.oneForAll, Set.empty, Set(30.ms), Some(25.ms), deleteDeclared = true),
      fast(45)
    )
    assertEquals(ints(decl, "main.s0.out"), Vector(at(0) -> 1, at(10) -> 2, at(20) -> 3))
    assertEquals(
      ints(decl, "main.d.out"),
      Vector(at(10) -> 1, at(20) -> 2, at(30, 1) -> 1, at(40) -> 2)
    )

  test("interplay: an exception or a rejected change in a mutation is a fault"):
    val r = run1and4(() => FickleHost(), fast(45))
    val log = r.valuesOf("main.log").map((t, v) => t -> v.asInstanceOf[Vector[Fault]])
    assertEquals(log.map(_._1), Vector(at(20, 1), at(40, 1)))
    assertEquals(log.head._2, Vector(crash("main.f", "spawn", "mutation boom")))
    log(1)._2 match
      case Vector(Fault.Crashed("main.f", "main.f.spawn", err)) =>
        assert(clue(err).contains("main.f already has a child w0"))
      case other => fail(s"unexpected faults $other")
    // Each restart drops the dynamic children and spawns from `w0` again.
    assertEquals(ints(r, "main.f.w0.out"), Vector(at(0) -> 0, at(20, 1) -> 0, at(40, 1) -> 0))
    assertEquals(ints(r, "main.f.w1.out"), Vector(at(10) -> 10, at(30) -> 10))

  test("interplay: restart restores the declared structure"):
    val r = run1and4(() => PoolHost(30.ms), fast(45))
    assertEquals(
      r.valuesOf("main.log"),
      Vector(at(30, 1) -> Vector(crash("main.pool", "reaction_2", "pool")))
    )
    // The deleted declared child comes back; the dynamic ones are dropped without shutdown.
    assertEquals(ints(r, "main.pool.fixed.out"), Vector(at(0) -> 70, at(30, 1) -> 70))
    assertEquals(ints(r, "main.pool.w0.out"), Vector(at(0) -> 0, at(30, 1) -> 0))
    assertEquals(ints(r, "main.pool.w1.out"), Vector(at(10) -> 10, at(40) -> 10))
    assertEquals(ints(r, "main.pool.w3.out"), Vector(at(30) -> 30))
    val shutdowns = r.trace.filter(_.reaction.endsWith("reaction_3")).map(e => e.tag -> e.reaction)
    assertEquals(
      shutdowns,
      Vector(
        at(10) -> "main.pool.fixed.reaction_3",
        at(40) -> "main.pool.fixed.reaction_3",
        // Nothing is left before the 45 ms timeout: the run ends one microstep later.
        at(40, 1) -> "main.pool.w0.reaction_3",
        at(40, 1) -> "main.pool.w1.reaction_3"
      )
    )

  test("interplay: rest-for-one follows start order: declared, then dynamic children"):
    val restarted = Vector(at(0) -> 1, at(10) -> 2, at(20, 1) -> 1, at(30) -> 2, at(40) -> 3)
    val untouched = Vector(at(0) -> 1, at(10) -> 2, at(20) -> 3, at(30) -> 4, at(40) -> 5)
    val sibling =
      Vector(at(0) -> 1, at(10) -> 2, at(20) -> 3, at(20, 1) -> 1, at(30) -> 2, at(40) -> 3)
    val b = run1and4(() => Crew(Set(20.ms), Set.empty), fast(45))
    assertEquals(ints(b, "main.a.out"), untouched)
    assertEquals(ints(b, "main.b.out"), restarted)
    assertEquals(ints(b, "main.d1.out"), sibling)
    assertEquals(ints(b, "main.d2.out"), sibling)
    val d1 = run1and4(() => Crew(Set.empty, Set(20.ms)), fast(45))
    assertEquals(ints(d1, "main.a.out"), untouched)
    assertEquals(ints(d1, "main.b.out"), untouched)
    assertEquals(ints(d1, "main.d1.out"), restarted)
    assertEquals(ints(d1, "main.d2.out"), sibling)

  test("interplay: a dynamic bank under a supervisor restarts empty after a bad request"):
    val r = run1and4(() => SupervisedBank(Vector(3, 13, 2, 1)), fast(10))
    assertEquals(
      r.valuesOf("main.host.log"),
      Vector(at(1, 1) -> Vector(crash("main.host.bank.r1", msg = "bad request 13")))
    )
    // The answer to 3 (due at 3 ms) is gone with the restart; 2 and 1 reuse names r0 and r1.
    assertEquals(r.valuesOf("main.sink.got"), Vector(at(4) -> Vector(4, 2)))

  // Mutations, supervision and federation

  private def twinOfBank = SupervisedBank(bankRequests)

  /** Federates have the twin's instance names, so the traces compare as they are. */
  private def checkFedBank(rs: Vector[RunResult]): Unit =
    val twin = runSync(twinOfBank, fast(20))
    val f = merged(rs)
    assertEquals(FedPrograms.norm(f), FedPrograms.norm(twin))
    assertEquals(rs.map(_.finalTag).distinct, Vector(twin.finalTag))
    assert(f.valuesOf("main.host.log").nonEmpty)

  for c <- Coordination.values do
    test(s"interplay ($c): mutations and supervision inside federates give the twin's trace"):
      checkFedBank(limited(runFederation(FedBank(c), fast(20), InMemoryTransport())))

    test(s"interplay ($c, tcp): mutations and supervision inside federates give the twin's trace"):
      checkFedBank(limited(runFederationTcp(FedBank(c), fast(20), loopback(3))))

    test(s"interplay ($c): an escalation beyond a federate stops the federation"):
      val rs = limited(runFederation(EscalatingFed(c), escalation, InMemoryTransport()))
      checkEscalated(rs)

    test(s"interplay ($c, tcp): an escalation beyond a federate stops the federation"):
      val rs = limited(runFederationTcp(EscalatingFed(c), escalation, loopback(3)))
      checkEscalated(rs)

  // Real time: in fast mode a federate may finish the whole run before a stop request reaches it
  // (decentralized: the stop lands at the largest tag reached; a finished federate keeps its own).
  private val escalation = RunConfig(timeout = Some(500.ms))

  private def checkEscalated(rs: Vector[RunResult]): Unit =
    val tags = rs.map(_.finalTag).distinct
    assertEquals(tags.size, 1, tags.toString)
    assert(Ordering[Tag].gteq(tags.head, at(20, 1)), tags.toString)
    assert(Ordering[Tag].lt(tags.head, at(500)), tags.toString)
    val f = merged(rs)
    assertEquals(f.unhandled.size, 1, f.unhandled.toString)
    assert(clue(f.unhandled.head).contains("Escalated(main.esc,main.esc.sup"))
    val e = intercept[ReactorError](Engine.checkUnhandled(f))
    assert(clue(e.getMessage).contains("unsupervised fault at"))

  test("interplay: a connection across federates is rejected; the federation stops"):
    val rs =
      limited(runFederation(ThiefFed(Coordination.Decentralized), escalation, InMemoryTransport()))
    assertEquals(rs.map(_.finalTag).distinct.size, 1, rs.map(_.finalTag).toString)
    val f = merged(rs)
    assertEquals(f.unhandled.size, 1, f.unhandled.toString)
    assert(clue(f.unhandled.head).contains("crosses federates (main.src, main.thief)"))

  test("interplay (real time): a tardy link message is a Tardy fault of the receiver"):
    val latency = InMemoryTransport((_, _, f) =>
      f match
        case _: Frame.Msg => 60.ms
        case _            => Duration.Zero
    )
    val r =
      merged(limited(runFederation(GuardedPipeline(), RunConfig(timeout = Some(200.ms)), latency)))
    val late = r.valuesOf("main.sink.s.late").map((t, v) => t -> v.asInstanceOf[Long])
    assert(late.nonEmpty, FedPrograms.norm(r).mkString("\n"))
    val faults = r.valuesOf("main.sink.log").flatMap(_._2.asInstanceOf[Vector[Fault]])
    // One Tardy fault per late message, at the receiver, with the intended tag.
    assertEquals(
      faults.collect { case Fault.Tardy("main.sink.s", "main.sink.s.in", i, _) =>
        i.time / 1000000L
      },
      late.map(_._2)
    )
