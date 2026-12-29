package literature.cal

import literature.Run
import reactors.*
import reactors.Federation.link

/* LF playground `distributed/CAL.lf` (Edward A. Lee); Lee et al., "Consistency vs. Availability in
 * Distributed Cyber-Physical Systems", TECS 2023. */

/** Counts 1, 2, 3, ... every `period`. */
final class Sense(period: Duration) extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 1)

  val out = Output[Int]
  val t = Timer(Duration.Zero, period)

  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction(on = Vector(t), effects = Vector(out))((s, _) =>
      (s.withCount(s.count + 1), out := s.count)
    )
  )

/** Passes its input through. It takes physical time to do it (L; source: 35 ms): a cost of the
  * platform ([[Cal.latency]]), not code in the body.
  */
final class Process extends Stateless:
  val in = Input[Int]
  val out = Output[Int]

  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in)))
      .named("process")
  )

/** Reports both inputs. The second reaction has a deadline (the availability requirement A; source:
  * 30 ms), but it cannot run before the first one when both inputs are present.
  */
final class Actuate(deadline: Duration) extends Stateless:
  val in1 = Input[Int]
  val in2 = Input[Int]
  val log = Output[String]

  override def inputs = Vector(in1, in2)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S](on = Vector(in1), effects = Vector(log))((s, v) =>
      (s, log := s"in1=${v.get(in1)}")
    ),
    Reaction[S](on = Vector(in2), effects = Vector(log))((s, v) => (s, log := s"in2=${v.get(in2)}"))
      .deadline(deadline)((s, v) => (s, log := s"in2=${v.get(in2)} PANIC: deadline violated"))
  )

/** Four federates. `tolerance` is the `after` delay on `c1 -> a.in1`, the tolerance for
  * inconsistency (C). `None` gives the strongest consistency, and the deadline is missed.
  */
final class Cal(
    period: Duration,
    tolerance: Option[Duration],
    deadline: Duration = 30.ms
) extends Federation:
  val s1 = Federate(Sense(period))
  val s2 = Federate(Sense(period))
  val c1 = Federate(Process())
  val a = Federate(Actuate(deadline))

  override def children = Vector(s1, s2, c1, a)
  override def connections = Vector(
    link(s1.out(_.out), c1.in(_.in)),
    link(c1.out(_.out), a.in(_.in1), after = tolerance),
    link(s2.out(_.out), a.in(_.in2))
  )

object Cal:
  /** `c1` takes `l` of physical time per input (L; source: 35 ms). */
  def latency(l: Duration = 35.ms): BodyTime = Run.costs("main.c1.process" -> l)

@main def calMain(): Unit =
  Run.print(Run.federation(Cal(1.sec, Some(200.ms)), 5.sec, Cal.latency()))
  Run.print(Run.federation(Cal(1.sec, None), 5.sec, Cal.latency()))
