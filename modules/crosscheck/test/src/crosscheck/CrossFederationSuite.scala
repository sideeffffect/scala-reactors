package crosscheck

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import reactors.*
import reactors.FedPrograms.{norm, Pipeline as FedPipeline, PipelineTwin}
import _root_.zio.blocks.async.*
import reactors.zio.given

/** One federation, two runtime families: the RTI and federate 0 run on cats-effect with fs2
  * sockets, federates 1 and 2 on zio-blocks with java.net sockets. Each side builds its own
  * `Assembly`, as separate processes do. Same wire protocol, so the trace equals the twin's.
  */
class CrossFederationSuite extends munit.FunSuite:

  private def loopback(n: Int): Map[Int, Host] =
    val sockets = (0 to n).map(_ => java.net.ServerSocket(0))
    try
      (Transport.Rti +: (0 until n))
        .zip(sockets)
        .map((i, s) => i -> Host("127.0.0.1", s.getLocalPort))
        .toMap
    finally sockets.foreach(_.close())

  /** RTI and federate 0 on Typelevel, federates 1 and 2 on zio-blocks, each side with its own
    * `Assembly` (and own reactor objects, as separate processes); the trace is the twin's.
    */
  private def mixed(make: () => Federation, twin: () => Reactor, cfg: RunConfig): Unit =
    val addrs = loopback(3)
    val tl = Assembly.of(make())
    val zi = Assembly.of(make())
    val typelevelSide: IO[RunResult] =
      reactors.typelevel.TcpTransport
        .resource(addrs, Set(Transport.Rti, 0))
        .use(t =>
          reactors.typelevel.Runtime
            .rti(tl, t, Duration.Zero)
            .use(done => reactors.typelevel.Runtime.runFederate(tl, 0, cfg, t) <* done)
        )
    val first = typelevelSide.unsafeToFuture()
    val rest = reactors.zio.TcpTransport.resource(addrs, Set(1, 2)).use { t =>
      Async
        .collectAll(Vector(1, 2).map(i => reactors.zio.Runtime.runFederate(zi, i, cfg, t).start))
        .block
        .toVector
    }
    val r0 = scala.concurrent.Await.result(first, scala.concurrent.duration.Duration(30, "s"))
    val all = r0 +: rest
    val merged =
      RunResult(all.map(_.startTime).min, all.map(_.finalTag).max, all.flatMap(_.trace))
    val t = reactors.typelevel.Runtime.run(twin(), cfg).unsafeRunSync()
    assertEquals(norm(merged), norm(t))
    assertEquals(
      all.map(_.finalTag).distinct,
      Vector(t.finalTag),
      all.map(r => r.finalTag.relativeTo(r.startTime)).toString
    )

  for c <- Coordination.values do
    test(s"tcp ($c): Typelevel RTI and federate with zio-blocks federates give the twin's trace"):
      mixed(
        () => FedPipeline(c),
        () => PipelineTwin(),
        RunConfig(fast = true, timeout = Some(100.ms))
      )

    test(
      s"tcp ($c): mutations and supervision in federates on both runtimes give the twin's trace"
    ):
      mixed(
        () => InterplayPrograms.FedBank(c),
        () => InterplayPrograms.SupervisedBank(InterplayPrograms.bankRequests),
        RunConfig(fast = true, timeout = Some(20.ms))
      )

  examples.Examples.federated.foreach { n =>
    test(s"federated example on both runtimes (in memory): $n"):
      val (make, cfg) = examples.Examples.example(n)
      val tl = reactors.typelevel.Runtime
        .runFederation(make().asInstanceOf[Federation], cfg)
        .unsafeRunSync()
      val zi = reactors.zio.Runtime.runFederation(make().asInstanceOf[Federation], cfg).block
      assertEquals(norm(zi), norm(tl))
      assertEquals(zi.finalTag, tl.finalTag)
  }
