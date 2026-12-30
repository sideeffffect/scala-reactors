package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors of features/009-determinism (capture-checked, safe mode). */
object DeterminismReactors:

  /** Writes `x` at startup to `out`. */
  final class Writer(x: Int) extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := x))
    )

  /** Two writers at startup: independent reactions of one level. */
  final class TwoWriters extends Stateless:
    val a: Child.One[Writer] = Child(Writer(1))
    val b: Child.One[Writer] = Child(Writer(2))
    override def children = Vector(a, b)

  /** A timer-triggered writer and a timer-triggered reader that uses the written value. */
  final class WriterReader extends Reactor:
    type S <: Rec { val n: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](n = 0)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s.withN(s.n + 1), out := s.n + 1))
    )

  final class UsesReader extends Stateless:
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val seen: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S].on(t).uses(in).effects(seen)((s, v) => (s, seen := v(in).getOrElse(-1)))
    )

  final class RaceProne extends Stateless:
    val wR: WriterReader = WriterReader()
    val w: Child.One[WriterReader] = Child(wR)
    val rR: UsesReader = UsesReader()
    val r: Child.One[UsesReader] = Child(rR)
    override def children = Vector(w, r)
    override def connections = Vector(wR.out ~> rR.in)
