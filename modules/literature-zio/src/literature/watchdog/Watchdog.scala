package literature.watchdog

import literature.Run
import reactors.*
import reactors.Federation.link

/* Asch et al., "Software-Defined Watchdog Timers for Cyber-Physical Systems", 2025, Fig. 1 and 3;
 * LF playground `watchdog/Watchdog.lf` (the source and checker; its watcher differs, see README). */

/** Counts 1, 2, 3, ... every 500 ms from 500 ms. Every fourth value takes 300 ms to produce: a cost
  * of the platform ([[WatchdogDemo.slowSource]]), not code in the body.
  */
final class SometimesSlowSource extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 1)

  val out = Output[Int]
  val t = Timer(500.ms, 500.ms)

  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S](on = Vector(t), effects = Vector(out))((s, _) =>
      (s.withCount(s.count + 1), out := s.count)
    ).named("produce")
  )

/** Fig. 3: forwards inputs that are on time (deadline 250 ms). Each start arms the watchdog for 500
  * + 250 ms: if no good input comes by then, the reaction to `dog` sends a backup value at the
  * expiration, a predictable logical time.
  */
final class Watcher extends Reactor:
  type S <: Rec { val next: Int; def withNext(n: Int): S }
  def initial: S = Rec.of[S](next = 1)

  val in = Input[Int]
  val out = Output[Int]
  val log = Output[String]
  val dog = Watchdog(500.ms)

  override def inputs = Vector(in)
  override def outputs = Vector(out, log)
  override def watchdogs = Vector(dog)
  override def reactions = Vector(
    Reaction(on = Vector(startup), effects = Vector(dog))((s, _) => (s, dog.started(250.ms))),
    Reaction[S](on = Vector(in), effects = Vector(dog, out, log)) { (s, v) =>
      (s.withNext(v.get(in) + 1), dog.started(250.ms) ++ (out := v.get(in)))
    }.deadline(250.ms)((s, v) => (s, log := s"late input ${v.get(in)}, ignored")),
    Reaction(on = Vector(dog), effects = Vector(out, dog, log)) { (s, _) =>
      (
        s.withNext(s.next + 1),
        (log := s"watchdog expired: backup output ${s.next}") ++ (out := s.next) ++ dog.started()
      )
    },
    Reaction(on = Vector(shutdown), effects = Vector(dog))((s, _) => (s, dog.stopped))
  )

/** Expects 1, 2, 3, ... with no gap; `log` reports each value and whether it was the next one. */
final class Checker extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 1)

  val in = Input[Int]
  val log = Output[(Int, Boolean)]

  override def inputs = Vector(in)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction(on = Vector(in), effects = Vector(log)) { (s, v) =>
      val x = v.get(in)
      (s.withCount(s.count + 1), log := ((x, x == s.count)))
    }
  )

/** Three federates, so the slow source does not block the watcher's physical clock. */
final class WatchdogDemo extends Federation:
  val s = Federate(SometimesSlowSource())
  val w = Federate(Watcher())
  val c = Federate(Checker())

  override def children = Vector(s, w, c)
  override def connections = Vector(
    link(s.out(_.out), w.in(_.in)),
    link(w.out(_.out), c.in(_.in))
  )

object WatchdogDemo:
  /** Value k is produced at 500 ms × k; every fourth one (each 2 s) takes 300 ms. */
  val slowSource: BodyTime = BodyTime.Virtual((fqn, t) =>
    if fqn == "main.s.produce" && t.time % 2.sec.toNanos == 0 then 300.ms else Duration.Zero
  )

@main def watchdogMain(): Unit =
  Run.print(Run.federation(WatchdogDemo(), 5.sec, WatchdogDemo.slowSource))
