package literature.carbrake

import literature.Run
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
  val frame = Output[Boolean]
  val t = Timer(tm.firstFrame, tm.framePeriod)

  override def outputs = Vector(frame)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction(on = Vector(t), effects = Vector(frame))((s, _) => (s, frame := true))
  )

/** Analyses each frame; asks to brake on every tenth frame. The analysis takes `analysis` of
  * physical time (source: 10 ms): a cost of the platform ([[CarBrake.analysis]]).
  */
final class BrakingAssistant extends Reactor:
  type S <: Rec { val counter: Int; def withCounter(c: Int): S }
  def initial: S = Rec.of[S](counter = 0)

  val frame = Input[Boolean]
  val triggerBrake = Output[Boolean]

  override def inputs = Vector(frame)
  override def outputs = Vector(triggerBrake)
  override def reactions = Vector(
    Reaction[S](on = Vector(frame), effects = Vector(triggerBrake)) { (s, _) =>
      (s.withCounter(s.counter + 1), Effects.when(s.counter % 10 == 0)(triggerBrake := true))
    }.named("analyse")
  )

final class Vision(tm: Timing) extends Stateless:
  val triggerBrake = Output[Boolean]
  val camera = Child(Camera(tm))
  val assistant = Child(BrakingAssistant())

  override def outputs = Vector(triggerBrake)
  override def children = Vector(camera, assistant)
  override def connections = Vector(
    camera(_.frame) ~> assistant(_.frame),
    assistant(_.triggerBrake) ~> triggerBrake
  )

/** The driver: a thread that presses the pedal at the physical times `presses` after the start
  * time. The physical action gets those tags.
  */
def pedalPresses(presses: Vector[Duration]): Source[Unit] = Source.callback { h =>
  val t = Thread { () =>
    try
      presses.foreach { p =>
        val wait = (h.startTime + p.toNanos - System.currentTimeMillis * 1000000L) / 1000000L
        if wait > 0 then Thread.sleep(wait)
        h.schedule(())
      }
    catch case _: InterruptedException => ()
  }
  t.setDaemon(true)
  t.start()
  () => t.interrupt()
}

/** Brakes on the pedal (source deadline 3 ms) and on the assistant (25 ms). */
final class Braking(presses: Vector[Duration], tm: Timing) extends Stateless:
  val brakeAssistant = Input[Boolean]
  val log = Output[String]
  val pedal = PhysicalAction[Unit](source = Some(pedalPresses(presses)))

  override def inputs = Vector(brakeAssistant)
  override def outputs = Vector(log)
  override def actions = Vector(pedal)
  override def reactions = Vector(
    Reaction[S](on = Vector(pedal), effects = Vector(log))((s, _) => (s, log := "manual"))
      .deadline(tm.pedalDeadline)((s, _) => (s, log := "manual: DEADLINE MISSED")),
    Reaction[S](on = Vector(brakeAssistant), effects = Vector(log))((s, _) =>
      (s, log := "automatic")
    )
      .deadline(tm.autoDeadline)((s, _) => (s, log := "automatic: DEADLINE MISSED"))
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

final class CarBrake(wiring: Wiring, presses: Vector[Duration], tm: Timing = Timing.source)
    extends Federation:
  val braking = Federate(Braking(presses, tm))
  val vision = Federate(Vision(tm))

  override def children = Vector(braking, vision)
  override def connections = Vector(wiring match
    case Wiring.Logical  => link(vision.out(_.triggerBrake), braking.in(_.brakeAssistant))
    case Wiring.Physical => linkPhysical(vision.out(_.triggerBrake), braking.in(_.brakeAssistant))
    case Wiring.After    =>
      link(vision.out(_.triggerBrake), braking.in(_.brakeAssistant), after = Some(tm.after)))

object CarBrake:
  /** The assistant's analysis of each frame takes `tm.analysis` of physical time. */
  def analysis(tm: Timing = Timing.source): BodyTime =
    Run.costs("main.vision.assistant.analyse" -> tm.analysis)

@main def carBrakeMain(): Unit =
  val presses = Vector.tabulate(9)(k => (1005 * (k + 1)).ms)
  for w <- Wiring.values do
    println(s"--- $w")
    Run.print(Run.federation(CarBrake(w, presses), 10.sec, CarBrake.analysis()))
