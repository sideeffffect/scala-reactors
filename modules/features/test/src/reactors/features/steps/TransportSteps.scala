package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Arbitrary, Gen, Prop}
import reactors.*
import reactors.features.Steps

import java.util.concurrent.{LinkedBlockingQueue, TimeUnit}

import FederationSupport.*

object TransportSteps:

  /** A federation with an RTI host and two relays; `bHost = None`: b has no `at`. */
  final class Placed(bHost: Option[Host]) extends cap.Federation(rti = Host("127.0.0.1", 15999)):
    val a: cap.Federate[FedPrograms.Relay] =
      federate[FedPrograms.Relay](FedPrograms.Relay(), at = Host("10.0.0.7", 15046))
    val b: cap.Federate[FedPrograms.Relay] = federate[FedPrograms.Relay](
      FedPrograms.Relay(),
      at = bHost.getOrElse(Host.local)
    )

  // Times over the whole range (NEVER = Long.MinValue, negative, FOREVER), microsteps from 0 up.
  private val tag: Gen[Tag] = Gen.frequency(
    8 -> Gen
      .zip(
        Gen.oneOf(Gen.const(Long.MinValue), Gen.const(Long.MaxValue), Arbitrary.arbitrary[Long]),
        Gen.oneOf(Gen.const(0L), Gen.const(Long.MaxValue), Gen.choose(0L, Long.MaxValue))
      )
      .map(Tag.apply),
    1 -> Gen.const(Tag.Forever),
    1 -> Gen.const(Tag(Long.MinValue, 0L))
  )

  private val int = Arbitrary.arbitrary[Int]

  val frame: Gen[Frame] = Gen.oneOf(
    Gen.zip(int, Arbitrary.arbitrary[Long]).map(Frame.Hello.apply),
    Arbitrary.arbitrary[Long].map(Frame.Start.apply),
    Gen
      .zip(int, Gen.option(tag), Gen.listOf(Arbitrary.arbitrary[Byte]).map(_.toArray))
      .map(Frame.Msg.apply),
    Gen.zip(int, tag).map(Frame.Known.apply),
    Gen.zip(int, tag).map(Frame.Net.apply),
    Gen.zip(int, tag).map(Frame.Ltc.apply),
    Gen.zip(tag, Arbitrary.arbitrary[Boolean]).map(Frame.Grant.apply),
    Gen.zip(int, tag).map(Frame.StopRequest.apply),
    tag.map(Frame.StopQuery.apply),
    Gen.zip(int, tag).map(Frame.StopReply.apply),
    tag.map(Frame.StopGranted.apply),
    int.map(Frame.Done.apply),
    int.map(Frame.Lost.apply),
    int.map(Frame.Failed.apply),
    Gen.zip(int, tag).map(Frame.Pull.apply),
    tag.map(Frame.PullNet.apply)
  )

  /** Frame equality, with the payload of a `Msg` compared by content. */
  def same(a: Frame, b: Frame): Boolean = (a, b) match
    case (Frame.Msg(e1, t1, p1), Frame.Msg(e2, t2, p2)) =>
      e1 == e2 && t1 == t2 && p1.sameElements(p2)
    case _ => a == b

