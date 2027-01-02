package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8

/** Network address of a federate or of the RTI. Port 0 lets the transport choose. */
final case class Host(address: String, port: Int = Host.DefaultPort) derives CanEqual:
  override def toString: String = s"$address:$port"

@caps.assumeSafe
object Host:
  /** Default RTI port of reactor-c. */
  val DefaultPort: Int = 15045

  /** This machine; the transport chooses the port. */
  val local: Host = Host("localhost", 0)

/** LF target property `coordination`. */
// Companion: the enum cases live here.
@caps.assumeSafe
object Coordination

@caps.assumeSafe
enum Coordination derives CanEqual:
  /** Federates talk directly; `maxwait` and `absent_after` bound the waits (PTIDES style). */
  case Decentralized

  /** An RTI grants tag advances (TAG / PTAG) and forwards all messages. */
  case Centralized

/** Serialization of values that cross a federate boundary. A link needs one at compile time. */
trait Codec[T]:
  def encode(v: T): Array[Byte]
  def decode(bytes: Array[Byte]): T

@caps.assumeSafe
object Codec:
  def apply[T](using c: Codec[T]): Codec[T] = c

  def instance[T](enc: T -> Array[Byte], dec: Array[Byte] -> T): Codec[T] = new Codec[T]:
    def encode(v: T): Array[Byte] = enc(v)
    def decode(bytes: Array[Byte]): T = dec(bytes)

  /** A codec through another type, for example a case class through a String. */
  def via[A, T](to: T -> A, from: A -> T)(using c: Codec[A]): Codec[T] =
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
// Companion: the enum cases live here.
@caps.assumeSafe
object OnUnhandledFault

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
final case class FederateSpec(
    host: Host,
    maxwait: Option[Duration],
    onUnhandledFault: OnUnhandledFault = OnUnhandledFault.StopFederation
)

/** Some federates of a run failed (sent `Failed`, or their run threw); the others ran to their end.
  * reactor-c's RTI then exits with an error. Indexed by federate.
  */
final case class FederationFailed(failed: Map[Int, Throwable], results: Map[Int, RunResult])
    extends RuntimeException(
      failed.toVector
        .sortBy(_._1)
        .map((i, e) => s"federate $i failed: ${e.getMessage}")
        .mkString("; ")
    )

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

/** How an RTI ended. */
enum RtiEnd:

  /** Every federate has finished. The RTI counts as finished also federates whose connection closed
    * without `Done` (`lost`) and federates that reported failure (`failed`). By federate index.
    */
  case Finished(lost: Set[Int], failed: Set[Int])

  /** The RTI closed before every federate had finished. */
  case Closed

object RtiEnd:

  /** Fails if a federate reported failure or the RTI closed early. A lost federate is no error
    * (reactor-c `_lf_federate_reports_error`).
    */
  def check(e: RtiEnd): Unit = e match
    case Finished(_, failed) if failed.isEmpty => ()
    case Finished(_, failed)                   =>
      throw ReactorError(
        s"the federation failed in federate ${failed.toVector.sorted.mkString(", ")}"
      )
    case Closed => throw ReactorError("the RTI closed before every federate had finished")

/** Contract of a connection between federates: how values travel and how long a receiver waits for
  * one at a tag it has already started.
  */
final case class LinkSpec(codec: Codec[Any], absentAfter: Duration)

/** LF `federated reactor`: location is explicit. Each federate ([[Federate]], listed in
  * [[Reactor.children]]) runs as its own program at its host; values cross only through links
  * ([[Federation.link]], listed in [[Reactor.connections]]), which carry a [[Codec]] and a timing
  * contract (`after`, `absentAfter`; the receiver's `maxwait`). A federation has no reactions,
  * ports or state of its own. Run it with a runtime's `runFederation` (all federates in one JVM) or
  * `runFederate` (one). Coordination is centralized by default, as LF.
  */
// Safe code (generated LF federations) extends it.
@caps.assumeSafe
abstract class Federation(
    val coordination: Coordination = Coordination.Centralized,
    val rti: Host = Host("localhost", Host.DefaultPort)
) extends Stateless

@caps.assumeSafe
object Federation:

  /** LF `@absent_after(a) from -> to after d` between two federates. `after = None` keeps the tag.
    */
  def link[T](
      from: Federate.Out[T],
      to: Federate.In[T],
      after: Option[Duration] = None,
      absentAfter: Duration = Duration.Zero
  )(using c: Codec[T]): Connection =
    Connection(Vector(from.port), Vector(to.port), after, link = Some(spec(c, absentAfter)))

  /** LF `from ~> to after d` between federates: the receiver tags the value with its physical clock
    * at arrival plus `after`. It adds no coordination (no maxwait, no grants).
    */
  def linkPhysical[T](
      from: Federate.Out[T],
      to: Federate.In[T],
      after: Option[Duration] = None
  )(using c: Codec[T]): Connection =
    Connection(
      Vector(from.port),
      Vector(to.port),
      after,
      physical = true,
      link = Some(spec(c, Duration.Zero))
    )

  private def spec[T](c: Codec[T], absentAfter: Duration): LinkSpec =
    LinkSpec(c.asInstanceOf[Codec[Any]], absentAfter)
