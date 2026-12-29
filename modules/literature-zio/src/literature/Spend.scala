package literature

import reactors.Duration

/** A computation that takes `d` of physical time: the `lf_sleep(d)` with which the LF sources model
  * the run time of a vision algorithm, a process or a slow startup. These programs are about that
  * physical time (deadlines, consistency against availability, tardy messages), so their bodies
  * must really take it on the zio runtime, which runs bodies on the system clock.
  *
  * Side effect: it blocks the calling thread. This is the one impure call of the example bodies, a
  * device of these real-time demos, not DSL: the DSL has no `sleep`. A test on a virtual platform
  * gives a body its cost with `BodyTime.Virtual` instead.
  */
def spend(d: Duration): Unit =
  val ns = d.toNanos.max(0L)
  Thread.sleep(ns / 1000000L, (ns % 1000000L).toInt)
