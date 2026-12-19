package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

object DeterminismStepsPrograms:

  /** Writes `x` at startup to `out`. */
  final class Writer(x: Int) extends Reactor:
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(out)(out.set(x))

  /** Two writers at startup: independent reactions of one level. */
  final class TwoWriters extends Reactor:
    val a: Writer^ = child(Writer(1))
    val b: Writer^ = child(Writer(2))

  /** A timer-triggered writer and a timer-triggered reader that uses the written value. */
  final class WriterReader extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 1.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    val out: Output[Int]^ = output[Int]
    reaction(t).effects(out).writes(n) {
      n.update(_ + 1)
      out.set(n.get)
    }

  final class UsesReader extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer(Duration.Zero, 1.ms)
    val seen: Output[Int]^ = output[Int]
    reaction(t).sources(in).effects(seen)(seen.set(in.getOption.getOrElse(-1)))

  final class RaceProne extends Reactor:
    val w: WriterReader^ = child(WriterReader())
    val r: UsesReader^ = child(UsesReader())
    connect(w.out, r.in)
