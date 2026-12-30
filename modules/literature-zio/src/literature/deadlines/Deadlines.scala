package literature.deadlines

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/* LF handbook, "Deadlines" (Deadline and DeadlineTest); LF playground `deadlines/PeriodicDeadline.lf`
 * (Edward A. Lee). */

/** The handbook's `Deadline` (renamed: `reactors.Deadline` exists). If `x` is handled more than 10
  * ms after its tag in physical time, the handler runs instead of the body and forwards `x` on `d`.
  */
final class WithDeadline(deadline: Duration = 10.ms) extends Stateless:
  val x: Input[Int] = Input[Int]
  val d: Output[Int] = Output[Int]
  val log: Output[String] = Output[String]

  override def inputs = Vector(x)
  override def outputs = Vector(d, log)
  override def reactions = Vector(
    Reaction[S]
      .on(x)
      .effects(d, log)
      .deadline(deadline)({ (s, v) =>
        (s, (log := "Deadline violation detected.") ++ (d := v.get(x)))
      })((s, _) => (s, log := "Normal reaction."))
  )

/** The handbook's `DeadlineTest`: the second input is set by a reaction `work` that then takes
  * physical time ([[DeadlineTestCosts.work]], a cost of the platform). The value of an output is
  * known only when the reaction that sets it returns, so it is late.
  */
final class DeadlineTest(deadline: Duration = 10.ms) extends Stateless:
  val a: Action[Unit] = LogicalAction[Unit]()
  val dR: WithDeadline = WithDeadline(deadline)
  val d: Child.One[WithDeadline] = Child(dR)
  val log: Output[String] = Output[String]

  override def actions = Vector(a)
  override def children = Vector(d)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(dR.x, a) { (s, _) =>
      (s, (dR.x := 0) ++ a.scheduled(()))
    },
    Reaction[S].on(a).effects(dR.x)((s, _) => (s, dR.x := 0)).named("work"),
    Reaction[S].on(dR.d).effects(log) { (s, _) =>
      (s, log := "Deadline reactor produced an output.")
    }
  )

// PeriodicDeadline: a sense-compute-actuate chain whose startup takes long.

/** The state of a sensor: the next value. */
type Counting[S] = Rec { val count: Int; def withCount(c: Int): S }

/** Its `startup` reaction takes long ([[PeriodicDeadlineCosts.startup]]); it counts every `period`
  * from `offset`.
  */
final class OffsetSensor(offset: Duration, period: Duration) extends Reactor:
  type S <: Counting[S]
  def initial: S = Rec.of[S](count = 0)

  val y: Output[Int] = Output[Int]
  val t: Timer = Timer(offset, period)

  override def outputs = Vector(y)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(startup)((s, _) => (s, Effects.none)).named("startup"),
    Reaction[S].on(t).effects(y)((s, _) => (s.withCount(s.count + 1), y := s.count))
  )

/** Its `startup` reaction takes long; it starts counting at the physical time that reaction ends.
  */
final class StartupSensor(period: Duration) extends Reactor:
  type S <: Counting[S]
  def initial: S = Rec.of[S](count = 0)

  val y: Output[Int] = Output[Int]
  val a: Action[Unit] = LogicalAction[Unit]()

  override def outputs = Vector(y)
  override def actions = Vector(a)
  override def reactions = Vector(
    Reaction[S]
      .on(startup)
      .effects(a) { (s, v) =>
        (s, a.scheduled((), Duration.nanos(v.physicalNow - v.startTime)))
      }
      .named("startup"),
    Reaction[S].on(a).effects(y, a) { (s, _) =>
      (s.withCount(s.count + 1), (y := s.count) ++ a.scheduled((), period))
    }
  )

final class Compute extends Stateless:
  val x: Input[Int] = Input[Int]
  val y: Output[Int] = Output[Int]

  override def inputs = Vector(x)
  override def outputs = Vector(y)
  override def reactions = Vector(
    Reaction[S].on(x).effects(y)((s, v) => (s, y := v.get(x)))
  )

/** Reports, per input, whether it met its 30 ms deadline. */
final class Actuator(deadline: Duration) extends Stateless:
  val x: Input[Int] = Input[Int]
  val log: Output[Boolean] = Output[Boolean]

  override def inputs = Vector(x)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S]
      .on(x)
      .effects(log)
      .deadline(deadline)((s, _) => (s, log := false))((s, _) => (s, log := true))
  )

/** Three chains. 1: naive, misses deadlines while startup runs. 2: timer offset = `startupTime`,
  * the expected startup time. 3: starts at the physical time startup ends. Run it with
  * [[PeriodicDeadlineCosts.startup]] and 3 workers: the three startups run in parallel, as on
  * reactor-c's thread pool.
  */
final class PeriodicDeadline(
    period: Duration,
    startupTime: Duration,
    deadline: Duration = 30.ms
) extends Stateless:
  val s1R: OffsetSensor = OffsetSensor(Duration.Zero, period)
  val s1: Child.One[OffsetSensor] = Child(s1R)
  val c1R: Compute = Compute()
  val c1: Child.One[Compute] = Child(c1R)
  val a1R: Actuator = Actuator(deadline)
  val a1: Child.One[Actuator] = Child(a1R)

  val s2R: OffsetSensor = OffsetSensor(startupTime, period)
  val s2: Child.One[OffsetSensor] = Child(s2R)
  val c2R: Compute = Compute()
  val c2: Child.One[Compute] = Child(c2R)
  val a2R: Actuator = Actuator(deadline)
  val a2: Child.One[Actuator] = Child(a2R)

  val s3R: StartupSensor = StartupSensor(period)
  val s3: Child.One[StartupSensor] = Child(s3R)
  val c3R: Compute = Compute()
  val c3: Child.One[Compute] = Child(c3R)
  val a3R: Actuator = Actuator(deadline)
  val a3: Child.One[Actuator] = Child(a3R)

  override def children = Vector(s1, c1, a1, s2, c2, a2, s3, c3, a3)
  override def connections = Vector(
    s1R.y ~> c1R.x,
    c1R.y ~> a1R.x,
    s2R.y ~> c2R.x,
    c2R.y ~> a2R.x,
    s3R.y ~> c3R.x,
    c3R.y ~> a3R.x
  )
