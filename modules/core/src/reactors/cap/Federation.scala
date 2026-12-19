package reactors.cap

import language.experimental.captureChecking

import reactors.{Codec, Coordination, Duration, FederateSpec, Host, LinkSpec, OnUnhandledFault, ValName}

/** LF `federated reactor`: each `federate` runs as its own program at its host; values cross only
  * through `link`s, which carry a [[Codec]] and a timing contract (`after`, `absentAfter`; the
  * receiver's `maxwait`). A federation has no reactions, ports or state of its own. Run it with a
  * runtime's `runFederation` (all federates in one JVM) or `runFederate` (one). Coordination is
  * centralized by default, as LF.
  */
@caps.assumeSafe
abstract class Federation(
    coordination: Coordination = Coordination.Centralized,
    rti: Host = Host("localhost", Host.DefaultPort)
) extends Reactor(() => FedShell(coordination, rti)):
  private def fed: FedShell = core.asInstanceOf[FedShell]

  /** LF `@maxwait(d) name = new R() at host`. No maxwait: wait forever (reactor-c PR #583).
    * `onUnhandledFault`: see [[OnUnhandledFault]] (LF: `@on_unhandled_fault("fail_federate")`).
    */
  protected def federate[R <: Reactor](
      r: R^,
      at: Host = Host.local,
      maxwait: Option[Duration] = None,
      onUnhandledFault: OnUnhandledFault = OnUnhandledFault.StopFederation
  )(using n: ValName): Federate[R] =
    fed.mkFederate(n.value, r.core, FederateSpec(at, maxwait, onUnhandledFault))
    Federate[R](r.core)

  protected def federateNamed[R <: Reactor](
      name: String,
      r: R^,
      at: Host,
      maxwait: Option[Duration],
      onUnhandledFault: OnUnhandledFault = OnUnhandledFault.StopFederation
  ): Federate[R] =
    fed.mkFederate(name, r.core, FederateSpec(at, maxwait, onUnhandledFault))
    Federate[R](r.core)

  /** LF `@absent_after(a) from -> to after d` between two federates. `after = None` keeps the tag.
    */
  protected def link[T](
      from: Federate.Out[T],
      to: Federate.In[T],
      after: Option[Duration] = None,
      absentAfter: Duration = Duration.Zero
  )(using c: Codec[T]): reactors.Connection =
    fed.addLink(from.port, to.port, after, physical = false, spec(c, absentAfter))

  /** LF `from ~> to after d` between federates: the receiver tags the value with its physical clock
    * at arrival plus `after`. It adds no coordination (no maxwait, no grants).
    */
  protected def linkPhysical[T](
      from: Federate.Out[T],
      to: Federate.In[T],
      after: Option[Duration] = None
  )(using c: Codec[T]): reactors.Connection =
    fed.addLink(from.port, to.port, after, physical = true, spec(c, Duration.Zero))

  private def spec[T](c: Codec[T], absentAfter: Duration): LinkSpec =
    LinkSpec(c.asInstanceOf[Codec[Any]], absentAfter)

/** A federate: a top-level instance of a [[Federation]] that runs in its own program. Its ports are
  * reachable only through [[out]] and [[in]] (`s.out(_.out)`), which [[Federation.link]] requires.
  * `R` only names the class for the selectors.
  */
// Explicit, so that it is marked safe (it holds the default arguments of the constructor).
@caps.assumeSafe
object Federation

@caps.assumeSafe
final class Federate[R] private[cap] (private[cap] val core: ShellOps):
  def name: String = core.name
  def spec: FederateSpec = core.federateSpec.getOrElse(FederateSpec(Host.local, None))

  /** Output `sel` of the federate: `s.out(_.out)`. */
  transparent inline def out(inline sel: R => Any): Any =
    ${ reactors.FederateSelect.impl[R]('this, 'sel, input = false) }

  /** Input `sel` of the federate: `d.in(_.in)`. */
  transparent inline def in(inline sel: R => Any): Any =
    ${ reactors.FederateSelect.impl[R]('this, 'sel, input = true) }

  def outNamed[T](field: String): Federate.Out[T] =
    Federate.Out(core.portNamed(field, input = false).asInstanceOf[reactors.Port[T]])
  def inNamed[T](field: String): Federate.In[T] =
    Federate.In(core.portNamed(field, input = true).asInstanceOf[reactors.Port[T]])
  override def toString: String = s"federate $name at ${spec.host}"

@caps.assumeSafe
object Federate:
  /** An output port of a federate, as seen from the federation. */
  final class Out[T] private[cap] (private[cap] val port: reactors.Port[T])

  /** An input port of a federate, as seen from the federation. */
  final class In[T] private[cap] (private[cap] val port: reactors.Port[T])
