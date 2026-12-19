package literature.carbrake

import literature.Run
import reactors.*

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
final class Camera(tm: Timing) extends Reactor:
  val frame = output[Boolean]
  val t = timer(tm.firstFrame, tm.framePeriod)
  reaction(t).effects(frame)(frame.set(true))

/** Analyses each frame for `analysis` of physical time (source: 10 ms); asks to brake on every
  * tenth frame.
  */
final class BrakingAssistant(tm: Timing) extends Reactor:
  val frame = input[Boolean]
  val triggerBrake = output[Boolean]
  val counter = state(0)
  reaction(frame).effects(triggerBrake) {
    sleep(tm.analysis)
    if counter.get % 10 == 0 then triggerBrake.set(true)
    counter.update(_ + 1)
  }

final class Vision(tm: Timing) extends Reactor:
  val triggerBrake = output[Boolean]
  val camera = child(Camera(tm))
  val assistant = child(BrakingAssistant(tm))
  connect(camera.frame, assistant.frame)
  connect(assistant.triggerBrake, triggerBrake)

/** Brakes on the pedal (source deadline 3 ms) and on the assistant (25 ms). A thread presses the
  * pedal at the physical times `presses` after the start: the physical action gets those tags.
  */
final class Braking(presses: Vector[Duration], tm: Timing) extends Reactor:
  val brakeAssistant = input[Boolean]
  val log = output[String]
  val pedal = physicalAction[Unit]()
  reaction(startup) {
    val h = pedal.handle
    val start = startTime
    val t = Thread { () =>
      presses.foreach { p =>
        val wait = (start + p.toNanos - System.currentTimeMillis * 1000000L) / 1000000L
        if wait > 0 then Thread.sleep(wait)
        h.schedule(())
      }
    }
    t.setDaemon(true)
    t.start()
  }
  reaction(pedal)
    .effects(log)(log.set("manual"))
    .deadline(tm.pedalDeadline)(log.set("manual: DEADLINE MISSED"))
  reaction(brakeAssistant)
    .effects(log)(log.set("automatic"))
    .deadline(tm.autoDeadline)(log.set("automatic: DEADLINE MISSED"))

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

final class CarBrake(wiring: Wiring, presses: Vector[Duration], tm: Timing = Timing.source)
    extends Federation:
  val braking = federate(Braking(presses, tm))
  val vision = federate(Vision(tm))
  wiring match
    case Wiring.Logical  => link(vision.out(_.triggerBrake), braking.in(_.brakeAssistant))
    case Wiring.Physical => linkPhysical(vision.out(_.triggerBrake), braking.in(_.brakeAssistant))
    case Wiring.After    =>
      link(vision.out(_.triggerBrake), braking.in(_.brakeAssistant), after = Some(tm.after))

@main def carBrakeMain(): Unit =
  val presses = Vector.tabulate(9)(k => (1005 * (k + 1)).ms)
  for w <- Wiring.values do
    println(s"--- $w")
    Run.print(Run.federation(CarBrake(w, presses), 10.sec))
