package reactors

import language.experimental.captureChecking
import language.experimental.safe

/** Reactors whose reactions declare state footprints (`.state[F]`), for footprint parallelism. */
object FootprintPrograms:
  type Abcd[S] = Rec {
    val a: Int; def withA(v: Int): S
    val b: Int; def withB(v: Int): S
    val c: Int; def withC(v: Int): S
    val d: Int; def withD(v: Int): S
  }
  type A[S] = Rec { val a: Int; def withA(v: Int): S }
  type B[S] = Rec { val b: Int; def withB(v: Int): S }
  type C[S] = Rec { val c: Int; def withC(v: Int): S }
  type D[S] = Rec { val d: Int; def withD(v: Int): S }
  type ReadA[S] = Rec { val a: Int }
  type AToB[S] = Rec { val a: Int; def withB(v: Int): S }
  type CToD[S] = Rec { val c: Int; val d: Int; def withD(v: Int): S }

  /** `n` rounds of a pseudo-random step: a pure body that takes some time. */
  def work(x: Int, n: Int): Int =
    var h = x
    var i = 0
    while i < n do
      h = h * 1103515245 + 12345
      i += 1
    h

  /** Four reactions on one timer, each with its own field and output: one level. */
  final class Quad(rounds: Int) extends Reactor:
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
      Reaction[S].on(t).effects(oa).state[A] { (f, _) =>
        val v = work(f.a, rounds); (f.withA(v), oa := v)
      },
      Reaction[S].on(t).effects(ob).state[B] { (f, _) =>
        val v = work(f.b, rounds); (f.withB(v), ob := v)
      },
      Reaction[S].on(t).effects(oc).state[C] { (f, _) =>
        val v = work(f.c, rounds); (f.withC(v), oc := v)
      },
      Reaction[S].on(t).effects(od).state[D] { (f, _) =>
        val v = work(f.d, rounds); (f.withD(v), od := v)
      }
    )

  /** The footprint is field `a`; the body asks for field `b` by name. The type cannot reject it
    * (`selectDynamic` is a member of every `Rec`), so the record hides the field at run time.
    */
  final class Peek extends Reactor:
    type S <: Abcd[S]
    def initial: S = Rec.of[S](a = 1, b = 2, c = 3, d = 4)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).state[A]((f, _) => (f.withA(f.selectDynamic("b").hashCode), Effects.none))
    )

  /** Two readers of field `a` share a level (read-only footprints); the writer of `a` is last. */
  final class Readers extends Reactor:
    type S <: Abcd[S]
    def initial: S = Rec.of[S](a = 1, b = 2, c = 3, d = 4)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val o1: Output[Int] = Output[Int]
    val o2: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(o1, o2)
    override def reactions = Vector(
      Reaction[S].on(t).effects(o1).state[ReadA]((f, _) => (f, o1 := f.a)),
      Reaction[S].on(t).effects(o2).state[ReadA]((f, _) => (f, o2 := f.a * 10)),
      Reaction[S].on(t).state[A]((f, _) => (f.withA(f.a + 1), Effects.none))
    )

  /** A state field with a capital name: `withN` updates `N`, not `n`. */
  final class Capital extends Reactor:
    type S <: Rec { val N: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](N = 1)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out).state[[S] =>> Rec { val N: Int; def withN(v: Int): S }] {
        (f, _) => (f.withN(f.N + 1), out := f.N)
      }
    )

  /** Two reactions write one field: they keep their priority order (two levels). */
  final class Shared extends Reactor:
    type S <: Abcd[S]
    def initial: S = Rec.of[S](a = 1, b = 2, c = 3, d = 4)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val o1: Output[Int] = Output[Int]
    val o2: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(o1, o2)
    override def reactions = Vector(
      Reaction[S].on(t).effects(o1).state[A]((f, _) => (f.withA(f.a * 2), o1 := f.a)),
      Reaction[S].on(t).effects(o2).state[A]((f, _) => (f.withA(f.a + 1), o2 := f.a))
    )

  /** `first` precedes `second` by priority, and `second` feeds `first` through `o2 ~> i2` (in
    * [[LoopTop]]): LF rejects the cycle, also when the footprints are separate.
    */
  final class Looped extends Reactor:
    type S <: Abcd[S]
    def initial: S = Rec.of[S](a = 1, b = 2, c = 3, d = 4)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val i2: Input[Int] = Input[Int]
    val o: Output[Int] = Output[Int]
    val o2: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def inputs = Vector(i2)
    override def outputs = Vector(o, o2)
    override def reactions = Vector(
      Reaction[S].on(i2).effects(o).state[A]((f, v) => (f.withA(v.get(i2)), o := f.a)),
      Reaction[S].on(t).effects(o2).state[B]((f, _) => (f.withB(f.b + 1), o2 := f.b))
    )

  final class LoopTop extends Stateless:
    val looped: Looped = Looped()
    val c: Child.One[Looped] = Child.named("c", looped)
    override def children = Vector(c)
    override def connections = Vector(looped.o2 ~> looped.i2)

  /** One reaction of the menu of [[Random]]: kind, seed, output slot. */
  final case class Step(kind: Int, seed: Int, slot: Int)

  /** The bodies of [[Random]]: separate or overlapping footprints, or none (all of `S`). */
  object Menu:
    val kinds: Int = 6

    def make[S <: Abcd[S]](
        st: Step,
        t: Timer,
        o: Output[Int],
        rounds: Int,
        fp: Boolean
    ): Reaction[S] =
      val k = st.seed
      val r = Reaction[S].on(t).effects(o)
      st.kind match
        case 0 if fp =>
          r.state[A] { (f, _) =>
            val v = work(f.a + k, rounds); (f.withA(v), o := v)
          }
        case 1 if fp =>
          r.state[B] { (f, _) =>
            val v = work(f.b + k, rounds); (f.withB(v), o := v)
          }
        case 2 if fp =>
          r.state[C] { (f, _) =>
            val v = work(f.c + k, rounds); (f.withC(v), o := v)
          }
        case 3 if fp =>
          r.state[AToB] { (f, _) =>
            val v = work(f.a + k, rounds); (f.withB(v), o := v)
          }
        case 4 if fp =>
          r.state[CToD] { (f, _) =>
            val v = work(f.c + f.d + k, rounds); (f.withD(v), o := v)
          }
        case 0 =>
          r { (s, _) =>
            val v = work(s.a + k, rounds); (s.withA(v), o := v)
          }
        case 1 =>
          r { (s, _) =>
            val v = work(s.b + k, rounds); (s.withB(v), o := v)
          }
        case 2 =>
          r { (s, _) =>
            val v = work(s.c + k, rounds); (s.withC(v), o := v)
          }
        case 3 =>
          r { (s, _) =>
            val v = work(s.a + k, rounds); (s.withB(v), o := v)
          }
        case 4 =>
          r { (s, _) =>
            val v = work(s.c + s.d + k, rounds); (s.withD(v), o := v)
          }
        case _ =>
          r { (s, _) =>
            val v = work(s.a + s.b + s.c + s.d + k, rounds)
            (s.withA(v).withB(s.b + 1), o := v)
          }

  /** Up to six reactions from [[Menu]] on one timer; `fp = false` gives the same bodies without
    * footprints (each sees and writes all of `S`), which keeps LF's total order.
    */
  final class Random(steps: Vector[Step], rounds: Int, fp: Boolean) extends Reactor:
    type S <: Abcd[S]
    def initial: S = Rec.of[S](a = 1, b = 2, c = 3, d = 4)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val o0: Output[Int] = Output[Int]
    val o1: Output[Int] = Output[Int]
    val o2: Output[Int] = Output[Int]
    val o3: Output[Int] = Output[Int]
    val o4: Output[Int] = Output[Int]
    val o5: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(o0, o1, o2, o3, o4, o5)
    override def reactions = steps.map { st =>
      st.slot match
        case 0 => Menu.make[S](st, t, o0, rounds, fp)
        case 1 => Menu.make[S](st, t, o1, rounds, fp)
        case 2 => Menu.make[S](st, t, o2, rounds, fp)
        case 3 => Menu.make[S](st, t, o3, rounds, fp)
        case 4 => Menu.make[S](st, t, o4, rounds, fp)
        case _ => Menu.make[S](st, t, o5, rounds, fp)
    }
