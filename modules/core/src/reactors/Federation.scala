package reactors

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8

/** Network address of a federate or of the RTI. Port 0 lets the transport choose. */
@caps.assumeSafe
final case class Host(address: String, port: Int = Host.DefaultPort) derives CanEqual:
  override def toString: String = s"$address:$port"

@caps.assumeSafe
object Host:
  /** Default RTI port of reactor-c. */
  val DefaultPort: Int = 15045

  /** This machine; the transport chooses the port. */
  val local: Host = Host("localhost", 0)

/** LF target property `coordination`. */
@caps.assumeSafe
enum Coordination derives CanEqual:
  /** Federates talk directly; `maxwait` and `absent_after` bound the waits (PTIDES style). */
  case Decentralized

  /** An RTI grants tag advances (TAG / PTAG) and forwards all messages. */
  case Centralized

/** Serialization of values that cross a federate boundary. A link needs one at compile time. */
@caps.assumeSafe
trait Codec[T]:
  def encode(v: T): Array[Byte]
  def decode(bytes: Array[Byte]): T

@caps.assumeSafe
object Codec:
  def apply[T](using c: Codec[T]): Codec[T] = c

  def instance[T](enc: T => Array[Byte], dec: Array[Byte] => T): Codec[T] = new Codec[T]:
    def encode(v: T): Array[Byte] = enc(v)
    def decode(bytes: Array[Byte]): T = dec(bytes)

  /** A codec through another type, for example a case class through a String. */
  def via[A, T](to: T => A, from: A => T)(using c: Codec[A]): Codec[T] =
    instance(v => c.encode(to(v)), b => from(c.decode(b)))

  given Codec[Int] =
    instance(v => ByteBuffer.allocate(4).putInt(v).array, ByteBuffer.wrap(_).getInt)
  given Codec[Long] =
    instance(v => ByteBuffer.allocate(8).putLong(v).array, ByteBuffer.wrap(_).getLong)
  given Codec[Double] =
    instance(v => ByteBuffer.allocate(8).putDouble(v).array, ByteBuffer.wrap(_).getDouble)
  given Codec[Boolean] = instance(v => Array(if v then 1.toByte else 0.toByte), _(0) != 0)
  given Codec[String] = instance(_.getBytes(UTF_8), String(_, UTF_8))
  given Codec[Unit] = instance(_ => Array.emptyByteArray, _ => ())

/** What a fault that no supervisor handles does in a federate. */
@caps.assumeSafe
enum OnUnhandledFault derives CanEqual:
  /** The whole federation stops at one tag (stop consensus; feature 019, this project's default).
    */
  case StopFederation

  /** The federate fails alone, as a reactor-c federate that exits with an error: it sends `Failed`
    * to the RTI and closes its connections. The other federates run on; its inputs to them are
    * absent after its last message.
    */
  case FailFederate

/** Placement and coordination contract of one federate. `maxwait = None`: wait forever for inputs
  * (the meaning of `@maxwait` on an enclave).
  */
@caps.assumeSafe
final case class FederateSpec(
    host: Host,
    maxwait: Option[Duration],
    onUnhandledFault: OnUnhandledFault = OnUnhandledFault.StopFederation
)

/** Some federates of a run failed (sent `Failed`, or their run threw); the others ran to their end.
  * reactor-c's RTI then exits with an error. Indexed by federate.
  */
@caps.assumeSafe
final case class FederationFailed(failed: Map[Int, Throwable], results: Map[Int, RunResult])
    extends RuntimeException(
      failed.toVector
        .sortBy(_._1)
        .map((i, e) => s"federate $i failed: ${e.getMessage}")
        .mkString("; ")
    )

@caps.assumeSafe
object FederationFailed:
  /** The results of a run, or [[FederationFailed]] if a federate failed. */
  def collect(
      outcomes: Vector[Either[Throwable, RunResult]]
  ): Either[Throwable, Vector[RunResult]] =
    val failed = outcomes.zipWithIndex.collect { case (Left(e), i) => i -> e }.toMap
    if failed.isEmpty then Right(outcomes.collect { case Right(r) => r })
    else
      Left(
        FederationFailed(
          failed,
          outcomes.zipWithIndex.collect { case (Right(r), i) => i -> r }.toMap
        )
      )

