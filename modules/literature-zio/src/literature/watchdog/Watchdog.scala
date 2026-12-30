package literature.watchdog

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*
import reactors.Federation.link

/* Asch et al., "Software-Defined Watchdog Timers for Cyber-Physical Systems", 2025, Fig. 1 and 3;
 * LF playground `watchdog/Watchdog.lf` (the source and checker; its watcher differs, see README). */

/** Counts 1, 2, 3, ... every 500 ms from 500 ms. Every fourth value takes 300 ms to produce: a cost
  * of the platform ([[WatchdogDemoCosts.slowSource]]), not code in the body.
  */
final class SometimesSlowSource extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 1)

  val out: Output[Int] = Output[Int]
  val t: Timer = Timer(500.ms, 500.ms)

  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S]
      .on(t)
      .effects(out)((s, _) => (s.withCount(s.count + 1), out := s.count))
      .named("produce")
  )

/** Fig. 3: forwards inputs that are on time (deadline 250 ms). Each start arms the watchdog for 500
  * + 250 ms: if no good input comes by then, the reaction to `dog` sends a backup value at the
  * expiration, a predictable logical time.
  */
final class Watcher extends Reactor:
  type S <: Rec { val next: Int; def withNext(n: Int): S }
  def initial: S = Rec.of[S](next = 1)

  val in: Input[Int] = Input[Int]
  val out: Output[Int] = Output[Int]
  val log: Output[String] = Output[String]
  val dog: Watchdog = Watchdog(500.ms)

  override def inputs = Vector(in)
  override def outputs = Vector(out, log)
  override def watchdogs = Vector(dog)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(dog)((s, _) => (s, dog.started(250.ms))),
    Reaction[S]
      .on(in)
      .effects(dog, out, log)
      .deadline(250.ms)((s, v) => (s, log := s"late input ${v.get(in)}, ignored")) { (s, v) =>
        (s.withNext(v.get(in) + 1), dog.started(250.ms) ++ (out := v.get(in)))
      },
    Reaction[S].on(dog).effects(out, dog, log) { (s, _) =>
      (
        s.withNext(s.next + 1),
        (log := s"watchdog expired: backup output ${s.next}") ++ (out := s.next) ++ dog.started()
      )
    },
    Reaction[S].on(shutdown).effects(dog)((s, _) => (s, dog.stopped))
  )

/** Expects 1, 2, 3, ... with no gap; `log` reports each value and whether it was the next one. */
final class Checker extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 1)

  val in: Input[Int] = Input[Int]
  val log: Output[(Int, Boolean)] = Output[(Int, Boolean)]

  override def inputs = Vector(in)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(in).effects(log) { (s, v) =>
      val x = v.get(in)
      (s.withCount(s.count + 1), log := ((x, x == s.count)))
    }
  )

/** Three federates, so the slow source does not block the watcher's physical clock. */
final class WatchdogDemo extends Federation:
  val sR: SometimesSlowSource = SometimesSlowSource()
  val s: Federate[SometimesSlowSource] = Federate(sR)
  val wR: Watcher = Watcher()
  val w: Federate[Watcher] = Federate(wR)
  val cR: Checker = Checker()
  val c: Federate[Checker] = Federate(cR)

  override def children = Vector(s, w, c)
  override def connections = Vector(
    link(s.port(sR.out), w.port(wR.in)),
    link(w.port(wR.out), c.port(cR.in))
  )
