package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors of features/004-precedence-and-levels (capture-checked, safe mode). */
object PrecedenceReactors:

  private def idle[S](t: TriggerRef^): Reaction[S] =
    Reaction[S].on(t)((s, _) => (s, Effects.none))

  private def idleIn[S](t: TriggerRef^, mode: Mode[?]^): Reaction[S] =
    Reaction[S].on(t).inMode(mode)((s, _) => (s, Effects.none))

  final class ThreeOnStartup extends Stateless:
    override def reactions = Vector(idle[S](startup), idle[S](startup), idle[S](startup))

  final class OneOnStartup extends Stateless:
    override def reactions = Vector(idle[S](startup))

  final class Unconnected extends Stateless:
    val aR: OneOnStartup = OneOnStartup()
    val a: Child.One[OneOnStartup] = Child(aR)
    val bR: OneOnStartup = OneOnStartup()
    val b: Child.One[OneOnStartup] = Child(bR)
    override def children = Vector(a, b)

  final class Writer extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := 1))
    )

  /** Triggered by a timer; reads `in` only as a source. */
  final class UsesReader extends Stateless:
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer()
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).uses(in)((s, _) => (s, Effects.none))
    )

  final class UsesTop extends Stateless:
    val wR: Writer = Writer()
    val w: Child.One[Writer] = Child(wR)
    val rR: UsesReader = UsesReader()
    val r: Child.One[UsesReader] = Child(rR)
    override def children = Vector(w, r)
    override def connections = Vector(wR.out ~> rR.in)

  final class Echo extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in)))
    )

  final class EchoRing extends Stateless:
    val aR: Echo = Echo()
    val a: Child.One[Echo] = Child(aR)
    val bR: Echo = Echo()
    val b: Child.One[Echo] = Child(bR)
    override def children = Vector(a, b)
    override def connections = Vector(aR.out ~> bR.in, bR.out ~> aR.in)

  final class SelfEcho extends Stateless:
    val eR: Echo = Echo()
    val e: Child.One[Echo] = Child(eR)
    override def children = Vector(e)
    override def connections = Vector(eR.out ~> eR.in)

  final class Ping extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := 0)),
      Reaction[S].on(in).effects(out) { (s, v) =>
        (s, Effects.when(v.get(in) < 3)(out := v.get(in) + 1))
      }
    )

  final class PingRing extends Stateless:
    val aR: Ping = Ping()
    val a: Child.One[Ping] = Child(aR)
    val bR: Ping = Ping()
    val b: Child.One[Ping] = Child(bR)
    override def children = Vector(a, b)
    override def connections =
      Vector((aR.out ~> bR.in).after(Duration.Zero), bR.out ~> aR.in)

  /** LF `PhysicalConnectionCycle.lf`: `a.out ~> b.in`, `b.out -> a.in`. */
  final class PhysicalCycle extends Stateless:
    val aR: Echo = Echo()
    val a: Child.One[Echo] = Child(aR)
    val bR: Echo = Echo()
    val b: Child.One[Echo] = Child(bR)
    override def children = Vector(a, b)
    override def connections = Vector((aR.out ~> bR.in).asPhysical, bR.out ~> aR.in)

  /** Two independent pass-through paths: `in1 -> p -> out1`, `in2 -> q -> out2`. */
  final class TwoPaths extends Stateless:
    val in1: Input[Int] = Input[Int]
    val in2: Input[Int] = Input[Int]
    val out1: Output[Int] = Output[Int]
    val out2: Output[Int] = Output[Int]
    val pR: Echo = Echo()
    val p: Child.One[Echo] = Child(pR)
    val qR: Echo = Echo()
    val q: Child.One[Echo] = Child(qR)
    override def inputs = Vector(in1, in2)
    override def outputs = Vector(out1, out2)
    override def children = Vector(p, q)
    override def connections =
      Vector(in1 ~> pR.in, pR.out ~> out1, in2 ~> qR.in, qR.out ~> out2)

  /** `w -> m.in1`, `m.out1 -> e -> m.in2`: a loop of reactors (m, e, m), not of reactions. */
  final class FalseLoop extends Stateless:
    val wR: Writer = Writer()
    val w: Child.One[Writer] = Child(wR)
    val mR: TwoPaths = TwoPaths()
    val m: Child.One[TwoPaths] = Child(mR)
    val eR: Echo = Echo()
    val e: Child.One[Echo] = Child(eR)
    override def children = Vector(w, m, e)
    override def connections =
      Vector(wR.out ~> mR.in1, mR.out1 ~> eR.in, eR.out ~> mR.in2)

  /** A composite with one path `in -> p -> out`, fed back from outside: a true loop. */
  final class OnePath extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val pR: Echo = Echo()
    val p: Child.One[Echo] = Child(pR)
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def children = Vector(p)
    override def connections = Vector(in ~> pR.in, pR.out ~> out)

  final class TrueLoop extends Stateless:
    val mR: OnePath = OnePath()
    val m: Child.One[OnePath] = Child(mR)
    override def children = Vector(m)
    override def connections = Vector(mR.out ~> mR.in)

  /** One reaction outside modes, then one in each of two modes. */
  /** With `outsideLast`, the reaction outside modes is declared after the two modal ones. */
  final class TwoModes(outsideLast: Boolean = false) extends Stateless:
    val a: Mode[Rec] = Mode[Rec](initial = true)
    val b: Mode[Rec] = Mode[Rec]()
    override def modes = Vector(a, b)
    override def reactions =
      val modal = Vector(idleIn[S](startup, a), idleIn[S](startup, b))
      if outsideLast then modal :+ idle[S](startup) else idle[S](startup) +: modal

  /** Mode `a` reads `inA` and writes `outB`; mode `b` (or `a` too, if `oneMode`) reads `inB` and
    * writes `outA`. Each reaction switches to the other mode; a 1 ms timer triggers both.
    */
  final class Flip(oneMode: Boolean) extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val inA: Input[Int] = Input[Int]
    val inB: Input[Int] = Input[Int]
    val outA: Output[Int] = Output[Int]
    val outB: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val a: Mode[S] = Mode[S](initial = true)
    val b: Mode[S] = Mode[S]()
    override def inputs = Vector(inA, inB)
    override def outputs = Vector(outA, outB)
    override def timers = Vector(t)
    override def modes = Vector(a, b)
    override def reactions = Vector(
      Reaction[S].on(t, inA).effects(outB, b.reset).inMode(a) { (s, _) =>
        (s.withN(s.n + 1), (outB := s.n + 1) ++ b.reset.effect)
      },
      Reaction[S].on(t, inB).effects(outA, a.reset).inMode(if oneMode then a else b)((s, _) => (s.withN(s.n + 1), (outA := s.n + 1) ++ a.reset.effect))
    )

  /** `m.outA -> m.inA`, `m.outB -> m.inB`: a loop through the two reactions of `m`. */
  final class FlipLoop(oneMode: Boolean) extends Stateless:
    val mR: Flip = Flip(oneMode)
    val m: Child.One[Flip] = Child(mR)
    override def children = Vector(m)
    override def connections = Vector(mR.outA ~> mR.inA, mR.outB ~> mR.inB)

  /** Two echoes in modes `x` and `y` of the parent, connected in a ring outside modes. */
  /** lfc ModeLoop: mode `two` reads `in2` (declared first); mode `one` writes `out` at startup. */
  final class ModalAcrossLoop extends Stateless:
    val in2: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val two: Mode[Rec] = Mode[Rec]()
    val one: Mode[Rec] = Mode[Rec](initial = true)
    override def inputs = Vector(in2)
    override def outputs = Vector(out)
    override def modes = Vector(two, one)
    override def reactions = Vector(
      idleIn[S](in2, two),
      Reaction[S].on(startup).effects(out).inMode(one)((s, _) =>
        (s, out := 1)
      )
    )

  /** `out` of the modal reactor goes through an echo back to its `in2`, without delay. */
  final class ModeLoop extends Stateless:
    val mR: ModalAcrossLoop = ModalAcrossLoop()
    val m: Child.One[ModalAcrossLoop] = Child(mR)
    val eR: Echo = Echo()
    val e: Child.One[Echo] = Child(eR)
    override def children = Vector(m, e)
    override def connections = Vector(mR.out ~> eR.in, eR.out ~> mR.in2)

  final class EchoesInModes extends Stateless:
    val x: Mode[Rec] = Mode[Rec](initial = true)
    val y: Mode[Rec] = Mode[Rec]()
    val aR: Echo = Echo()
    val a: Child.One[Echo] = Child(aR, mode = Some(x))
    val bR: Echo = Echo()
    val b: Child.One[Echo] = Child(bR, mode = Some(y))
    override def modes = Vector(x, y)
    override def children = Vector(a, b)
    override def connections = Vector(aR.out ~> bR.in, bR.out ~> aR.in)

  final class Work(idx: Int) extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out) { (s, v) =>
        (s, out := (1 to 1000).foldLeft(v.get(in) + idx)((a, b) => (a * 31 + b) % 1000003))
      }
    )

  /** A bank of `n` workers fed by a 1 ms timer; their outputs are summed. */
  final class Fan(n: Int) extends Reactor:
    type S <: Shapes.Count[S]
    def initial: S = Rec.of[S](count = 0)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val ws: Bank[Work] = Bank(n)(Work(_))
    val wsIn: BankPorts[Int] = ws.ports(_.in)
    val wsOut: BankPorts[Int] = ws.ports(_.out)
    val sum: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def children = Vector(ws)
    override def outputs = Vector(sum)
    override def reactions = Vector(
      Reaction[S].on(t).effects(wsIn) { (s, _) =>
        val c = s.count + 1
        (s.withCount(c), Effects.all(wsIn.channels.map(_ := c)))
      },
      Reaction[S].on(wsOut).effects(sum) { (s, v) =>
        (s, sum := wsOut.channels.map(c => v.get(c)).sum)
      }
    )
