package literature.deadlines

import language.experimental.captureChecking

import literature.Run
import reactors.cap.*

/* LF handbook, "Deadlines" (Deadline and DeadlineTest); LF playground `deadlines/PeriodicDeadline.lf`
 * (Edward A. Lee). */

/** The handbook's `Deadline` (renamed: `reactors.Deadline` exists). If `x` is handled more than 10
  * ms after its tag in physical time, the handler runs instead of the body and forwards `x` on `d`.
  */
final class WithDeadline(deadline: Duration = 10.ms) extends Reactor:
  val x: Input[Int]^ = input[Int]
  val d: Output[Int]^ = output[Int]
  val log: Output[String]^ = output[String]
  reaction(x)
    .effects(d, log)(log.set("Normal reaction."))
    .deadline(deadline) {
      log.set("Deadline violation detected.")
      d.set(x.get)
    }

/** The handbook's `DeadlineTest`: the second input is set by a reaction that then sleeps 20 ms. The
  * value of an output is known only when the reaction that sets it returns, so it is late.
  */
final class DeadlineTest(deadline: Duration = 10.ms, work: Duration = 20.ms) extends Reactor:
  val a: LogicalAction[Unit]^ = logicalAction[Unit]()
  val d: WithDeadline^ = child(WithDeadline(deadline))
  val log: Output[String]^ = output[String]
  reaction(startup).effects(d.x, a) {
    d.x.set(0)
    a.schedule(())
  }
  reaction(a).effects(d.x).withPhysicalTime {
    d.x.set(0)
    sleep(work)
  }
  reaction(d.d).effects(log)(log.set("Deadline reactor produced an output."))

// PeriodicDeadline: a sense-compute-actuate chain whose startup takes long.

/** Sleeps `startupTime` at startup, then counts every `period` from `offset`. */
final class OffsetSensor(offset: Duration, period: Duration, startupTime: Duration) extends Reactor:
  val y: Output[Int]^ = output[Int]
  val count: State.Of[Int, this.type]^ = state(0)
  val t: Timer^ = timer(offset, period)
  reaction(startup).withPhysicalTime(sleep(startupTime))
  reaction(t).effects(y).writes(count) {
    y.set(count.get)
    count.update(_ + 1)
  }

/** Sleeps `startupTime` at startup, then starts counting at the physical time it is done. */
final class StartupSensor(period: Duration, startupTime: Duration) extends Reactor:
  val y: Output[Int]^ = output[Int]
  val count: State.Of[Int, this.type]^ = state(0)
  val a: LogicalAction[Unit]^ = logicalAction[Unit]()
  reaction(startup).effects(a).withPhysicalTime {
    sleep(startupTime)
    a.schedule((), physicalElapsed)
  }
  reaction(a).effects(y, a).writes(count) {
    y.set(count.get)
    count.update(_ + 1)
    a.schedule((), period)
  }

final class Compute extends Reactor:
  val x: Input[Int]^ = input[Int]
  val y: Output[Int]^ = output[Int]
  reaction(x).effects(y)(y.set(x.get))

/** Reports, per input, whether it met its 30 ms deadline. */
final class Actuator(deadline: Duration) extends Reactor:
  val x: Input[Int]^ = input[Int]
  val log: Output[Boolean]^ = output[Boolean]
  reaction(x).effects(log)(log.set(true)).deadline(deadline)(log.set(false))

/** Three chains. 1: naive, misses deadlines while startup runs. 2: timer offset = startup time. 3:
  * starts at the physical time startup ends. Needs 3 workers: the three startups run in parallel,
  * as on reactor-c's thread pool.
  */
final class PeriodicDeadline(
    period: Duration,
    startupTime: Duration,
    deadline: Duration = 30.ms
) extends Reactor:
  val s1: OffsetSensor^ = child(OffsetSensor(Duration.Zero, period, startupTime))
  val c1: Compute^ = child(Compute())
  val a1: Actuator^ = child(Actuator(deadline))
  connect(s1.y, c1.x)
  connect(c1.y, a1.x)

  val s2: OffsetSensor^ = child(OffsetSensor(startupTime, period, startupTime))
  val c2: Compute^ = child(Compute())
  val a2: Actuator^ = child(Actuator(deadline))
  connect(s2.y, c2.x)
  connect(c2.y, a2.x)

  val s3: StartupSensor^ = child(StartupSensor(period, startupTime))
  val c3: Compute^ = child(Compute())
  val a3: Actuator^ = child(Actuator(deadline))
  connect(s3.y, c3.x)
  connect(c3.y, a3.x)

@main def deadlinesMain(): Unit =
  Run.print(Run.realTime(DeadlineTest(), 1.sec))
  Run.print(Run.realTime(PeriodicDeadline(500.ms, 2.sec), 5.sec, workers = 3))
