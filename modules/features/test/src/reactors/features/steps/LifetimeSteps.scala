package reactors.features.steps

import reactors.*
import reactors.features.{Driven, Steps}

import java.io.DataOutputStream
import java.net.{InetAddress, ServerSocket, Socket}
import java.util.concurrent.{CountDownLatch, LinkedBlockingQueue, TimeUnit}
import scala.util.{Failure, Success, Try}

import FederationSupport.*

/** Steps on the lifetime of running programs, federates and the RTI: who ends them and how their
  * end is reported (features 007, 016, 018).
  */
trait LifetimeSteps extends FederationSteps:
  import LifetimeReactors.*

  private val live = RunConfig(keepalive = true)
  private var outcome: Try[Any] = Failure(AssertionError("nothing has ended"))
  private var watched: Option[Watched] = None
  private var bodyEndedAtRelease = false
  private var toRti = Vector.empty[Frame]
  private val received = LinkedBlockingQueue[Int]()
  private var nodes: Map[Int, Host] = Map.empty

  // Every wait has a limit: the bug these scenarios guard against is a hang.
  private def ended(f: => Any): Unit = outcome = Try(limited(10)(f))

  // Program (007)

  When("""a program is released while its reaction body of {duration} runs""") { (d: Duration) =>
    val w = Watched(d.toNanos / 1000000L)
    watched = Some(w)
    val wait = limited(10)(family.startRelease(w, live) { run =>
      run.schedule(w.in.asInstanceOf[Action[Any]], 1)
      Steps.check(w.entered.await(5, TimeUnit.SECONDS), "the body has not started")
    })
    bodyEndedAtRelease = w.bodyEnded.get
    ended(wait())
  }

  When("""a program is released after it has ended""") { () =>
    val w = Watched(0)
    watched = Some(w)
    val wait = limited(10)(family.startRelease(w, live.copy(timeout = Some(10.ms))) { _ =>
      Steps.check(w.sourceStopped.await(5, TimeUnit.SECONDS), "the program has not ended")
      Thread.sleep(100)
    })
    ended(wait())
  }

  Then("""the body had finished when the release returned""") { () =>
    Steps.check(bodyEndedAtRelease, "the body still ran after the release")
  }

  Then("""the source of its physical action has stopped""") { () =>
    Steps.check(watched.get.sourceStopped.await(5, TimeUnit.SECONDS), "the source still runs")
  }

  Then("""its end is reported as cancelled""") { () =>
    Steps.equal(outcome, Failure(RunCancelled()), "end")
  }

  Then("""its end is reported with its result""") { () =>
    outcome match
      case Success(_: RunResult) => ()
      case other                 => throw AssertionError(s"end: $other")
  }

  // Federate (016)

  private def sensorFederation(c: String): SensorFederation =
    SensorFederation(coordination(c), received.put(_))

  When(
    """the outside schedules payloads {int} and {int} in the sensor federate with {word} coordination, then stops the receiver"""
  ) { (x: Int, y: Int, c: String) =>
    val main = sensorFederation(c)
    val a = main.sensorR.a.asInstanceOf[Action[Any]]
    val got = Vector.newBuilder[Int]
    ended(family.driveFederation(main, live, InMemoryTransport()) { (fs: Vector[Driven]) =>
      Vector(x, y).foreach { v =>
        fs(0).schedule(a, v)
        got ++= Option(received.poll(5, TimeUnit.SECONDS))
      }
      fs(1).stop()
    })
    received.addAll(java.util.List.of(got.result()*)): Unit
  }

  Then("""the receiver gets {int}, then {int}""") { (x: Int, y: Int) =>
    Steps.check(outcome.isSuccess, s"end: $outcome")
    Steps.equal(Vector(received.poll(), received.poll()), Vector(x, y), "received")
  }

  When("""the outside schedules an action of the receiver in the sensor federate""") { () =>
    val main = sensorFederation("centralized")
    val own = main.receiverR.own.asInstanceOf[Action[Any]]
    ended(family.driveFederation(main, live, InMemoryTransport()) { fs =>
      try fs(0).schedule(own, 1)
      finally fs(0).stop()
    })
  }

  Then("""the run fails with a message containing {string}""") { (text: String) =>
    Steps.check(outcome.failed.toOption.exists(_.getMessage.contains(text)), s"end: $outcome")
  }

  /** A hand-made RTI that sends the start time (or not) and records what it gets. */
  private def releaseFederate(starts: Boolean, cfg: RunConfig)(inside: () => Unit): Unit =
    val asm = Assembly.of(sensorFederation("decentralized"))
    val t = InMemoryTransport()
    val frames = LinkedBlockingQueue[Frame]()
    val hello = CountDownLatch(1)
    val rti = t.join(
      Transport.Rti,
      (_, f) =>
        frames.put(f)
        f match
          case _: Frame.Hello => hello.countDown()
          case _              => ()
    )
    val wait = limited(10)(family.federateRelease(asm, 0, cfg, t) { () =>
      Steps.check(hello.await(5, TimeUnit.SECONDS), "no hello")
      if starts then rti.send(0, Frame.Start(Engine.wallNanos()))
      inside()
    })
    ended(wait())
    Thread.sleep(100)
    toRti = frames.toArray(Array.empty[Frame]).toVector

  When("""a federate is released while it waits for the start time""") { () =>
    releaseFederate(starts = false, live)(() => ())
  }

  When("""a federate is released while it runs""") { () =>
    releaseFederate(starts = true, live)(() => Thread.sleep(200))
  }

  When("""a federate is released after it has ended""") { () =>
    releaseFederate(starts = true, live.copy(timeout = Some(10.ms)))(() => Thread.sleep(1000))
  }

  Then("""the RTI gets Failed from it""") { () =>
    Steps.check(toRti.contains(Frame.Failed(0)), s"frames to the RTI: $toRti")
  }

  Then("""the RTI gets Done from it, not Failed""") { () =>
    Steps.check(
      toRti.contains(Frame.Done(0)) && !toRti.contains(Frame.Failed(0)),
      s"frames to the RTI: $toRti"
    )
  }

  // RTI (018)

  private def rtiOf(leave: Boolean)(federates: Vector[Endpoint] => Unit): Unit =
    val asm = Assembly.of(FedPrograms.Pipeline(Coordination.Centralized))
    val t = InMemoryTransport()
    val wait = limited(10)(family.rtiRelease(asm, t) { atEnd =>
      val es = asm.federates.indices.toVector.map(i => t.join(i, (_, _) => ()))
      es.zipWithIndex.foreach((e, i) => e.send(Transport.Rti, Frame.Hello(i, 0L)))
      federates(es)
      if !leave then atEnd(): Unit
    })
    ended(wait())

  When("""federate 0 resigns, the connection of federate 1 closes and federate 2 fails""") { () =>
    rtiOf(leave = false) { es =>
      es(0).send(Transport.Rti, Frame.Done(0))
      es(1).close()
      es(2).send(Transport.Rti, Frame.Failed(2))
    }
  }

  When("""the RTI is released while its federates run""") { () =>
    rtiOf(leave = true)(_ => ())
  }

  Then("""the end of the RTI is finished, with federate {int} lost and federate {int} failed""") {
    (l: Int, f: Int) => Steps.equal(outcome, Success(RtiEnd.Finished(Set(l), Set(f))), "end")
  }

  Then("""the end of the RTI is closed early""") { () =>
    Steps.equal(outcome, Success(RtiEnd.Closed), "end")
  }

  Given("""a federation with two federates and its RTI at free local ports""") { () =>
    nodes = loopback(2)
  }

  When("""the RTI process runs, federate 0 resigns and federate 1 {word}""") { (how: String) =>
    val last = how match
      case "fails"   => Frame.Failed(1)
      case "resigns" => Frame.Done(1)
      case other     => sys.error(s"no end $other")
    val main = FederationStepReactors.Hosted(nodes(Transport.Rti), nodes(0), nodes(1))
    // The RTI opens a connection to each federate for the start time.
    val listening =
      Vector(0, 1).map(i => ServerSocket(nodes(i).port, 5, InetAddress.getByName("127.0.0.1")))
    val federates = Thread.ofVirtual().start { () =>
      Vector(Frame.Done(0), last).zipWithIndex.foreach((f, i) => node(i, Frame.Hello(i, 0L), f))
    }
    try ended(family.federationMain(main, RunConfig(), Array("--rti")))
    finally
      federates.interrupt()
      listening.foreach(_.close())
  }

  /** One federate by hand: connects to the RTI (it may not listen yet) and sends `frames`. */
  private def node(i: Int, frames: Frame*): Unit =
    def connect(left: Int): Socket =
      try Socket("127.0.0.1", nodes(Transport.Rti).port)
      catch
        case _: java.io.IOException if left > 0 =>
          Thread.sleep(20)
          connect(left - 1)
    val s = connect(250)
    try
      val out = DataOutputStream(s.getOutputStream)
      out.writeInt(i)
      frames.foreach(f => out.write(Transport.framed(f)))
      out.flush()
    finally s.close()

  Then("""the RTI process fails with a message containing {string}""") { (text: String) =>
    Steps.check(outcome.failed.toOption.exists(_.getMessage.contains(text)), s"end: $outcome")
  }

  Then("""the RTI process ends without an error""") { () =>
    Steps.equal(outcome, Success(()), "end")
  }
