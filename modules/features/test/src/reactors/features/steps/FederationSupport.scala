package reactors.features.steps

import reactors.*
import reactors.features.Steps

import java.util.concurrent.{Executors, TimeUnit}

/** Helpers of the federation, transport and interplay steps. */
object FederationSupport:

  /** Runs `f` on a daemon thread with a time limit: a hang fails the scenario, not the build. */
  def limited[A](seconds: Int)(f: => A): A = limitedMillis(seconds * 1000L)(f)

  def limitedMillis[A](millis: Long)(f: => A): A =
    val pool = Executors.newSingleThreadExecutor { r =>
      val t = Thread(r)
      t.setDaemon(true)
      t
    }
    try pool.submit(() => f).get(millis, TimeUnit.MILLISECONDS)
    catch case e: java.util.concurrent.ExecutionException => throw e.getCause
    finally pool.shutdownNow().forEach(_ => ())

  /** Free loopback ports for the RTI and `n` federates, chosen by the OS (ephemeral): two JVMs that
    * run the families at the same time get different ports.
    */
  def loopback(n: Int): Map[Int, Host] =
    val sockets = (0 to n).map(_ => java.net.ServerSocket(0))
    try
      (Transport.Rti +: (0 until n))
        .zip(sockets)
        .map((i, s) => i -> Host("127.0.0.1", s.getLocalPort))
        .toMap
    finally sockets.foreach(_.close())

  /** One result of all federates, as a generated `main` prints it. */
  def merged(rs: Vector[RunResult]): RunResult = Engine.merge(rs.map(_.startTime).min, rs)

  /** An in-memory transport where each link message (`Msg`) takes `d`; other frames none. */
  def msgLatency(d: Duration): InMemoryTransport = InMemoryTransport((_, _, f) =>
    f match
      case _: Frame.Msg => d
      case _            => Duration.Zero
  )

  /** An in-memory transport that delivers each link message (`Msg`) at its tag's time plus `d` (at
    * once if it is sent later); other frames take no time. The delivery time does not depend on how
    * late the sender ran.
    */
  def msgAtTag(d: Duration): InMemoryTransport = InMemoryTransport((_, _, f) =>
    f match
      case Frame.Msg(_, Some(t), _) =>
        Duration.nanos(math.max(0L, t.time + d.toNanos - Engine.wallNanos()))
      case _ => Duration.Zero
  )

  /** `base`, but federate `victim` crashes right after it sends its `k`-th link message: its
    * connection closes without `Done`, its later frames are lost, and the nodes it sent to get
    * [[Frame.Lost]]. Its program runs on alone.
    */
  def crashAfter(base: Transport, victim: Int, k: Int): Transport = new Transport:
    def join(me: Int, deliver: (Int, Frame) => Unit): Endpoint =
      val e = base.join(me, deliver)
      if me != victim then e
      else
        new Endpoint:
          private var msgs = 0
          private var crashed = false
          def send(to: Int, f: Frame): Unit = synchronized {
            if !crashed then
              e.send(to, f)
              if f.isInstanceOf[Frame.Msg] then
                msgs += 1
                if msgs == k then close()
          }
          def close(): Unit = synchronized {
            if !crashed then
              crashed = true
              e.close()
          }

  /** `base`, recording each frame a node receives (`(wall ns, to, from, frame)`). The clock is read
    * after the node's handler returns: a federate that reads its clock later than that time sees
    * the frame.
    */
  final class Delivered(base: Transport) extends Transport:
    val got = java.util.concurrent.ConcurrentLinkedQueue[(Long, Int, Int, Frame)]()
    def join(me: Int, deliver: (Int, Frame) => Unit): Endpoint =
      base.join(
        me,
        (from, f) =>
          deliver(from, f)
          got.add((Engine.wallNanos(), me, from, f))
          ()
      )

  /** `base`, recording each frame a node sends with the wall clock (ns) at the send. */
  final class Recording(base: Transport) extends Transport:
    val sent = java.util.concurrent.ConcurrentLinkedQueue[(Long, Int, Int, Frame)]()
    def join(me: Int, deliver: (Int, Frame) => Unit): Endpoint =
      val e = base.join(me, deliver)
      new Endpoint:
        def send(to: Int, f: Frame): Unit =
          sent.add((Engine.wallNanos(), me, to, f))
          e.send(to, f)
        def close(): Unit = e.close()

    /** Tags of the link messages sent by federate `i`, relative to the start time. */
    def linkTags(i: Int): Vector[Tag] =
      import scala.jdk.CollectionConverters.*
      val all = sent.asScala.toVector
      val start = all
        .collectFirst { case (_, _, _, Frame.Start(t)) => t }
        .getOrElse(throw AssertionError("no start frame"))
      all.collect { case (_, `i`, _, Frame.Msg(_, Some(t), _)) => t.relativeTo(start) }

    /** Frames sent by node `i`, and to node `i`. */
    def from(i: Int): Vector[Frame] =
      import scala.jdk.CollectionConverters.*
      sent.asScala.toVector.collect { case (_, `i`, _, f) => f }
    def to(i: Int): Vector[Frame] =
      import scala.jdk.CollectionConverters.*
      sent.asScala.toVector.collect { case (_, _, `i`, f) => f }

    /** NETs sent by federate `i`: (clock at the send, tag), without `forever`. */
    def nets(i: Int): Vector[(Long, Tag)] =
      import scala.jdk.CollectionConverters.*
      sent.asScala.toVector.collect {
        case (at, `i`, _, Frame.Net(_, t)) if t != Tag.Forever => at -> t
      }

  /** An in-memory transport where each stop-consensus frame takes `d`. */
  def stopLatency(d: Duration): InMemoryTransport = InMemoryTransport((_, _, f) =>
    f match
      case _: (Frame.StopRequest | Frame.StopQuery | Frame.StopReply | Frame.StopGranted) => d
      case _ => Duration.Zero
  )

  /** Trace in a canonical order: by tag, then reaction name. */
  def norm(r: RunResult): Vector[TraceEntry] = FedPrograms.norm(r)

  private def lteq(a: Tag, b: Tag) = Ordering[Tag].lteq(a, b)

  /** The stop contract against the program without federates. Centralized: the same final tag and
    * trace. Decentralized (LF, reactor-c): all federates end at one tag, from the twin's final tag
    * (t, m) up to (t + slack, m), and the trace up to the twin's final tag is the twin's. `slack`
    * is the largest `after` of the links: a receiver may begin a tag up to that delay past the stop
    * tag before the stop query reaches it (reactor-c counteroffer). A stop that is ignored runs to
    * the timeout and fails.
    */
  def stoppedLikeTwin(c: Coordination, f: Vector[RunResult], t: RunResult, slack: Duration): Unit =
    val tags = f.map(_.finalTag).distinct
    val all = merged(f)
    Steps.equal(tags.size, 1, s"final tags of the federates $tags")
    if c == Coordination.Centralized || slack == Duration.Zero then
      Steps.equal(tags, Vector(t.finalTag), "final tag vs the twin")
      Steps.equal(norm(all), norm(t), "trace vs the twin")
    else
      val last = Tag(t.finalTag.time + slack.toNanos, t.finalTag.microstep)
      Steps.check(lteq(t.finalTag, tags.head), s"$tags is before the twin's ${t.finalTag}")
      Steps.check(lteq(tags.head, last), s"$tags is after $last (twin's end + $slack)")
      Steps.equal(
        norm(all).filter(e => lteq(e.tag, t.finalTag)),
        norm(t),
        "trace up to the twin's end"
      )

  /** `"decentralized"` or `"centralized"`. */
  def coordination(s: String): Coordination =
    Coordination.values
      .find(_.toString.equalsIgnoreCase(s))
      .getOrElse(throw AssertionError(s"no coordination $s"))

  /** `"5 ms: 10, 30 ms microstep 1: 1"` as (relative tag, int) pairs. */
  def tagged(s: String): Vector[(Tag, Int)] =
    val One = """(\d+) ms(?: microstep (\d+))?: (-?\d+)""".r
    if s.trim.isEmpty then Vector.empty
    else
      s.split(", ").toVector.map {
        case One(ms, micro, v) =>
          Tag(ms.toLong * 1000000L, Option(micro).fold(0L)(_.toLong)) -> v.toInt
        case other => throw AssertionError(s"bad tagged value $other")
      }

  /** Values of `port` as (relative tag, int) pairs. */
  def ints(r: RunResult, port: String): Vector[(Tag, Int)] =
    r.valuesOf(port).map((t, v) => t -> v.asInstanceOf[Int])

  private val OneValue =
    s"""(${Steps.DurationRegex}|0)(?: microstep (\\d+))?: (.*)""".r

  /** `"1 us: 42, 1 us microstep 1: 42"` as (relative tag, value) pairs; values stay text. */
  def parseValues(s: String): Vector[(Tag, String)] =
    if s.trim.isEmpty then Vector.empty
    else
      s.split(", ").toVector.map {
        case OneValue(d, micro, v) =>
          val t = if d == "0" then 0L else Steps.duration(d).toNanos
          Tag(t, Option(micro).fold(0L)(_.toLong)) -> v
        case other => throw AssertionError(s"bad tagged value $other")
      }

  /** Tagged values in a canonical text form, for comparison. */
  def showValues(vs: Vector[(Tag, Any)]): String =
    vs.map { (t, v) =>
      val d = Duration.nanos(t.time).show
      if t.microstep == 0 then s"$d: $v" else s"$d microstep ${t.microstep}: $v"
    }.mkString(", ")

  def show(vs: Vector[(Tag, Int)]): String =
    vs.map { (t, v) =>
      val ms = t.time / 1000000L
      if t.microstep == 0 then s"$ms ms: $v" else s"$ms ms microstep ${t.microstep}: $v"
    }.mkString(", ")
