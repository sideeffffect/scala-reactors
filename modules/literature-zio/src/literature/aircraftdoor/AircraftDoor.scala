package literature.aircraftdoor

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*
import reactors.Federation.link

/* Lohstroh et al., "Reactors: A Deterministic Model for Composable Reactive Systems", CyPhy 2019,
 * and TECS 2024, Sec. 1 and 6.1; LF blog "Consistency with decentralized coordination"
 * (2025-10-14), the `AircraftDoor` program. */

/** The pilot presses "open" at `at`. */
final class Cockpit(at: Duration) extends Stateless:
  val open: Output[Boolean] = Output[Boolean]
  val press: Timer = Timer(at)

  override def outputs = Vector(open)
  override def timers = Vector(press)
  override def reactions = Vector(
    Reaction[S].on(press).effects(open)((s, _) => (s, open := true))
  )

/** Checks the porthole camera for the ramp and reports at the same tag. The vision algorithm takes
  * physical time: a cost of the platform ([[AircraftDoorCosts.vision]]), not code in the body.
  */
final class Camera extends Stateless:
  val checkRamp: Input[Boolean] = Input[Boolean]
  val rampPresent: Output[Boolean] = Output[Boolean]

  override def inputs = Vector(checkRamp)
  override def outputs = Vector(rampPresent)
  override def reactions = Vector(
    Reaction[S]
      .on(checkRamp)
      .effects(rampPresent)((s, _) => (s, rampPresent := true))
      .named("vision")
  )

/** Two services. `disarm` is listed first, so at one tag it runs before `open`. Opening an armed
  * door deploys the escape slide. The `tardy` handlers run for a message that came after the door
  * had passed its tag.
  */
final class Door extends Reactor:
  type S <: Rec { val disarmed: Boolean; def withDisarmed(d: Boolean): S }
  def initial: S = Rec.of[S](disarmed = false)

  val open: Input[Boolean] = Input[Boolean]
  val disarm: Input[Boolean] = Input[Boolean]
  val log: Output[String] = Output[String]

  override def inputs = Vector(open, disarm)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(disarm).effects(log).tardy((s, _) => (s, log := "STP violation on disarm")) {
      (s, v) =>
        val d = v.get(disarm)
        (s.withDisarmed(d), log := (if d then "Door disarmed" else "Door armed"))
    },
    Reaction[S].on(open).effects(log).tardy((s, _) => (s, log := "STP violation on open")) {
      (s, _) =>
        (s, log := (if s.disarmed then "Door open" else "Door open: ESCAPE SLIDE DEPLOYED"))
    }
  )

/** Three federates with decentralized coordination. `maxwait`: how long the door waits for its
  * inputs at a tag before it assumes they are absent. `None` is LF `@maxwait(forever)`.
  */
final class AircraftDoor(maxwait: Option[Duration]) extends Federation(Coordination.Decentralized):
  val cR: Cockpit = Cockpit(100.ms)
  val c: Federate[Cockpit] = Federate(cR)
  val vR: Camera = Camera()
  val v: Federate[Camera] = Federate(vR)
  val dR: Door = Door()
  val d: Federate[Door] = Federate(dR, maxwait = maxwait)

  override def children = Vector(c, v, d)
  override def connections = Vector(
    link(c.port(cR.open), d.port(dR.open)),
    link(c.port(cR.open), v.port(vR.checkRamp)),
    link(v.port(vR.rampPresent), d.port(dR.disarm))
  )
