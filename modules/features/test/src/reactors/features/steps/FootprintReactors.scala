package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*
import reactors.FootprintPrograms.{A, Abcd, B, C, D, work}

/** Reactors of `features/035-footprint-parallelism` that `FootprintPrograms` does not have
  * (capture-checked, safe mode).
  */
object FootprintReactors:

  /** `Quad` without footprints: each body sees and writes all of `S`. */
  final class QuadPlain(rounds: Int) extends Reactor:
    type S <: Abcd[S]
    def initial: S = Rec.of[S](a = 1, b = 2, c = 3, d = 4)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val oa: Output[Int] = Output[Int]
    val ob: Output[Int] = Output[Int]
    val oc: Output[Int] = Output[Int]
    val od: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(oa, ob, oc, od)
    override def reactions = Vector(
      Reaction[S].on(t).effects(oa) { (s, _) =>
        val v = work(s.a, rounds); (s.withA(v), oa := v)
      },
      Reaction[S].on(t).effects(ob) { (s, _) =>
        val v = work(s.b, rounds); (s.withB(v), ob := v)
      },
      Reaction[S].on(t).effects(oc) { (s, _) =>
        val v = work(s.c, rounds); (s.withC(v), oc := v)
      },
      Reaction[S].on(t).effects(od) { (s, _) =>
        val v = work(s.d, rounds); (s.withD(v), od := v)
      }
    )

  /** `Quad` whose first reaction also has a deadline: it keeps the priority order. */
  final class QuadDeadline(rounds: Int) extends Reactor:
    type S <: Abcd[S]
    def initial: S = Rec.of[S](a = 1, b = 2, c = 3, d = 4)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val oa: Output[Int] = Output[Int]
    val ob: Output[Int] = Output[Int]
    val oc: Output[Int] = Output[Int]
    val od: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(oa, ob, oc, od)
    override def reactions = Vector(
      Reaction[S].on(t).effects(oa).state[A[S]].deadlineHint(1.sec) { (f, _) =>
        val v = work(f.a, rounds); (f.withA(v), oa := v)
      },
      Reaction[S].on(t).effects(ob).state[B[S]] { (f, _) =>
        val v = work(f.b, rounds); (f.withB(v), ob := v)
      },
      Reaction[S].on(t).effects(oc).state[C[S]] { (f, _) =>
        val v = work(f.c, rounds); (f.withC(v), oc := v)
      },
      Reaction[S].on(t).effects(od).state[D[S]] { (f, _) =>
        val v = work(f.d, rounds); (f.withD(v), od := v)
      }
    )

  /** Counts on a timer; field `a`, footprint `A`. */
  final class Counting extends Reactor:
    type S <: A[S]
    def initial: S = Rec.of[S](a = 0)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out).state[A[S]]((f, _) => (f.withA(f.a + 1), out := f.a + 1))
    )

  /** Adds its input to field `b`; footprint `B`. */
  final class Adder extends Reactor:
    type S <: B[S]
    def initial: S = Rec.of[S](b = 0)
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out).state[B[S]] { (f, v) =>
        val n = f.b + v.get(in); (f.withB(n), out := n)
      }
    )

  /** Two reactors with footprints, connected: the connection orders their reactions. */
  final class Pipe extends Stateless:
    val srcR: Counting = Counting()
    val src: Child.One[Counting] = Child.named("src", srcR)
    val addR: Adder = Adder()
    val add: Child.One[Adder] = Child.named("add", addR)
    override def children = Vector(src, add)
    override def connections = Vector(srcR.out ~> addR.in)
