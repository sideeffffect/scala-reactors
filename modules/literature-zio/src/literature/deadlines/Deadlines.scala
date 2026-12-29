package literature.deadlines

import literature.{Run, spend}
import reactors.*

/* LF handbook, "Deadlines" (Deadline and DeadlineTest); LF playground `deadlines/PeriodicDeadline.lf`
 * (Edward A. Lee). */

/** The handbook's `Deadline` (renamed: `reactors.Deadline` exists). If `x` is handled more than 10
  * ms after its tag in physical time, the handler runs instead of the body and forwards `x` on `d`.
  */
final class WithDeadline(deadline: Duration = 10.ms) extends Stateless:
  val x = Input[Int]
  val d = Output[Int]
  val log = Output[String]

  override def inputs = Vector(x)
  override def outputs = Vector(d, log)
  override def reactions = Vector(
    Reaction[S](on = Vector(x), effects = Vector(d, log))((s, _) => (s, log := "Normal reaction."))
      .deadline(deadline) { (s, v) =>
        (s, (log := "Deadline violation detected.") ++ (d := v.get(x)))
      }
  )

/** The handbook's `DeadlineTest`: the second input is set by a reaction that then takes `work` of
  * physical time. The value of an output is known only when the reaction that sets it returns, so
  * it is late.
  */
final class DeadlineTest(deadline: Duration = 10.ms, work: Duration = 20.ms) extends Stateless:
  val a = LogicalAction[Unit]()
  val d = Child(WithDeadline(deadline))
  val log = Output[String]

  override def actions = Vector(a)
  override def children = Vector(d)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction(on = Vector(startup), effects = Vector(d(_.x), a)) { (s, _) =>
      (s, (d(_.x) := 0) ++ a.scheduled(()))
    },
    Reaction(on = Vector(a), effects = Vector(d(_.x))) { (s, _) =>
      spend(work)
      (s, d(_.x) := 0)
    },
    Reaction(on = Vector(d(_.d)), effects = Vector(log)) { (s, _) =>
      (s, log := "Deadline reactor produced an output.")
    }
  )

// PeriodicDeadline: a sense-compute-actuate chain whose startup takes long.

/** The state of a sensor: the next value. */
type Counting[S] = Rec { val count: Int; def withCount(c: Int): S }

/** Takes `startupTime` at startup, then counts every `period` from `offset`. */
final class OffsetSensor(offset: Duration, period: Duration, startupTime: Duration) extends Reactor:
  type S <: Counting[S]
  def initial: S = Rec.of[S](count = 0)

  val y = Output[Int]
  val t = Timer(offset, period)

  override def outputs = Vector(y)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction(on = Vector(startup)) { (s, _) =>
      spend(startupTime)
      (s, Effects.none)
    },
    Reaction(on = Vector(t), effects = Vector(y))((s, _) =>
      (s.withCount(s.count + 1), y := s.count)
    )
  )

/** Takes `startupTime` at startup, then starts counting at the physical time it is done. */
final class StartupSensor(period: Duration, startupTime: Duration) extends Reactor:
  type S <: Counting[S]
  def initial: S = Rec.of[S](count = 0)

  val y = Output[Int]
  val a = LogicalAction[Unit]()

  override def outputs = Vector(y)
  override def actions = Vector(a)
  override def reactions = Vector(
    Reaction(on = Vector(startup), effects = Vector(a)) { (s, v) =>
      spend(startupTime)
      (s, a.scheduled((), Duration.nanos(v.physicalNow - v.startTime)))
    },
    Reaction(on = Vector(a), effects = Vector(y, a)) { (s, _) =>
      (s.withCount(s.count + 1), (y := s.count) ++ a.scheduled((), period))
    }
  )

final class Compute extends Stateless:
  val x = Input[Int]
  val y = Output[Int]

  override def inputs = Vector(x)
  override def outputs = Vector(y)
  override def reactions = Vector(
    Reaction(on = Vector(x), effects = Vector(y))((s, v) => (s, y := v.get(x)))
  )

/** Reports, per input, whether it met its 30 ms deadline. */
final class Actuator(deadline: Duration) extends Stateless:
  val x = Input[Int]
  val log = Output[Boolean]

  override def inputs = Vector(x)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S](on = Vector(x), effects = Vector(log))((s, _) => (s, log := true))
      .deadline(deadline)((s, _) => (s, log := false))
  )

/** Three chains. 1: naive, misses deadlines while startup runs. 2: timer offset = startup time. 3:
  * starts at the physical time startup ends. Needs 3 workers: the three startups run in parallel,
  * as on reactor-c's thread pool.
  */
final class PeriodicDeadline(
    period: Duration,
    startupTime: Duration,
    deadline: Duration = 30.ms
) extends Stateless:
  val s1 = Child(OffsetSensor(Duration.Zero, period, startupTime))
  val c1 = Child(Compute())
  val a1 = Child(Actuator(deadline))

  val s2 = Child(OffsetSensor(startupTime, period, startupTime))
  val c2 = Child(Compute())
  val a2 = Child(Actuator(deadline))

  val s3 = Child(StartupSensor(period, startupTime))
  val c3 = Child(Compute())
  val a3 = Child(Actuator(deadline))

  override def children = Vector(s1, c1, a1, s2, c2, a2, s3, c3, a3)
  override def connections = Vector(
    s1(_.y) ~> c1(_.x),
    c1(_.y) ~> a1(_.x),
    s2(_.y) ~> c2(_.x),
    c2(_.y) ~> a2(_.x),
    s3(_.y) ~> c3(_.x),
    c3(_.y) ~> a3(_.x)
  )

@main def deadlinesMain(): Unit =
  Run.print(Run.realTime(DeadlineTest(), 1.sec))
  Run.print(Run.realTime(PeriodicDeadline(500.ms, 2.sec), 5.sec, workers = 3))
