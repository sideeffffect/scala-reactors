package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Arbitrary, Gen, Prop}
import reactors.*
import reactors.features.{Steps, World}

import FederationSupport.*

/** Steps of `features/016-federation-decentralized`; also the federation programs and runs that
  * `017-federation-centralized`, `018-transports` and `019-feature-interplay` share.
  */
/** Types with derived codecs, for the codec round-trip scenario. */
object DerivedCodecs:
  final case class Point(x: Int, y: Double, label: String) derives Codec, CanEqual
  enum Shape derives Codec, CanEqual:
    case Circle(r: Double)
    case Box(p: Point, q: Point)
    case Empty
  final case class Bag(items: Vector[Shape], tag: Option[String], pair: (Int, Long))
      derives Codec,
        CanEqual

trait FederationSteps extends World:

  /** The program under test and the same program without federates. */
  protected enum FedProgram:
    case Pipeline(
        c: Coordination,
        after: Option[Duration],
        sinkMaxwait: Option[Duration],
        stopAt: Int,
        sinkAbsentAfter: Duration = Duration.Zero
    )
    case Loop(c: Coordination, maxwait: Option[Duration], absentAfter: Duration)

  protected var fedProgram: Option[FedProgram] = None
  protected var transport: () => Transport = () => InMemoryTransport()
  protected var fedConfig: Option[RunConfig] = None
  protected var fedResults: Vector[RunResult] = Vector.empty
  protected var fedError: Option[Throwable] = None
  private var asmResult: Either[Throwable, Assembly] = Left(AssertionError("not assembled"))
  private var plainRun: Either[Throwable, RunResult] = Left(AssertionError("not run"))
  private var badFederation = false

  protected def fedProg: FedProgram = fedProgram.getOrElse(sys.error("no federated program"))

  protected def updatePipeline(f: FedProgram.Pipeline => FedProgram.Pipeline): Unit =
    fedProg match
      case p: FedProgram.Pipeline => fedProgram = Some(f(p))
      case other                  => sys.error(s"not a pipeline: $other")

  protected def updateLoop(f: FedProgram.Loop => FedProgram.Loop): Unit =
    fedProg match
      case l: FedProgram.Loop => fedProgram = Some(f(l))
      case other              => sys.error(s"not a loop: $other")

  /** A federation of another feature's steps; overrides [[fedProgram]] when set. */
  protected var customFederation: Option[() => cap.Federation] = None

  /** The program without federates of [[customFederation]]. */
  protected var customTwin: Option[() => Any] = None

  /** The coordination of [[customFederation]]. */
  protected var fedCoordination: Option[Coordination] = None

  protected def coordinationOf: Coordination = fedCoordination.getOrElse(fedProg match
    case p: FedProgram.Pipeline => p.c
    case l: FedProgram.Loop     => l.c)

  /** The engine federation of `f`. */
  protected def coreFed(f: cap.Federation): Federation =
    cap.Program.coreOf(f).asInstanceOf[Federation]

  protected def federation(): Federation =
    coreFed(customFederation.fold(build(fedProg))(_()))

  private def build(p: FedProgram): cap.Federation = p match
    case FedProgram.Pipeline(c, a, mw, s, aa) => FedPrograms.Pipeline(c, a, mw, s, aa)
    case FedProgram.Loop(c, mw, aa)           => FedPrograms.Loop(c, mw, aa)

  protected def twin(): Reactor = cap.Program.coreOf(customTwin.fold(fedTwin())(_()))

  private def fedTwin(): Any = fedProg match
    case FedProgram.Pipeline(_, a, _, s, _) => FedPrograms.PipelineTwin(a, s)
    case FedProgram.Loop(_, _, _)           => FedPrograms.LoopTwin()

  protected def cfg: RunConfig = fedConfig.getOrElse(sys.error("the federation has not run"))

  protected def fedMerged: RunResult =
    fedError.foreach(e => throw AssertionError(s"the federation failed: $e", e))
    merged(fedResults)

  protected def twinResult: RunResult = family.runSync(twin(), cfg)

  protected def runFed(c: RunConfig, startDelay: Duration = Duration.Zero): Unit =
    fedConfig = Some(c)
    val main = federation()
    val t = transport()
    try fedResults = limited(20)(family.runFederation(main, c, t, startDelay))
    catch case e: Exception => fedError = Some(e)

  Given("""the federated pipeline with {word} coordination""") { (c: String) =>
    fedProgram = Some(FedProgram.Pipeline(coordination(c), Some(5.ms), None, 0))
  }

  Given("""the federated loop with {word} coordination""") { (c: String) =>
    fedProgram = Some(FedProgram.Loop(coordination(c), None, Duration.Zero))
  }

  Given("""the relay-to-sink link has no after delay""") { () =>
    updatePipeline(_.copy(after = None))
  }

  Given("""the sink federate has maxwait {duration}""") { (d: Duration) =>
    updatePipeline(_.copy(sinkMaxwait = Some(d)))
  }

  Given("""the relay-to-sink link has after {duration}""") { (d: Duration) =>
    updatePipeline(_.copy(after = Some(d)))
  }

  Given("""the relay-to-sink link has absent_after {duration}""") { (d: Duration) =>
    updatePipeline(_.copy(sinkAbsentAfter = d))
  }

  Given("""the source federate requests stop when it sends its third value""") { () =>
    updatePipeline(_.copy(stopAt = 3))
  }

  Given("""the counter federate has maxwait {duration}""") { (d: Duration) =>
    updateLoop(_.copy(maxwait = Some(d)))
  }

  Given("""the response link has absent_after forever""") { () =>
    updateLoop(_.copy(absentAfter = Duration.Forever))
  }

  /** Frames as the nodes received them, when the transport was set by the latency step. */
  protected var deliveries: Option[Delivered] = None

  Given("""every link message takes {duration} on the in-memory transport""") { (d: Duration) =>
    transport = () =>
      val t = Delivered(msgLatency(d))
      deliveries = Some(t)
      t
  }

  Given("""every link message reaches its receiver {duration} after its tag's time""") {
    (d: Duration) =>
      transport = () =>
        val t = Delivered(msgAtTag(d))
        deliveries = Some(t)
        t
  }

  When("""the federation runs in memory in fast mode with timeout {duration}""") { (d: Duration) =>
    runFed(RunConfig(fast = true, timeout = Some(d)))
  }

  When("""the federation runs in memory in real time with timeout {duration}""") { (d: Duration) =>
    runFed(RunConfig(timeout = Some(d)))
  }

  When(
    """the federation runs in memory in real time with timeout {duration} and start delay {duration}"""
  ) { (d: Duration, delay: Duration) =>
    runFed(RunConfig(timeout = Some(d)), delay)
  }

  Then("""the federation trace equals the trace of the program without federates""") { () =>
    val f = fedMerged
    Steps.equal(norm(f), norm(twinResult), "federation trace vs the program without federates")
  }

  /** The one final tag of all federates, which must come from a stop request (microstep > 0). */
  protected def requestedStopTag: Tag =
    val _ = fedMerged
    fedResults.map(_.finalTag).distinct match
      case Vector(s) if s.microstep > 0 => s
      case other => throw AssertionError(s"no common stop tag from a stop request: $other")

  // reactor-c waits 0 for unknown inputs at a stop tag from a stop request: there an input may be
  // assumed absent, so the federation runs a subsequence of the twin's reactions.
  Then(
    """the federation trace equals the trace of the program without federates, but at the stop tag inputs may be absent"""
  )(() => equalsTwinUpToStopTag(missingInputAtStop = false))

  // LF's Gather exits on a missing input; its port reports a fault. At the stop tag that is the race
  // the LF test's comment names ("we can't count on communication completing").
  Then(
    """the federation trace equals the trace of the program without federates, but at the stop tag inputs may be absent and Gather may report a missing input"""
  )(() => equalsTwinUpToStopTag(missingInputAtStop = true))

  private def equalsTwinUpToStopTag(missingInputAtStop: Boolean): Unit =
    val stop = requestedStopTag
    val f = norm(fedMerged).filterNot(e =>
      missingInputAtStop && e.tag == stop && e.toString.contains("missing input")
    )
    val t = norm(twinResult)
    val before = (e: TraceEntry) => Ordering[Tag].lt(e.tag, stop)
    Steps.equal(f.filter(before), t.filter(before), "trace before the stop tag vs the twin")
    Steps.check(t.forall(e => Ordering[Tag].lteq(e.tag, stop)), s"the twin runs past $stop")
    val (fs, ts) = (f.filter(_.tag == stop), t.filter(_.tag == stop))
    Steps.check(subsequence(fs, ts), s"at the stop tag $fs is no subsequence of the twin's $ts")

  @annotation.tailrec
  private def subsequence[A](a: Vector[A], b: Vector[A]): Boolean =
    if a.isEmpty then true
    else if b.isEmpty then false
    else if a.head == b.head then subsequence(a.tail, b.tail)
    else subsequence(a, b.tail)

  Then("""every federate ends at the final tag of the program without federates""") { () =>
    val _ = fedMerged
    Steps.equal(fedResults.map(_.finalTag).distinct, Vector(twinResult.finalTag), "final tags")
  }

  Then("""the sink sees {string}""") { (exp: String) =>
    Steps.equal(
      show(ints(fedMerged, "main.sink.seen")),
      show(tagged(exp)),
      "values seen by the sink"
    )
  }

  Then(
    """some messages are tardy at the sink, each delivered one microstep after a tag of the sink, intended for microstep 0 of a multiple of 10 ms"""
  ) { () =>
    val r = fedMerged
    val late = r.valuesOf("main.sink.late").map((t, i) => t -> i.asInstanceOf[Tag])
    Steps.check(late.nonEmpty, s"no tardy message:\n${norm(r).mkString("\n")}")
    val ms = 1000000L
    late.foreach { (t, i) =>
      // The source sends at (10 ms × k, 0); no `after` on the link.
      Steps.check(i.microstep == 0 && i.time % (10 * ms) == 0, s"intended tag $i")
      Steps.check(Ordering[Tag].lt(i, t), s"delivered at $t, not after the intended $i")
    }
    // reactor-c `handle_tagged_message`: current + 1 microstep, then past the port's last known
    // status. The sink's own tags are its timer's (10 ms × k, 0), so the tardy messages delivered
    // at one time take the microsteps 1, 2, ... in order.
    late.groupBy(_._1.time).foreach { (time, ds) =>
      Steps.check(time % (10 * ms) == 0, s"delivered at $time ns, not a tag of the sink")
      Steps.equal(
        ds.map(_._1.microstep),
        (1L to ds.size.toLong).toVector,
        s"microsteps at $time ns"
      )
    }
  }

  Then("""the sink's reaction body never runs""") { () =>
    Steps.equal(fedMerged.valuesOf("main.sink.seen"), Vector.empty, "values seen on time")
  }

  Then("""the sink's reaction body runs {int} times""") { (n: Int) =>
    Steps.equal(fedMerged.valuesOf("main.sink.seen").size, n, "values seen on time")
  }

  Then("""no message is tardy at the sink""") { () =>
    Steps.equal(fedMerged.valuesOf("main.sink.late"), Vector.empty, "tardy messages")
  }

  // Load-free oracle of the wait inside a tag: the sink assumes the link absent only once its clock
  // passes the tag's time + maxwait + absent_after (`window`). A message delivered before that time is
  // known to the sink when it reads that clock value, so it must be on time, however far the
  // loaded machine lags; a message delivered later may be tardy. With the delay subtracted from
  // absent_after the deadline is the tag's time: a message that comes inside its tag is then tardy.
  Then(
    """every message that reaches the sink before its tag's time plus {duration} is on time, and at least one of them comes after its tag's time"""
  ) { (window: Duration) =>
    val r = fedMerged
    val got = deliveries.getOrElse(sys.error("no recorded deliveries")).got
    // Federates in declaration order: src, relay, sink.
    val sink = 2
    val msgs =
      scala.jdk.CollectionConverters.IteratorHasAsScala(got.iterator).asScala.toVector.collect {
        case (at, `sink`, _, Frame.Msg(_, Some(t), _)) =>
          (t.relativeTo(r.startTime), at - r.startTime)
      }
    val seen = r.valuesOf("main.sink.seen").map(_._1).toSet
    val late = r.valuesOf("main.sink.late").map(_._2.asInstanceOf[Tag]).toSet
    val inTime = msgs.filter((t, at) => at < t.time + window.toNanos)
    inTime.foreach { (t, at) =>
      Steps.check(
        seen.contains(t) && !late.contains(t),
        s"the message for $t reached the sink at ${at / 1000} us, before its deadline, but was tardy"
      )
    }
    Steps.check(
      inTime.exists((t, at) => at > t.time),
      s"no message came inside its tag before the deadline (intended tag, delivery ns): $msgs"
    )
  }

  Then("""some responses are tardy at the counter""") { () =>
    val r = fedMerged
    Steps.check(r.valuesOf("main.cp.late").nonEmpty, norm(r).mkString("\n"))
  }

  // Assembly and plain runs

  Given("""a federation with a plain connection between two federates""") { () =>
    badFederation = true
  }

  When("""the federation is assembled""") { () =>
    final class Bad extends cap.Federation():
      private val ra = FedPrograms.Relay()
      private val rb = FedPrograms.Relay()
      val a: cap.Federate[FedPrograms.Relay] = federate[FedPrograms.Relay](ra)
      val b: cap.Federate[FedPrograms.Relay] = federate[FedPrograms.Relay](rb)
      // A plain connection between the federates' reactors: the assembly rejects it.
      connect(ra.out, rb.in)
    asmResult =
      try Right(Assembly.of(if badFederation then coreFed(Bad()) else federation()))
      catch case e: Exception => Left(e)
  }

  Then("""the assembly fails with a message containing {string}""") { (text: String) =>
    asmResult match
      case Left(e: AssemblyError) =>
        Steps.check(e.getMessage.contains(text), s"message: ${e.getMessage}")
      case other => throw AssertionError(s"expected an assembly error, got $other")
  }

  Then("""the assembly has the federates {string}""") { (names: String) =>
    val asm = asmResult.fold(e => throw AssertionError(s"assembly failed: $e", e), identity)
    Steps.equal(asm.federates.map(_.name).mkString(", "), names, "federates")
  }

  When("""the federation runs as a plain program in fast mode with timeout {duration}""") {
    (d: Duration) =>
      plainRun =
        try Right(family.runSync(federation(), RunConfig(fast = true, timeout = Some(d))))
        catch case e: Exception => Left(e)
  }

  When(
    """the pipeline without federates runs as a plain program in fast mode with timeout {duration}"""
  ) { (d: Duration) =>
    plainRun =
      try Right(family.runSync(twin(), RunConfig(fast = true, timeout = Some(d))))
      catch case e: Exception => Left(e)
  }

  Then("""the plain run is rejected""") { () =>
    plainRun match
      case Left(_: ReactorError) => ()
      case other                 => throw AssertionError(s"expected a ReactorError, got $other")
  }

  Then("""the plain run succeeds""") { () =>
    plainRun.fold(e => throw AssertionError(s"the run failed: $e", e), _ => ())
  }

  // Codecs

  private def roundTrips[T](v: T)(using c: Codec[T]): Boolean = c.decode(c.encode(v)) == v

  Then(
    """for any Int, Long, Double, Boolean, String or Unit value, the link codec decodes the encoded value to the value"""
  ) { () =>
    val doubles = Arbitrary.arbitrary[Double].suchThat(!_.isNaN)
    val prop =
      Prop.forAll((i: Int) => roundTrips(i)) && Prop.forAll((l: Long) => roundTrips(l)) &&
        Prop.forAll(doubles)(d => roundTrips(d)) && Prop.forAll((b: Boolean) => roundTrips(b)) &&
        Prop.forAll((s: String) => roundTrips(s)) && Prop(roundTrips(()))
    PropertyCheck.run("CodecRoundTrip", prop, minSuccessfulTests = 100).orThrow
  }

  Then(
    """for any list of Int values, a codec made with Codec.via through a String decodes the encoded list to the list"""
  ) { () =>
    given Codec[Vector[Int]] = Codec.via[String, Vector[Int]](
      _.mkString(","),
      s => if s.isEmpty then Vector.empty else s.split(',').toVector.map(_.toInt)
    )
    val prop = Prop.forAll(Gen.listOf(Arbitrary.arbitrary[Int]).map(_.toVector))(roundTrips(_))
    PropertyCheck.run("CodecVia", prop, minSuccessfulTests = 100).orThrow
  }

  Then(
    """for any value of a case class, an enum and a container of them with derived codecs, the codec decodes the encoded value to the value"""
  ) { () =>
    import DerivedCodecs.*
    val doubles = Arbitrary.arbitrary[Double].suchThat(!_.isNaN)
    val point =
      for x <- Arbitrary.arbitrary[Int]; y <- doubles; l <- Arbitrary.arbitrary[String]
      yield Point(x, y, l)
    val shape = Gen.oneOf(
      doubles.map(Shape.Circle(_)),
      for p <- point; q <- point yield Shape.Box(p, q),
      Gen.const(Shape.Empty)
    )
    val bag =
      for
        items <- Gen.listOf(shape)
        tag <- Gen.option(Arbitrary.arbitrary[String])
        pair <- Arbitrary.arbitrary[(Int, Long)]
      yield Bag(items.toVector, tag, pair)
    val prop = Prop.forAll(point)(roundTrips(_)) && Prop.forAll(shape)(roundTrips(_)) &&
      Prop.forAll(bag)(roundTrips(_))
    PropertyCheck.run("CodecDerived", prop, minSuccessfulTests = 100).orThrow
  }

  // Process roles

  private def flags(s: String): List[String] = s.split(" ").toList.filter(_.nonEmpty)

  Then("""the flags {string} give the process role {string} and leave the flags {string}""") {
    (in: String, role: String, rest: String) =>
      import LfOptions.FederationRole
      val exp = role.split(" ").toList match
        case List("all")         => FederationRole.All
        case List("rti")         => FederationRole.Rti
        case List("federate", w) => FederationRole.Federate(w)
        case _                   => throw AssertionError(s"bad role $role")
      Steps.equal(LfOptions.federationRole(flags(in)), Right(exp -> flags(rest)), s"flags $in")
  }

  Then("""the flags {string} are rejected with a message containing {string}""") {
    (in: String, text: String) =>
      LfOptions.federationRole(flags(in)) match
        case Left(m)  => Steps.check(m.contains(text), s"message: $m")
        case Right(r) => throw AssertionError(s"accepted as $r")
  }

  Then("""selecting federate {string} gives index {int}""") { (w: String, i: Int) =>
    Steps.equal(LfOptions.federateIndex(Assembly.of(federation()), w), Right(i), s"federate $w")
  }

  Then("""selecting federate {string} fails with a message containing {string}""") {
    (w: String, text: String) =>
      LfOptions.federateIndex(Assembly.of(federation()), w) match
        case Left(m)  => Steps.check(m.contains(text), s"message: $m")
        case Right(i) => throw AssertionError(s"selected $i")
  }
