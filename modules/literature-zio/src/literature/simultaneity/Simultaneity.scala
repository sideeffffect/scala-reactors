package literature.simultaneity

import literature.Run
import reactors.*

/* LF playground `patterns/Simultaneity.lf`; LF handbook, "Superdense Time". */

/** Counts 0, 1, 2, ... every `period`. */
final class Source(period: Duration) extends Reactor:
  val out = output[Int]
  val t = timer(Duration.Zero, period)
  val count = state(0)
  reaction(t).effects(out) {
    out.set(count.get)
    count.update(_ + 1)
  }

/** One reaction to two inputs. It runs once per tag, and sees which inputs are present. */
final class Sink extends Reactor:
  val in1 = input[Int]
  val in2 = input[Int]
  val log = output[(Option[Int], Option[Int])]
  reaction(in1, in2).effects(log)(log.set((in1.getOption, in2.getOption)))

/** Two sources with periods 100 ms and 200 ms: every second tag has both inputs present. */
final class Simultaneity extends Reactor:
  val s1 = child(Source(100.ms))
  val s2 = child(Source(200.ms))
  val s = child(Sink())
  connect(s1.out, s.in1)
  connect(s2.out, s.in2)

/** A zero-delay action: each schedule advances the microstep, not the time. */
final class Microsteps extends Reactor:
  val log = output[Int]
  val count = state(1)
  val a = logicalAction[Unit]()
  reaction(startup, a).effects(a, log) {
    log.set(count.get)
    if count.get < 5 then a.schedule(())
    count.update(_ + 1)
  }

/** Reports which of its inputs are present. */
final class Destination extends Reactor:
  val x = input[Int]
  val y = input[Int]
  val log = output[String]
  reaction(x, y).effects(log) {
    log.set(Seq(x -> "x", y -> "y").collect { case (p, n) if p.isPresent => n }.mkString(","))
  }

/** `x` at (0, 0) and `y` at (0, 1): same time, different tags, so never simultaneous. */
final class NotSimultaneous extends Reactor:
  val d = child(Destination())
  val repeat = logicalAction[Unit]()
  reaction(startup).effects(d.x, repeat) {
    d.x.set(1)
    repeat.schedule(())
  }
  reaction(repeat).effects(d.y)(d.y.set(1))

@main def simultaneityMain(): Unit =
  Run.print(Run.fast(Simultaneity(), 1.sec))
  Run.print(Run.fast(Microsteps(), 1.sec))
  Run.print(Run.fast(NotSimultaneous(), 1.sec))
