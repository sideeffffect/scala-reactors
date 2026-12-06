package reactors

import munit.FunSuite

/** Federations over real TCP sockets on loopback: one socket per node, one connection per pair. */
abstract class TcpFederationContract extends FunSuite:
  import FedPrograms.*

  override def munitTimeout = scala.concurrent.duration.Duration(60, "s")

  def runSync(main: Reactor, cfg: RunConfig): RunResult

  /** Runs all federates of `main` and the RTI in this JVM over TCP at `addresses`. */
  def runFederationTcp(
      main: Federation,
      cfg: RunConfig,
      addresses: Map[Int, Host]
  ): Vector[RunResult]

  /** Free loopback ports for the RTI and `n` federates. */
  def loopback(n: Int): Map[Int, Host] =
    val sockets = (0 to n).map(_ => java.net.ServerSocket(0))
    try
      ((Transport.Rti +: (0 until n))
        .zip(sockets)
        .map((i, s) => i -> Host("127.0.0.1", s.getLocalPort)))
        .toMap
    finally sockets.foreach(_.close())

  private def limited(main: => Federation, cfg: RunConfig, addresses: Map[Int, Host]) =
    val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r =>
      val t = Thread(r)
      t.setDaemon(true)
      t
    }
    try
      pool
        .submit(() => runFederationTcp(main, cfg, addresses))
        .get(30, java.util.concurrent.TimeUnit.SECONDS)
    finally pool.shutdownNow().forEach(_ => ())

  private def merged(rs: Vector[RunResult]) = Engine.merge(rs.map(_.startTime).min, rs)
  private val fast = RunConfig(fast = true, timeout = Some(100.ms))
  private val real = RunConfig(timeout = Some(60.ms))

  for c <- Coordination.values do
    test(s"tcp ($c, fast): same trace as the program without federates"):
      val f = merged(limited(Pipeline(c), fast, loopback(3)))
      val t = runSync(PipelineTwin(), fast)
      assertEquals(FedPrograms.norm(f), FedPrograms.norm(t))
      assertEquals(f.finalTag, t.finalTag)

    test(s"tcp ($c, real time): stop consensus matches the twin"):
      val f = limited(Pipeline(c, stopAt = 3), real, loopback(3))
      val t = runSync(PipelineTwin(stopAt = 3), real)
      assertEquals(f.map(_.finalTag).distinct, Vector(t.finalTag))
      assertEquals(FedPrograms.norm(merged(f)), FedPrograms.norm(t))

  test("tcp (Centralized, fast): zero-delay cycle between federates (PTAG)"):
    val f = merged(limited(Loop(Coordination.Centralized), fast, loopback(2)))
    assertEquals(FedPrograms.norm(f), FedPrograms.norm(runSync(LoopTwin(), fast)))

  test("tcp: addresses come from `at` and `rti`; port 0 is rejected"):
    final class Placed extends Federation(rti = Host("127.0.0.1", 15999)):
      val a = federate(Relay(), at = Host("10.0.0.7", 15046))
      val b = federate(Relay())
    val asm = Assembly.of(Placed())
    val addrs = Transport.addresses(asm)
    assertEquals(
      addrs,
      Map(Transport.Rti -> Host("127.0.0.1", 15999), 0 -> Host("10.0.0.7", 15046), 1 -> Host.local)
    )
    val e = intercept[ReactorError](Transport.checkPorts(addrs))
    assert(e.getMessage.contains("fixed port"), e.getMessage)
