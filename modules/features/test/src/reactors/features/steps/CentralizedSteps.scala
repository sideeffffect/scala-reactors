package reactors.features.steps

import reactors.*
import reactors.features.Steps

import scala.collection.mutable

import FederationSupport.*

/** A transport for the RTI alone: frames go in by hand on the caller's thread; what the RTI sends
  * is recorded.
  */
final class CaptureTransport extends Transport:
  var deliver: (Int, Frame) => Unit = (_, _) => ()
  val sent = mutable.ArrayBuffer.empty[(Int, Frame)]
  def join(me: Int, d: (Int, Frame) => Unit): Endpoint =
    deliver = d
    new Endpoint:
      def send(to: Int, f: Frame): Unit = sent += (to -> f)
      def close(): Unit = ()

/** Steps of `features/017-federation-centralized`. */
trait CentralizedSteps extends FederationSteps:

  private var rtiAsm: Option[Assembly] = None
  private var capture = CaptureTransport()
  private var rti: Option[Rti] = None
  private val rtiEnds = mutable.ArrayBuffer.empty[RtiEnd]

  private def asm: Assembly = rtiAsm.getOrElse(sys.error("no RTI"))
  private def at(d: Duration): Tag = Tag(d.toNanos, 0)
  private def framesTo(i: Int): Vector[Frame] =
    capture.sent.collect { case (`i`, f) => f }.toVector
  private def grantsTo(i: Int): Vector[Frame.Grant] =
    framesTo(i).collect { case g: Frame.Grant => g }

  Given("""the RTI of the federated {word} with {word} coordination, fed by hand""") {
    (prog: String, c: String) =>
      prog match
        case "pipeline" =>
          fedProgram = Some(FedProgram.Pipeline(coordination(c), Some(5.ms), None, 0))
        case "loop" => fedProgram = Some(FedProgram.Loop(coordination(c), None, Duration.Zero))
        case "sourced-loop" =>
          val coord = coordination(c)
          customFederation = Some(() => FedPorts.SourcedLoop(coord))
          fedCoordination = Some(coord)
        case other => throw AssertionError(s"no federated program $other")
      val a = Assembly.of(federation())
      rtiAsm = Some(a)
      capture = CaptureTransport()
      rti = Some(Rti(a, capture, Duration.Zero, e => rtiEnds += e))
  }

  When("""federate {int} says hello with clock {duration}""") { (i: Int, d: Duration) =>
    capture.deliver(i, Frame.Hello(i, d.toNanos))
  }

  When("""every federate says hello with clock {duration}""") { (d: Duration) =>
    asm.federates.indices.foreach(i => capture.deliver(i, Frame.Hello(i, d.toNanos)))
  }

  When("""federate {int} sends NET {duration}""") { (i: Int, d: Duration) =>
    capture.deliver(i, Frame.Net(i, at(d)))
  }

  When("""federate {int} sends LTC {duration}""") { (i: Int, d: Duration) =>
    capture.deliver(i, Frame.Ltc(i, at(d)))
  }

  When("""the source sends a message for {duration} to the relay""") { (d: Duration) =>
    val edge = asm.links.find(e => asm.federateOf(asm.portOwner(e.dst)) == 1).get.id
    capture.deliver(0, Frame.Msg(edge, Some(at(d)), Codec[Int].encode(1)))
  }

  When("""federate {int} requests stop at {duration}""") { (i: Int, d: Duration) =>
    capture.deliver(i, Frame.StopRequest(i, at(d)))
  }

  When("""federate {int} replies to the stop query with {duration}""") { (i: Int, d: Duration) =>
    capture.deliver(i, Frame.StopReply(i, at(d)))
  }

  When("""federate {int} resigns""") { (i: Int) =>
    capture.deliver(i, Frame.Done(i))
  }

  When("""the connection to federate {int} closes""") { (i: Int) =>
    capture.deliver(i, Frame.Lost(i))
  }

  When("""every federate resigns""") { () =>
    asm.federates.indices.foreach(i => capture.deliver(i, Frame.Done(i)))
  }

  When("""the RTI closes""") { () => rti.get.close() }

  Then("""the RTI has reported one end: closed early""") { () =>
    Steps.equal(rtiEnds.toVector, Vector(RtiEnd.Closed), "ends of the RTI")
  }

  Then("""the RTI has reported one end: finished, without lost or failed federates""") { () =>
    Steps.equal(rtiEnds.toVector, Vector(RtiEnd.Finished(Set.empty, Set.empty)), "ends of the RTI")
  }

  Then("""the RTI counts federate {int} as lost""") { (i: Int) =>
    Steps.equal(rti.get.lost, Set(i), "lost federates")
  }

  When("""federate {int} reports failure""") { (i: Int) =>
    capture.deliver(i, Frame.Failed(i))
  }

  Then("""the RTI counts federate {int} as failed""") { (i: Int) =>
    Steps.equal(rti.get.failed, Set(i), "failed federates")
  }

  Then("""the RTI counts no federate as failed""") { () =>
    Steps.equal(rti.get.failed, Set.empty[Int], "failed federates")
  }

  Then("""the RTI counts no federate as lost""") { () =>
    Steps.equal(rti.get.lost, Set.empty[Int], "lost federates")
  }

  Then("""the RTI sends the start time {duration} to every federate, once""") { (d: Duration) =>
    asm.federates.indices.foreach { i =>
      Steps.equal(
        framesTo(i).collect { case s: Frame.Start => s },
        Vector(Frame.Start(d.toNanos)),
        s"start frames to $i"
      )
    }
  }

  Then("""the RTI sends no start time""") { () =>
    Steps.equal(
      capture.sent.collect { case (_, s: Frame.Start) => s }.toVector,
      Vector.empty,
      "start frames"
    )
  }

  Then("""the RTI grants federate {int} no tag at or after {duration}""") { (i: Int, d: Duration) =>
    val late = grantsTo(i).filter(g => Ordering[Tag].gteq(g.tag, at(d)))
    Steps.equal(late, Vector.empty, s"grants to $i at or after $d")
  }

  Then("""the RTI grants federate {int} TAG {duration}""") { (i: Int, d: Duration) =>
    Steps.check(
      grantsTo(i).contains(Frame.Grant(at(d), provisional = false)),
      s"grants to $i: ${grantsTo(i)}"
    )
  }

  // reactor-c `lf_tag_latest_earlier`: (d - 1 ns, largest microstep).
  Then("""the RTI grants federate {int} TAG just before {duration}""") { (i: Int, d: Duration) =>
    Steps.check(
      grantsTo(i).contains(Frame.Grant(at(d).latestEarlier, provisional = false)),
      s"grants to $i: ${grantsTo(i)}"
    )
  }

  Then("""the RTI grants federate {int} TAG just before {duration} once""") {
    (i: Int, d: Duration) =>
      Steps.equal(
        grantsTo(i).count(_ == Frame.Grant(at(d).latestEarlier, provisional = false)),
        1,
        s"grants to $i: ${grantsTo(i)}"
      )
  }

  Then("""the RTI grants federate {int} TAG forever""") { (i: Int) =>
    Steps.check(
      grantsTo(i).contains(Frame.Grant(Tag.Forever, provisional = false)),
      s"grants to $i: ${grantsTo(i)}"
    )
  }

  Then("""the RTI's last grant to federate {int} is TAG just before {duration}""") {
    (i: Int, d: Duration) =>
      Steps.equal(
        grantsTo(i).lastOption,
        Some(Frame.Grant(at(d).latestEarlier, provisional = false)),
        s"grants to $i"
      )
  }

  Then("""the RTI's last grant to federate {int} is TAG {duration}""") { (i: Int, d: Duration) =>
    Steps.equal(
      grantsTo(i).lastOption,
      Some(Frame.Grant(at(d), provisional = false)),
      s"grants to $i"
    )
  }

  Then("""the RTI grants federate {int} TAG {duration} once""") { (i: Int, d: Duration) =>
    Steps.equal(
      grantsTo(i).count(_ == Frame.Grant(at(d), provisional = false)),
      1,
      s"grants to $i: ${grantsTo(i)}"
    )
  }

  Then("""the RTI grants federate {int} PTAG {duration} once""") { (i: Int, d: Duration) =>
    Steps.equal(
      grantsTo(i).count(_ == Frame.Grant(at(d), provisional = true)),
      1,
      s"grants to $i: ${grantsTo(i)}"
    )
  }

  Then("""the RTI grants federate {int} no PTAG""") { (i: Int) =>
    Steps.equal(grantsTo(i).filter(_.provisional), Vector.empty, s"PTAGs to $i")
  }

  Then("""the RTI grants federate {int} no PTAG {duration}""") { (i: Int, d: Duration) =>
    Steps.equal(
      grantsTo(i).filter(_ == Frame.Grant(at(d), provisional = true)),
      Vector.empty,
      s"PTAGs to $i"
    )
  }

  Then("""the RTI grants federate {int} no TAG""") { (i: Int) =>
    Steps.equal(grantsTo(i).filterNot(_.provisional), Vector.empty, s"TAGs to $i")
  }

  Then("""the RTI sends no grant""") { () =>
    Steps.equal(
      capture.sent.collect { case (i, g: Frame.Grant) => i -> g }.toVector,
      Vector.empty,
      "grants"
    )
  }

  Then("""the RTI sends every federate {int} stop query for {duration}""") {
    (n: Int, d: Duration) =>
      asm.federates.indices.foreach { i =>
        val qs = framesTo(i).collect { case q: Frame.StopQuery => q }
        Steps.equal(qs, Vector.fill(n)(Frame.StopQuery(at(d))), s"stop queries to $i")
      }
  }

  Then("""the RTI grants stop at {duration} to every federate""") { (d: Duration) =>
    asm.federates.indices.foreach { i =>
      Steps.equal(
        framesTo(i).collect { case g: Frame.StopGranted => g },
        Vector(Frame.StopGranted(at(d))),
        s"stop grants to $i"
      )
    }
  }

  Then("""the RTI grants stop at {duration} to federates {int} and {int}""") {
    (d: Duration, a: Int, b: Int) =>
      Vector(a, b).foreach { i =>
        Steps.equal(
          framesTo(i).collect { case g: Frame.StopGranted => g },
          Vector(Frame.StopGranted(at(d))),
          s"stop grants to $i"
        )
      }
  }

  Then("""the RTI grants no stop""") { () =>
    Steps.equal(
      capture.sent.collect { case (i, g: Frame.StopGranted) => i -> g }.toVector,
      Vector.empty,
      "stop grants"
    )
  }

  // Stop consensus end to end

  // reactor-c `bounded_NET`.
  private var recording: Option[Recording] = None

  Given("""every frame sent is recorded with the sender's clock""") { () =>
    transport = () =>
      val r = Recording(InMemoryTransport())
      recording = Some(r)
      r
  }

  When(
    """the federation runs in memory in real time with timeout {duration} and still runs after {duration}"""
  ) { (d: Duration, wait: Duration) =>
    fedConfig = Some(RunConfig(timeout = Some(d)))
    val main = federation()
    val t = transport()
    val ended =
      try
        val _ = limitedMillis(wait.toNanos / 1000000L)(family.runFederation(main, cfg, t))
        true
      catch case _: java.util.concurrent.TimeoutException => false
    Steps.check(!ended, s"the federation ended within $wait")
  }

  Then("""federate {int} sends link messages only at \({duration}, {int})""") {
    (i: Int, d: Duration, m: Int) =>
      val tags = recording.getOrElse(sys.error("no recording")).linkTags(i).distinct
      Steps.equal(tags, Vector(Tag(d.toNanos, m.toLong)), s"tags of the link messages of $i")
  }

  private def nets(i: Int): Vector[(Long, Tag)] =
    val ns = recording.getOrElse(sys.error("no recording")).nets(i)
    Steps.check(ns.nonEmpty, s"no NET from federate $i")
    ns

  Then("""federate {int} sends a NET above its clock""") { (i: Int) =>
    val ns = nets(i)
    Steps.check(ns.exists((at, t) => t.time > at), s"NETs (clock, tag): $ns")
  }

  private def rec: Recording = recording.getOrElse(sys.error("no recording"))
  private def pulls(i: Int): Int =
    rec.to(i).count { case _: Frame.Pull | _: Frame.PullNet => true; case _ => false }

  Then("""federate {int} gets a pull""") { (i: Int) =>
    Steps.check(pulls(i) > 0, s"no pull to federate $i")
  }

  Then("""no federate gets a pull""") { () =>
    import scala.jdk.CollectionConverters.*
    val ps = rec.sent.asScala.toVector.collect {
      case (_, _, to, f @ (_: Frame.Pull | _: Frame.PullNet)) => to -> f
    }
    Steps.equal(ps, Vector.empty, "pulls (to, frame)")
  }

  Then("""federate {int} gets at most {int} pull(s)""") { (i: Int, k: Int) =>
    Steps.check(pulls(i) <= k, s"${pulls(i)} pulls to federate $i")
  }

  Then("""federate {int} sends at most {int} horizons and {int} NETs""") {
    (i: Int, h: Int, k: Int) =>
      val fs = rec.from(i)
      val known = fs.count { case _: Frame.Known => true; case _ => false }
      val net = fs.count { case _: Frame.Net => true; case _ => false }
      Steps.check(known <= h && net <= k, s"federate $i sent $known horizons and $net NETs")
  }

  Then("""every NET of federate {int} is below its clock plus {duration}""") {
    (i: Int, d: Duration) =>
      val ns = nets(i)
      val over = ns.filter((at, t) => t.time > at + d.toNanos - 1)
      Steps.equal(over, Vector.empty, s"NETs (clock, tag) at or above the clock + $d")
  }

  Then("""federate {int} sends NET {duration} while its clock is below {duration}""") {
    (i: Int, net: Duration, clock: Duration) =>
      val start = fedResults.head.startTime
      val ns = nets(i)
      Steps.check(
        ns.exists((at, t) => t == Tag(start + net.toNanos, 0) && at < start + clock.toNanos),
        s"NETs (clock, tag) relative to the start: ${ns
            .map((a, t) => (a - start, t.relativeTo(start)))}"
      )
  }

  Given("""every stop-consensus frame takes {duration} on the in-memory transport""") {
    (d: Duration) =>
      transport = () => stopLatency(d)
  }

  Then("""the federation stopped like the program without federates""") { () =>
    val _ = fedMerged
    val slack = Assembly.of(federation()).links.flatMap(_.delay).maxOption
    stoppedLikeTwin(coordinationOf, fedResults, twinResult, slack.getOrElse(Duration.Zero))
  }
