package crosscheck

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import reactors.*
import reactors.FedPrograms.{norm, Pipeline as FedPipeline, PipelineTwin}
import reactors.features.{AllSteps, Family, FeatureRunner, Repo, Steps}
import _root_.zio.blocks.async.*
import reactors.zio.given

/** Steps of the `@cross` scenarios of feature 028: one federation, two runtime families. The RTI
  * and federate 0 run on cats-effect with fs2 sockets, the other federates on zio-blocks with
  * java.net sockets. Each side builds its own `Assembly`, as separate processes do.
  */
trait CrossSteps extends AllSteps:
  private var crossMake: Option[() => Federation] = None
  private var crossTwin: Option[() => Reactor] = None
  private var crossCfg = RunConfig(fast = true, timeout = Some(100.ms))
  private var crossMerged: Option[(Vector[RunResult], RunResult)] = None

  private def fed(f: cap.Federation): Federation = cap.Program.coreOf(f).asInstanceOf[Federation]

  private def loopback(n: Int): Map[Int, Host] =
    val sockets = (0 to n).map(_ => java.net.ServerSocket(0))
    try
      (Transport.Rti +: (0 until n))
        .zip(sockets)
        .map((i, s) => i -> Host("127.0.0.1", s.getLocalPort))
        .toMap
    finally sockets.foreach(_.close())

  Given("""the {word} federation with {word} coordination""") { (p: String, c: String) =>
    val co = Coordination.valueOf(c.capitalize)
    p match
      case "pipeline" =>
        crossMake = Some(() => fed(FedPipeline(co)))
        crossTwin = Some(() => cap.Program.coreOf(PipelineTwin()))
        crossCfg = RunConfig(fast = true, timeout = Some(100.ms))
      case "bank" =>
        crossMake = Some(() => fed(InterplayPrograms.FedBank(co)))
        crossTwin = Some(() =>
          cap.Program.coreOf(InterplayPrograms.SupervisedBank(InterplayPrograms.bankRequests))
        )
        crossCfg = RunConfig(fast = true, timeout = Some(20.ms))
      case other => sys.error(s"unknown cross federation $other")
  }

  When("""the RTI and federate 0 run on Typelevel and the other federates on ZIO, over TCP""") {
    () =>
      val mk = crossMake.getOrElse(sys.error("no federation"))
      val addrs = loopback(3)
      val tl = Assembly.of(mk())
      val zi = Assembly.of(mk())
      val typelevelSide: IO[RunResult] =
        reactors.typelevel.TcpTransport
          .resource(addrs, Set(Transport.Rti, 0))
          .use(t =>
            reactors.typelevel.Runtime
              .rti(tl, t, Duration.Zero)
              .use(done => reactors.typelevel.Runtime.runFederate(tl, 0, crossCfg, t) <* done)
          )
      val first = typelevelSide.unsafeToFuture()
      val rest = reactors.zio.TcpTransport.resource(addrs, Set(1, 2)).use { t =>
        Async
          .collectAll(
            Vector(1, 2).map(i => reactors.zio.Runtime.runFederate(zi, i, crossCfg, t).start)
          )
          .block
          .toVector
      }
      val r0 = scala.concurrent.Await.result(first, scala.concurrent.duration.Duration(30, "s"))
      val all = r0 +: rest
      val m = RunResult(all.map(_.startTime).min, all.map(_.finalTag).max, all.flatMap(_.trace))
      crossMerged = Some(all -> m)
  }

  private def twinRun: RunResult =
    reactors.typelevel.Runtime
      .run(crossTwin.getOrElse(sys.error("no twin"))(), crossCfg)
      .unsafeRunSync()

  Then("""the merged trace of the mixed federation is the trace of its twin""") { () =>
    val (_, m) = crossMerged.getOrElse(sys.error("not run"))
    Steps.equal(norm(m), norm(twinRun), "merged trace vs twin")
  }

  Then("""every federate of the mixed federation ends at the final tag of the twin""") { () =>
    val (all, _) = crossMerged.getOrElse(sys.error("not run"))
    Steps.equal(all.map(_.finalTag).distinct, Vector(twinRun.finalTag), "final tags")
  }

  Then(
    """each federated example gives the same merged trace and final tag on Typelevel and on ZIO"""
  ) { () =>
    examples.Examples.federated.foreach { n =>
      val (mk, c) = examples.Examples.example(n)
      val tl = reactors.typelevel.Runtime
        .runFederation(mk().asInstanceOf[Federation], c)
        .unsafeRunSync()
      val zi = reactors.zio.Runtime.runFederation(mk().asInstanceOf[Federation], c).block
      Steps.equal(norm(zi), norm(tl), s"$n: ZIO trace vs Typelevel trace")
      Steps.equal(zi.finalTag, tl.finalTag, s"$n: final tag")
    }
  }

/** The glue of the `@cross` scenarios; the shared steps run on the Typelevel family. */
class CrossGlue extends CrossSteps:
  def family: Family = reactors.features.typelevel.Typelevel

/** Runs the `@cross` scenarios. */
class CrossFeaturesSuite extends FeatureRunner:
  def gluePackage = "crosscheck"
  override def tags = "@cross"
  override def dirs =
    Repo.featureDirs.filter(d => Set("028-", "029-").exists(d.getFileName.toString.startsWith))
