package reactors

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8

/** Network address of a federate or of the RTI. Port 0 lets the transport choose. */
final case class Host(address: String, port: Int = Host.DefaultPort):
  override def toString: String = s"$address:$port"

object Host:
  /** Default RTI port of reactor-c. */
  val DefaultPort: Int = 15045

  /** This machine; the transport chooses the port. */
  val local: Host = Host("localhost", 0)

/** LF target property `coordination`. */
enum Coordination:
  /** Federates talk directly; `maxwait` and `absent_after` bound the waits (PTIDES style). */
  case Decentralized

  /** An RTI grants tag advances (TAG / PTAG) and forwards all messages. */
  case Centralized

/** Serialization of values that cross a federate boundary. A link needs one at compile time. */
trait Codec[T]:
  def encode(v: T): Array[Byte]
  def decode(bytes: Array[Byte]): T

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

/** Placement and coordination contract of one federate. `maxwait = None`: wait forever for inputs
  * (the meaning of `@maxwait` on an enclave).
  */
final case class FederateSpec(host: Host, maxwait: Option[Duration])

/** Contract of a connection between federates: how values travel and how long a receiver waits for
  * one at a tag it has already started.
  */
final case class LinkSpec(codec: Codec[Any], absentAfter: Duration)

/** A federate: a top-level instance of a [[Federation]] that runs in its own program. Its ports are
  * reachable only through [[out]] and [[in]], which [[Federation.link]] requires.
  */
final class Federate[R <: Reactor] private[reactors] (val reactor: R):
  def name: String = reactor.name
  def spec: FederateSpec = reactor.federateSpec.getOrElse(FederateSpec(Host.local, None))
  def out[T](select: R => Output[T]): Federate.Out[T] = Federate.Out(select(reactor))
  def in[T](select: R => Input[T]): Federate.In[T] = Federate.In(select(reactor))
  override def toString: String = s"federate $name at ${spec.host}"

object Federate:
  /** An output port of a federate, as seen from the federation. */
  final class Out[T] private[reactors] (val port: Output[T])

  /** An input port of a federate, as seen from the federation. */
  final class In[T] private[reactors] (val port: Input[T])

/** LF `federated reactor`: location is explicit. Each `federate` runs as its own program at its
  * host; values cross only through `link`s, which carry a [[Codec]] and a timing contract (`after`,
  * `absentAfter`; the receiver's `maxwait`). A federation has no reactions, ports or state of its
  * own. Run it with a runtime's `runFederation` (all federates in one JVM) or `runFederate` (one).
  */
abstract class Federation(
    val coordination: Coordination = Coordination.Decentralized,
    val rti: Host = Host("localhost", Host.DefaultPort)
) extends Reactor:

  /** LF `@maxwait(d) name = new R() at host`. No maxwait: wait forever (reactor-c PR #583). */
  protected def federate[R <: Reactor](
      r: R,
      at: Host = Host.local,
      maxwait: Option[Duration] = None
  )(using n: ValName): Federate[R] = federateNamed(n.value, r, at, maxwait)

  protected def federateNamed[R <: Reactor](
      name: String,
      r: R,
      at: Host,
      maxwait: Option[Duration]
  ): Federate[R] =
    r.markFederate(FederateSpec(at, maxwait))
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
