package reactors.features.steps

import reactors.*
import reactors.features.Steps

import java.util.concurrent.{Executors, TimeUnit}

/** Helpers of the federation, transport and interplay steps. */
object FederationSupport:

  /** Runs `f` on a daemon thread with a time limit: a hang fails the scenario, not the build. */
  def limited[A](seconds: Int)(f: => A): A =
    val pool = Executors.newSingleThreadExecutor { r =>
      val t = Thread(r)
      t.setDaemon(true)
      t
    }
    try pool.submit(() => f).get(seconds.toLong, TimeUnit.SECONDS)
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
    * trace. Decentralized (LF, reactor-c): all federates end at one tag at or after the twin's, and
    * the trace up to the twin's final tag is the twin's.
    */
  def stoppedLikeTwin(c: Coordination, f: Vector[RunResult], t: RunResult): Unit =
    val tags = f.map(_.finalTag).distinct
    val all = merged(f)
    Steps.equal(tags.size, 1, s"final tags of the federates $tags")
    if c == Coordination.Centralized then
      Steps.equal(tags, Vector(t.finalTag), "final tag vs the twin")
      Steps.equal(norm(all), norm(t), "trace vs the twin")
    else
      Steps.check(lteq(t.finalTag, tags.head), s"$tags is before the twin's ${t.finalTag}")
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

  def show(vs: Vector[(Tag, Int)]): String =
    vs.map { (t, v) =>
      val ms = t.time / 1000000L
      if t.microstep == 0 then s"$ms ms: $v" else s"$ms ms microstep ${t.microstep}: $v"
    }.mkString(", ")
