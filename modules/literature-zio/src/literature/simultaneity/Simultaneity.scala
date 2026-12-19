package literature.simultaneity

import language.experimental.captureChecking

import literature.Run
import reactors.cap.*

/* LF playground `patterns/Simultaneity.lf`; LF handbook, "Superdense Time". */

/** Counts 0, 1, 2, ... every `period`. */
final class Source(period: Duration) extends Reactor:
  val out: Output[Int]^ = output[Int]
  val t: Timer^ = timer(Duration.Zero, period)
  val count: State.Of[Int, this.type]^ = state(0)
  reaction(t).effects(out).writes(count) {
    out.set(count.get)
    count.update(_ + 1)
  }

/** One reaction to two inputs. It runs once per tag, and sees which inputs are present. */
final class Sink extends Reactor:
  val in1: Input[Int]^ = input[Int]
  val in2: Input[Int]^ = input[Int]
  val log: Output[(Option[Int], Option[Int])]^ = output[(Option[Int], Option[Int])]
  reaction(in1, in2).effects(log)(log.set((in1.getOption, in2.getOption)))

/** Two sources with periods 100 ms and 200 ms: every second tag has both inputs present. */
final class Simultaneity extends Reactor:
  val s1: Source^ = child(Source(100.ms))
  val s2: Source^ = child(Source(200.ms))
  val s: Sink^ = child(Sink())
  connect(s1.out, s.in1)
  connect(s2.out, s.in2)

/** A zero-delay action: each schedule advances the microstep, not the time. */
final class Microsteps extends Reactor:
  val log: Output[Int]^ = output[Int]
  val count: State.Of[Int, this.type]^ = state(1)
  val a: LogicalAction[Unit]^ = logicalAction[Unit]()
  reaction(startup, a).effects(a, log).writes(count) {
    log.set(count.get)
    if count.get < 5 then a.schedule(())
    count.update(_ + 1)
  }

/** Reports which of its inputs are present. */
final class Destination extends Reactor:
  val x: Input[Int]^ = input[Int]
  val y: Input[Int]^ = input[Int]
  val log: Output[String]^ = output[String]
  reaction(x, y).effects(log) {
    log.set(Vector(if x.isPresent then "x" else "", if y.isPresent then "y" else "").filter(_.nonEmpty).mkString(","))
  }

/** `x` at (0, 0) and `y` at (0, 1): same time, different tags, so never simultaneous. */
final class NotSimultaneous extends Reactor:
  val d: Destination^ = child(Destination())
  val repeat: LogicalAction[Unit]^ = logicalAction[Unit]()
  reaction(startup).effects(d.x, repeat) {
    d.x.set(1)
    repeat.schedule(())
  }
  reaction(repeat).effects(d.y)(d.y.set(1))

@main def simultaneityMain(): Unit =
  Run.print(Run.fast(Simultaneity(), 1.sec))
  Run.print(Run.fast(Microsteps(), 1.sec))
  Run.print(Run.fast(NotSimultaneous(), 1.sec))
