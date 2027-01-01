package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Federations of `features/016-federation` and `features/018-transports` (capture-checked, safe
  * mode).
  */
object FederationStepReactors:

  /** Two federates with a plain connection (the assembly rejects it). */
  final class PlainLinked extends Federation():
    val a: Federate[FedReactors.Relay] = Federate(FedReactors.Relay())
    val b: Federate[FedReactors.Relay] = Federate(FedReactors.Relay())
    override def children = Vector(a, b)
    override def connections = Vector(a.reactor.out ~> b.reactor.in)

  /** Two relays without a link, each node at a given host. */
  final class Hosted(rtiHost: Host, aHost: Host, bHost: Host) extends Federation(rti = rtiHost):
    val a: Federate[FedReactors.Relay] = Federate(FedReactors.Relay(), at = aHost)
    val b: Federate[FedReactors.Relay] = Federate(FedReactors.Relay(), at = bHost)
    override def children = Vector(a, b)

  /** A federation with an RTI host and two relays; `bHost = None`: b has no `at`. */
  final class Placed(bHost: Option[Host]) extends Federation(rti = Host("127.0.0.1", 15999)):
    val a: Federate[FedReactors.Relay] =
      Federate(FedReactors.Relay(), at = Host("10.0.0.7", 15046))
    val b: Federate[FedReactors.Relay] =
      Federate.named("b", FedReactors.Relay(), bHost.getOrElse(Host.local), None)
    override def children = Vector(a, b)