/** Contract of a connection between federates: how values travel and how long a receiver waits for
  * one at a tag it has already started.
  */
@caps.assumeSafe
final case class LinkSpec(codec: Codec[Any], absentAfter: Duration)

/** A federate: a top-level instance of a [[Federation]] that runs in its own program. Its ports are
  * reachable only through [[out]] and [[in]], which [[Federation.link]] requires.
  */
@caps.assumeSafe
final class Federate[R <: Reactor] private[reactors] (val reactor: R):
  def name: String = reactor.name
  def spec: FederateSpec = reactor.federateSpec.getOrElse(FederateSpec(Host.local, None))
  def out[T](select: R => Output[T]): Federate.Out[T] = Federate.Out(select(reactor))
  def in[T](select: R => Input[T]): Federate.In[T] = Federate.In(select(reactor))
  override def toString: String = s"federate $name at ${spec.host}"

@caps.assumeSafe
object Federate:
  /** An output port of a federate, as seen from the federation. */
  final class Out[T] private[reactors] (val port: Output[T])

  /** An input port of a federate, as seen from the federation. */
  final class In[T] private[reactors] (val port: Input[T])

/** LF `federated reactor`: location is explicit. Each `federate` runs as its own program at its
  * host; values cross only through `link`s, which carry a [[Codec]] and a timing contract (`after`,
  * `absentAfter`; the receiver's `maxwait`). A federation has no reactions, ports or state of its
  * own. Run it with a runtime's `runFederation` (all federates in one JVM) or `runFederate` (one).
  * Coordination is centralized by default, as LF.
  */
@caps.assumeSafe
abstract class Federation(
    val coordination: Coordination = Coordination.Centralized,
    val rti: Host = Host("localhost", Host.DefaultPort)
) extends Reactor:

  /** LF `@maxwait(d) name = new R() at host`. No maxwait: wait forever (reactor-c PR #583).
    * `onUnhandledFault`: see [[OnUnhandledFault]] (LF: `@on_unhandled_fault("fail_federate")`).
    */
  protected def federate[R <: Reactor](
      r: R,
      at: Host = Host.local,
      maxwait: Option[Duration] = None,
      onUnhandledFault: OnUnhandledFault = OnUnhandledFault.StopFederation
  )(using n: ValName): Federate[R] = federateNamed(n.value, r, at, maxwait, onUnhandledFault)

  protected def federateNamed[R <: Reactor](
      name: String,
      r: R,
      at: Host,
      maxwait: Option[Duration],
      onUnhandledFault: OnUnhandledFault = OnUnhandledFault.StopFederation
  ): Federate[R] =
    r.markFederate(FederateSpec(at, maxwait, onUnhandledFault))
    Federate(childNamed(name, r))

  /** LF `@absent_after(a) from -> to after d` between two federates. `after = None` keeps the tag.
    */
  protected def link[T](
      from: Federate.Out[T],
      to: Federate.In[T],
      after: Option[Duration] = None,
      absentAfter: Duration = Duration.Zero
  )(using c: Codec[T]): Connection =
    addLink(from.port, to.port, after, physical = false, spec(c, absentAfter))

  /** LF `from ~> to after d` between federates: the receiver tags the value with its physical clock
    * at arrival plus `after`. It adds no coordination (no maxwait, no grants).
    */
  protected def linkPhysical[T](
      from: Federate.Out[T],
      to: Federate.In[T],
      after: Option[Duration] = None
  )(using c: Codec[T]): Connection =
    addLink(from.port, to.port, after, physical = true, spec(c, Duration.Zero))

  private def spec[T](c: Codec[T], absentAfter: Duration): LinkSpec =
    LinkSpec(c.asInstanceOf[Codec[Any]], absentAfter)

// Companions, so that safe code may call the synthetic `apply`.
@caps.assumeSafe
object FederateSpec
@caps.assumeSafe
object LinkSpec
@caps.assumeSafe
object Coordination
@caps.assumeSafe
object OnUnhandledFault
@caps.assumeSafe
object Federation
