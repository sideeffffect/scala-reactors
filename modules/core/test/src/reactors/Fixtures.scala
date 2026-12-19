package reactors

import language.experimental.captureChecking

import reactors.cap.*

// Small reactors shared by the tests.

final class Counter(period: Duration = 1.sec) extends Reactor:
  val out: Output[Int]^ = output[Int]
  val t: Timer^ = timer(Duration.Zero, period)
  val count: State.Of[Int, this.type]^ = state(0)
  reaction(t).effects(out).writes(count) {
    count.update(_ + 1)
    out.set(count.get)
  }

final class Doubler extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  reaction(in).effects(out)(out.set(in.get * 2))

/** A body and a deadline handler, for the source text kept for LF export. */
final class BodyText extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  reaction(in).effects(out)(out.set(in.get * 2))
  reaction(in)(()).deadline(1.ms)(requestStop())

final class Sink extends Reactor:
  val in: Input[Int]^ = input[Int]
  val seen: State.Of[Vector[(Tag, Int)], this.type]^ = state(Vector.empty[(Tag, Int)])
  reaction(in).writes(seen)(seen.update(_ :+ (elapsedTag, in.get)))

final class Pipeline(delay: Option[Duration]) extends Reactor:
  val c: Counter^ = child(Counter())
  val d: Doubler^ = child(Doubler())
  val s: Sink^ = child(Sink())
  delay match
    case Some(x) => connect(c.out, d.in, x)
    case None    => connect(c.out, d.in)
  connect(d.out, s.in)

/** Doubles with a pure reaction and counts inputs in pure state. */
final class PureDoubler extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  val n: State.Of[Int, this.type]^ = state(0)
  reaction(in).effects(out).writes(n).pure {
    if in.isPresent then (out := in.get * 2) ++ (n := n.get + 1) else Effects.none
  }
