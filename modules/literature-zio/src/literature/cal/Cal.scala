package literature.cal

import literature.Run
import reactors.*

/* LF playground `distributed/CAL.lf` (Edward A. Lee); Lee et al., "Consistency vs. Availability in
 * Distributed Cyber-Physical Systems", TECS 2023. */

/** Counts 1, 2, 3, ... every `period`. */
final class Sense(period: Duration) extends Reactor:
  val out = output[Int]
  val t = timer(Duration.Zero, period)
  val count = state(1)
  reaction(t).effects(out) {
    out.set(count.get)
    count.update(_ + 1)
  }

/** Passes its input through, but takes `latency` of physical time to do it (L; source: 35 ms). */
final class Process(latency: Duration) extends Reactor:
  val in = input[Int]
  val out = output[Int]
  reaction(in).effects(out).withPhysicalTime {
    sleep(latency)
    out.set(in.get)
  }

/** Reports both inputs. The second reaction has a deadline (the availability requirement A; source:
  * 30 ms), but it cannot run before the first one when both inputs are present.
  */
final class Actuate(deadline: Duration) extends Reactor:
  val in1 = input[Int]
  val in2 = input[Int]
  val log = output[String]
  reaction(in1).effects(log)(log.set(s"in1=${in1.get}"))
  reaction(in2)
    .effects(log)(log.set(s"in2=${in2.get}"))
    .deadline(deadline)(log.set(s"in2=${in2.get} PANIC: deadline violated"))

/** Four federates. `tolerance` is the `after` delay on `c1 -> a.in1`, the tolerance for
  * inconsistency (C). `None` gives the strongest consistency, and the deadline is missed.
  */
final class Cal(
    period: Duration,
    tolerance: Option[Duration],
    latency: Duration = 35.ms,
    deadline: Duration = 30.ms
) extends Federation:
  val s1 = federate(Sense(period))
  val s2 = federate(Sense(period))
  val c1 = federate(Process(latency))
  val a = federate(Actuate(deadline))
  link(s1.out(_.out), c1.in(_.in))
  link(c1.out(_.out), a.in(_.in1), after = tolerance)
  link(s2.out(_.out), a.in(_.in2))

@main def calMain(): Unit =
  Run.print(Run.federation(Cal(1.sec, Some(200.ms)), 5.sec))
  Run.print(Run.federation(Cal(1.sec, None), 5.sec))
