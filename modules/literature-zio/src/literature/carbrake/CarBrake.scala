package literature.carbrake

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*
import reactors.Federation.{link, linkPhysical}

/* LF playground `car-brake/` (CarBrake.lf, CarBrake2.lf, CarBrake3.lf; Christian Menard, Edward A.
 * Lee); Lee et al., "Consistency vs. Availability in Distributed Cyber-Physical Systems", TECS
 * 2023. */

/** The times of the program. [[Timing.source]] has those of the LF sources. */
final case class Timing(
    firstFrame: Duration,
    framePeriod: Duration,
    analysis: Duration,
    pedalDeadline: Duration,
    autoDeadline: Duration,
    after: Duration
):
  /** Every time `k` times longer: same behaviour, `k` times the slack for physical jitter. */
  def scaled(k: Int): Timing =
    def x(d: Duration) = Duration.nanos(d.toNanos * k)
    Timing(x(firstFrame), x(framePeriod), x(analysis), x(pedalDeadline), x(autoDeadline), x(after))

object Timing:
  val source: Timing = Timing(20.ms, 33.ms, 10.ms, 3.ms, 25.ms, 20.ms)

/** A frame every `framePeriod` from `firstFrame` (source: 33 ms from 20 ms). */
final class Camera(tm: Timing) extends Stateless:
  val frame: Output[Boolean] = Output[Boolean]
  val t: Timer = Timer(tm.firstFrame, tm.framePeriod)

  override def outputs = Vector(frame)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).effects(frame)((s, _) => (s, frame := true))
  )

/** Analyses each frame; asks to brake on every tenth frame. The analysis takes `analysis` of
  * physical time (source: 10 ms): a cost of the platform ([[CarBrakeCosts.analysis]]).
  */
final class BrakingAssistant extends Reactor:
  type S <: Rec { val counter: Int; def withCounter(c: Int): S }
  def initial: S = Rec.of[S](counter = 0)

  val frame: Input[Boolean] = Input[Boolean]
  val triggerBrake: Output[Boolean] = Output[Boolean]

  override def inputs = Vector(frame)
  override def outputs = Vector(triggerBrake)
  override def reactions = Vector(
    Reaction[S]
      .on(frame)
      .effects(triggerBrake) { (s, _) =>
        (s.withCounter(s.counter + 1), Effects.when(s.counter % 10 == 0)(triggerBrake := true))
      }
      .named("analyse")
  )

final class Vision(tm: Timing) extends Stateless:
  val triggerBrake: Output[Boolean] = Output[Boolean]
  val cameraR: Camera = Camera(tm)
  val camera: Child.One[Camera] = Child(cameraR)
  val assistantR: BrakingAssistant = BrakingAssistant()
  val assistant: Child.One[BrakingAssistant] = Child(assistantR)

  override def outputs = Vector(triggerBrake)
  override def children = Vector(camera, assistant)
  override def connections = Vector(
    cameraR.frame ~> assistantR.frame,
    assistantR.triggerBrake ~> triggerBrake
  )

/** Brakes on the pedal (source deadline 3 ms) and on the assistant (25 ms). */
/** `pedal`: the driver ([[pedalPresses]] in `CarBrakeMain.scala`), a physical action. */
final class Braking(pedalSource: Source[Unit], tm: Timing) extends Stateless:
  val brakeAssistant: Input[Boolean] = Input[Boolean]
  val log: Output[String] = Output[String]
  val pedal: Action[Unit] = PhysicalAction[Unit](source = Some(pedalSource))

  override def inputs = Vector(brakeAssistant)
  override def outputs = Vector(log)
  override def actions = Vector(pedal)
  override def reactions = Vector(
    Reaction[S]
      .on(pedal)
      .effects(log)
      .deadline(tm.pedalDeadline)((s, _) => (s, log := "manual: DEADLINE MISSED"))((s, _) =>
        (s, log := "manual")
      ),
    Reaction[S]
      .on(brakeAssistant)
      .effects(log)
      .deadline(tm.autoDeadline)((s, _) => (s, log := "automatic: DEADLINE MISSED"))((s, _) =>
        (s, log := "automatic")
      )
  )

/** How `vision.triggerBrake` reaches `braking.brakeAssistant`. */
enum Wiring:
  /** CarBrake.lf, `->`: consistent. Braking waits for every frame analysis, so it misses the pedal
    * deadline when the pedal is pressed during one.
    */
  case Logical

  /** CarBrake2.lf, `~>`: available. The value gets a new tag at arrival; nondeterministic. */
  case Physical

  /** CarBrake3.lf, `-> after 20 ms`: a bounded tolerance for inconsistency. Deterministic, and
    * braking never waits for the analysis of a frame (10 ms < 20 ms).
    */
  case After

final class CarBrake(wiring: Wiring, pedal: Source[Unit], tm: Timing = Timing.source)
    extends Federation:
  val brakingR: Braking = Braking(pedal, tm)
  val braking: Federate[Braking] = Federate(brakingR)
  val visionR: Vision = Vision(tm)
  val vision: Federate[Vision] = Federate(visionR)

  override def children = Vector(braking, vision)
  override def connections = Vector(wiring match
    case Wiring.Logical =>
      link(vision.port(visionR.triggerBrake), braking.port(brakingR.brakeAssistant))
    case Wiring.Physical =>
      linkPhysical(vision.port(visionR.triggerBrake), braking.port(brakingR.brakeAssistant))
    case Wiring.After =>
      link(
        vision.port(visionR.triggerBrake),
        braking.port(brakingR.brakeAssistant),
        after = Some(tm.after)
      ))