/** Steps of `features/018-transports`. */
trait TransportSteps extends FederationSteps:
  import TransportSteps.*

  private var memory = InMemoryTransport()
  private val received = LinkedBlockingQueue[Frame]()
  private var placed: Option[Assembly] = None
  // A federate that crashes over TCP too: (victim, message number).
  private var crash: Option[(Int, Int)] = None
  // The RTI ends early: (after, abort with `Failed`).
  private var rtiEnd: Option[(Duration, Boolean)] = None

  private def addrs: Map[Int, Host] =
    Transport.addresses(placed.getOrElse(sys.error("no federation")))

  Then("""for any frame of the protocol, reading its binary form gives the same frame""") { () =>
    val prop = Prop.forAll(frame)(f => same(Frame.fromBytes(Frame.toBytes(f)), f))
    PropertyCheck.run("BinaryRoundTrip", prop, minSuccessfulTests = 500).orThrow
  }

  Then(
    """a NET frame for {duration} on a stream is a 4-byte length followed by its binary form"""
  ) { (d: Duration) =>
    val f = Frame.Net(1, Tag(d.toNanos, 0))
    val b = Frame.toBytes(f)
    val w = Transport.framed(f)
    Steps.equal(java.nio.ByteBuffer.wrap(w).getInt, b.length, "length prefix")
    Steps.check(w.drop(4).sameElements(b), "the bytes after the length are the binary form")
  }

  Given("""an in-memory transport where the frame number k takes \(10 - k) × 5 ms""") { () =>
    memory = InMemoryTransport((_, _, f) =>
      f match
        case Frame.Hello(_, k) => ((10 - k.toInt) * 5).ms
        case _                 => Duration.Zero
    )
  }

  Given(
    """the source federate's connection closes without Done right after its message number {int}"""
  ) { (k: Int) =>
    crash = Some((0, k))
    transport = () => crashAfter(InMemoryTransport(), victim = 0, k)
  }

  Given("""the RTI closes its connections {duration} after it sent the start time""") {
    (d: Duration) =>
      rtiEnd = Some((d, false))
  }

  Given("""the RTI fails {duration} after it sent the start time""") { (d: Duration) =>
    rtiEnd = Some((d, true))
  }

  When("""the federation with that RTI runs {word} in real time with timeout {duration}""") {
    (where: String, d: Duration) =>
      val c = RunConfig(timeout = Some(d))
      fedConfig = Some(c)
      val main = federation()
      val n = Assembly.of(federation()).federates.size
      val (after, abort) = rtiEnd.getOrElse(sys.error("no early end of the RTI"))
      val addresses = where match
        case "in-memory" => None
        case "over-TCP"  => Some(loopback(n))
        case other       => sys.error(s"no transport $other")
      try
        fedResults = limited(30)(
          family.runFederationRtiEnds(main, c, transport(), addresses, after, abort)
        )
      catch case e: Exception => fedError = Some(e)
  }

  Then("""every federate ends one microstep after a tag it began, before {duration}""") {
    (d: Duration) =>
      val _ = fedMerged
      fedResults.foreach { r =>
        Steps.check(
          r.finalTag.microstep == 1 && r.finalTag.time < d.toNanos,
          s"final tag ${r.finalTag}"
        )
      }
  }

  Given("""an in-memory transport without latency""") { () =>
    memory = InMemoryTransport()
  }

  private def join1(): Unit =
    val _ = memory.join(1, (_, f) => received.put(f))

  private def sendFrames(from: Int, to: Int): Unit =
    val e = memory.join(0, (_, _) => ())
    (from to to).foreach(k => e.send(1, Frame.Hello(0, k.toLong)))

  When("""node 0 sends frames number {int} to {int} to node 1, which has joined""") {
    (a: Int, b: Int) =>
      join1()
      sendFrames(a, b)
  }

  When("""node 0 sends frames number {int} to {int} to node 1, which has not joined""") {
    (a: Int, b: Int) =>
      sendFrames(a, b)
      // Every frame is due before node 1 joins.
      Thread.sleep(50)
      Steps.equal(received.size, 0, "frames received before join")
  }

  When("""node 1 joins the transport""") { () => join1() }

  Then("""node 1 receives the frames number {int} to {int} in that order""") { (a: Int, b: Int) =>
    val got = (a to b).map { _ =>
      Option(received.poll(10, TimeUnit.SECONDS))
        .getOrElse(throw AssertionError("a frame is missing"))
    }
    memory.shutdown()
    Steps.equal(
      got.toVector,
      (a to b).toVector.map(k => Frame.Hello(0, k.toLong)),
      "frames in order"
    )
  }

  Given(
    """a federation with its RTI at 127.0.0.1:15999, federate a at 10.0.0.7:15046 and federate b without a host"""
  ) { () => placed = Some(Assembly.of(cap.Program.coreOf(Placed(None)))) }

  Given(
    """a federation with its RTI at 127.0.0.1:15999, federate a at 10.0.0.7:15046 and federate b at 10.0.0.8:15047"""
  ) { () => placed = Some(Assembly.of(cap.Program.coreOf(Placed(Some(Host("10.0.0.8", 15047)))))) }

  Then("""the node addresses are {string}""") { (exp: String) =>
    val got = addrs.toVector
      .sortBy(_._1)
      .map((n, h) => s"${if n == Transport.Rti then "RTI" else n.toString} $h")
    Steps.equal(got.mkString(", "), exp, "addresses")
  }

  Then("""the port check of the node addresses fails with a message containing {string}""") {
    (text: String) =>
      try
        Transport.checkPorts(addrs)
        throw AssertionError("the check passed")
      catch
        case e: ReactorError =>
          Steps.check(e.getMessage.contains(text), s"message: ${e.getMessage}")
  }

  Then("""the port check of the node addresses passes""") { () => Transport.checkPorts(addrs) }

  private def runTcp(c: RunConfig): Unit =
    fedConfig = Some(c)
    val main = federation()
    val n = Assembly.of(federation()).federates.size
    val wrap = (t: Transport) => crash.fold(t)((v, k) => crashAfter(t, v, k))
    try fedResults = limited(30)(family.runFederationTcp(main, c, loopback(n), wrap))
    catch case e: Exception => fedError = Some(e)

  When("""the federation runs over TCP in fast mode with timeout {duration}""") { (d: Duration) =>
    runTcp(RunConfig(fast = true, timeout = Some(d)))
  }

  When("""the federation runs over TCP in real time with timeout {duration}""") { (d: Duration) =>
    runTcp(RunConfig(timeout = Some(d)))
  }
