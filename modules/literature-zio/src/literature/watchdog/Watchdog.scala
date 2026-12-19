package literature.watchdog

import language.experimental.captureChecking

import literature.Run
import reactors.cap.*

/* Asch et al., "Software-Defined Watchdog Timers for Cyber-Physical Systems", 2025, Fig. 1 and 3;
 * LF playground `watchdog/Watchdog.lf` (the source and checker; its watcher differs, see README). */

/** Counts 1, 2, 3, ... every 500 ms from 500 ms; every fourth value takes 300 ms to produce. */
final class SometimesSlowSource extends Reactor:
  val out: Output[Int]^ = output[Int]
  val t: Timer^ = timer(500.ms, 500.ms)
  val count: State.Of[Int, this.type]^ = state(1)
  reaction(t).effects(out).writes(count).withPhysicalTime {
    if count.get % 4 == 0 then sleep(300.ms)
    out.set(count.get)
    count.update(_ + 1)
  }

/** Fig. 3: forwards inputs that are on time (deadline 250 ms). Each start arms the watchdog for 500
  * + 250 ms: if no good input comes by then, the reaction to `dog` sends a backup value at the
  * expiration, a predictable logical time.
  */
final class Watcher extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  val log: Output[String]^ = output[String]
  val next: State.Of[Int, this.type]^ = state(1)
  val dog: Watchdog^ = watchdog(500.ms)(())

  reaction(startup).effects(dog)(dog.start(250.ms))
  reaction(in)
    .effects(dog, out, log)
    .writes(next) {
      dog.start(250.ms)
      out.set(in.get)
      next.set(in.get + 1)
    }
    .deadline(250.ms)(log.set(s"late input ${in.get}, ignored"))
  reaction(dog).effects(out, dog, log).writes(next) {
    log.set(s"watchdog expired: backup output ${next.get}")
    out.set(next.get)
    next.update(_ + 1)
    dog.start()
  }
  reaction(shutdown).effects(dog)(dog.stop())

/** Expects 1, 2, 3, ... with no gap; `log` reports each value and whether it was the next one. */
final class Checker extends Reactor:
  val in: Input[Int]^ = input[Int]
  val log: Output[(Int, Boolean)]^ = output[(Int, Boolean)]
  val count: State.Of[Int, this.type]^ = state(1)
  reaction(in).effects(log).writes(count) {
    log.set((in.get, in.get == count.get))
    count.update(_ + 1)
  }

/** Three federates, so the slow source does not block the watcher's physical clock. */
final class WatchdogDemo extends Federation:
  val s: Federate[SometimesSlowSource] = federate[SometimesSlowSource](SometimesSlowSource())
  val w: Federate[Watcher] = federate[Watcher](Watcher())
  val c: Federate[Checker] = federate[Checker](Checker())
  link(s.out(_.out), w.in(_.in))
  link(w.out(_.out), c.in(_.in))

@main def watchdogMain(): Unit = Run.print(Run.federation(WatchdogDemo(), 5.sec))
