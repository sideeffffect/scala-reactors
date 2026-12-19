package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

/** A main reactor with a physical action `a` (payload `Int`) and a logical action `l`. The reaction
  * to `a` writes the payload to `out`. With `atStartup = Some(v)`, a startup reaction sleeps
  * `sleeps._1`, schedules `a` with payload v (at the physical time of the call), then sleeps
  * `sleeps._2` (LF `lf_sleep`). Each run of the reaction to `a` releases `handled` (for a driver
  * thread that must not outrun the loop).
  */
final class PhysicalProbe(
    minDelay: Duration,
    spacing: Option[Duration],
    policy: Policy,
    atStartup: Option[Int],
    sleeps: (Duration, Duration) = (Duration.Zero, Duration.Zero)
) extends Reactor:
  val a: PhysicalAction[Int]^ = physicalActionNamed[Int]("a", minDelay, spacing, policy, "Int")
  val l: LogicalAction[Int]^ = logicalActionNamed[Int]("l", Duration.Zero, None, Policy.Defer, "Int")
  val out: Output[Int]^ = outputNamed[Int]("out", "Int")
  val handled: java.util.concurrent.Semaphore = java.util.concurrent.Semaphore(0)
  atStartup.foreach { v =>
    reaction(startup).effects(a).withPhysicalTime {
      sleep(sleeps._1)
      a.schedule(v)
      sleep(sleeps._2)
    }
    ()
  }
  reaction(a).effects(out) {
    out.set(a.get)
    handled.release()
  }
  reaction(l)(())

/** A main reactor whose physical source reads the start time from its handle, waits until `atMs`
  * after it, then schedules `a` with payload 1. The reaction to `a` writes it to `out` and stops.
  */
final class StartTimeSource(atMs: Long) extends Reactor:
  val a: PhysicalAction[Int]^ = physicalAction[Int]()
  val out: Output[Int]^ = output[Int]
  val seen: java.util.concurrent.atomic.AtomicLong = java.util.concurrent.atomic.AtomicLong(-1L)
  physicalSource(a) { h =>
    seen.set(h.startTime)
    // The handle's start time is wall-clock ns since the epoch.
    val wait = (h.startTime + atMs * 1000000L - System.currentTimeMillis * 1000000L) / 1000000L
    if wait > 0 then Thread.sleep(wait)
    h.schedule(1)
  }
  reaction(a).effects(out) {
    out.set(a.get)
    requestStop()
  }
