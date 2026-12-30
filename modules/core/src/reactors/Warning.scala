package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

/** Kinds of warnings, of the runtime's assembly and of the LF tools. `id` is stable kebab case: an
  * allow names it (`allow = Set(Warning.WidthMismatch)`, LF `@allow("width-mismatch")`) and
  * messages show it (`warning[width-mismatch]: ...`).
  */
@caps.assumeSafe
enum Warning(val id: String):

  /** A connection whose sides have different widths: extra channels stay unconnected. */
  case WidthMismatch extends Warning("width-mismatch")

  /** An iterated connection `(a)+ -> b` whose right width is not a multiple of the left one. */
  case WidthNotMultiple extends Warning("width-not-multiple")

  /** `import ... from <pkg>`: LF packages are not supported. */
  case PackageImport extends Warning("package-import")

  /** An imported class that nothing uses. */
  case UnusedImportedClass extends Warning("unused-imported-class")

  /** An import none of whose classes is used. */
  case UnusedImport extends Warning("unused-import")

  /** A reaction without a trigger. */
  case ReactionWithoutTrigger extends Warning("reaction-without-trigger")

  /** `reaction(reset)` outside a modal context. */
  case ResetOutsideMode extends Warning("reset-outside-mode")

  /** A transition to a mode without `reset(...)` or `history(...)`, where the two differ. */
  case UnspecifiedTransition extends Warning("unspecified-transition")

  /** A mutation on a target that does not run mutations. */
  case MutationTarget extends Warning("mutation-target")

  /** `interleaved(...)` on a port that is not a bank port. */
  case InterleavedNotBank extends Warning("interleaved-not-bank")

  /** `at host` outside a federation: the Scala generator ignores it. */
  case HostIgnored extends Warning("host-ignored")

  /** Type arguments on an instance of a class that is not generic. */
  case TypeArgsIgnored extends Warning("type-args-ignored")

  /** `@enclave` on a federate, which is an enclave already. */
  case EnclaveOnFederate extends Warning("enclave-on-federate")

  /** A serializer on a connection inside one program. */
  case SerializerIgnored extends Warning("serializer-ignored")

  /** A `tardy` clause without a body. */
  case TardyWithoutBody extends Warning("tardy-without-body")

  /** A target property that the Scala generator does not use. */
  case TargetPropertyIgnored extends Warning("target-property-ignored")

@caps.assumeSafe
object Warning:

  /** The kind with this id. */
  def of(id: String): Option[Warning] = values.find(_.id == id)

  /** The kinds that assembly reports (see [[Assembly.of]]). */
  val assemblyKinds: Set[Warning] = Set(WidthMismatch, WidthNotMultiple)

/** A warning of assembly about one connection of instance `owner`. */
final case class AssemblyWarning(
    kind: Warning,
    message: String,
    connection: Connection,
    owner: Path
):

  /** The connection allows this kind. */
  def allowed: Boolean = connection.allow.contains(kind)
  override def toString: String = s"warning[${kind.id}]: $message"

/** An allow that suppresses nothing: no connection of its statement gives that warning. */
final case class UnusedAllow(kind: Warning, connection: Connection, owner: Path):
  override def toString: String =
    s"unused allow: connection in $owner allows ${kind.id}, but gives no such warning"
