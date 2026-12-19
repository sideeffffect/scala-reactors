package reactors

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
/** The engine side of an LF `federated reactor` ([[reactors.cap.Federation]] declares it): its
  * children are the federates, its links carry a [[Codec]] and a timing contract. Coordination is
  * centralized by default, as LF.
  */
@caps.assumeSafe
abstract class Federation(
    val coordination: Coordination = Coordination.Centralized,
    val rti: Host = Host("localhost", Host.DefaultPort)
) extends Reactor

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
