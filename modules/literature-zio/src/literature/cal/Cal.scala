package literature.cal

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*
import reactors.Federation.link

/* LF playground `distributed/CAL.lf` (Edward A. Lee); Lee et al., "Consistency vs. Availability in
 * Distributed Cyber-Physical Systems", TECS 2023. */

/** Counts 1, 2, 3, ... every `period`. */
final class Sense(period: Duration) extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 1)

  val out: Output[Int] = Output[Int]
  val t: Timer = Timer(Duration.Zero, period)

  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).effects(out)((s, _) => (s.withCount(s.count + 1), out := s.count))
  )

/** Passes its input through. It takes physical time to do it (L; source: 35 ms): a cost of the
  * platform ([[CalCosts.latency]]), not code in the body.
  */
final class Process extends Stateless:
  val in: Input[Int] = Input[Int]
  val out: Output[Int] = Output[Int]

  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S]
      .on(in)
      .effects(out)((s, v) => (s, out := v.get(in)))
      .named("process")
  )

/** Reports both inputs. The second reaction has a deadline (the availability requirement A; source:
  * 30 ms), but it cannot run before the first one when both inputs are present.
  */
final class Actuate(deadline: Duration) extends Stateless:
  val in1: Input[Int] = Input[Int]
  val in2: Input[Int] = Input[Int]
  val log: Output[String] = Output[String]

  override def inputs = Vector(in1, in2)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(in1).effects(log)((s, v) => (s, log := s"in1=${v.get(in1)}")),
    Reaction[S]
      .on(in2)
      .effects(log)
      .deadline(deadline)((s, v) => (s, log := s"in2=${v.get(in2)} PANIC: deadline violated"))(
        (s, v) => (s, log := s"in2=${v.get(in2)}")
      )
  )

/** Four federates. `tolerance` is the `after` delay on `c1 -> a.in1`, the tolerance for
  * inconsistency (C). `None` gives the strongest consistency, and the deadline is missed.
  */
final class Cal(
    period: Duration,
    tolerance: Option[Duration],
    deadline: Duration = 30.ms
) extends Federation:
  val s1R: Sense = Sense(period)
  val s1: Federate[Sense] = Federate(s1R)
  val s2R: Sense = Sense(period)
  val s2: Federate[Sense] = Federate(s2R)
  val c1R: Process = Process()
  val c1: Federate[Process] = Federate(c1R)
  val aR: Actuate = Actuate(deadline)
  val a: Federate[Actuate] = Federate(aR)

  override def children = Vector(s1, s2, c1, a)
  override def connections = Vector(
    link(s1.port(s1R.out), c1.port(c1R.in)),
    link(c1.port(c1R.out), a.port(aR.in1), after = tolerance),
    link(s2.port(s2R.out), a.port(aR.in2))
  )
