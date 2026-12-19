package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

object PrecedenceStepsPrograms:

  /** Each reaction writes the reactor's state `n`, as an LF body may (the old DSL assumed it for
    * every reaction). Reactions that declare separate footprints may share a level instead (phase
    * 2b, [[reactors.Footprint]]); their priority edges stay in [[reactors.Assembly.priorityOrder]].
    */
  final class ThreeOnStartup extends Reactor:
    val n: State.Of[Int, this.type]^ = state(0)
    reaction(startup).writes(n)(n.update(_ + 1))
    reaction(startup).writes(n)(n.update(_ + 1))
    reaction(startup).writes(n)(n.update(_ + 1))

  final class OneOnStartup extends Reactor:
    reaction(startup)(())

  final class Unconnected extends Reactor:
    val a: OneOnStartup^ = child(OneOnStartup())
    val b: OneOnStartup^ = child(OneOnStartup())

  final class Writer extends Reactor:
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(out)(out.set(1))

  /** Triggered by a timer; reads `in` only as a source. */
  final class UsesReader extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer()
    reaction(t).sources(in)(())

  final class UsesTop extends Reactor:
    val w: Writer^ = child(Writer())
    val r: UsesReader^ = child(UsesReader())
    connect(w.out, r.in)

  final class Echo extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(in).effects(out)(out.set(in.get))

  final class EchoRing extends Reactor:
    val a: Echo^ = child(Echo())
    val b: Echo^ = child(Echo())
    connect(a.out, b.in)
    connect(b.out, a.in)

  final class SelfEcho extends Reactor:
    val e: Echo^ = child(Echo())
    connect(e.out, e.in)

  final class Ping extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(out)(out.set(0))
    reaction(in).effects(out)(if in.get < 3 then out.set(in.get + 1))

  final class PingRing extends Reactor:
    val a: Ping^ = child(Ping())
    val b: Ping^ = child(Ping())
    connect(a.out, b.in, Duration.Zero)
    connect(b.out, a.in)

  /** LF `PhysicalConnectionCycle.lf`: `a.out ~> b.in`, `b.out -> a.in`. */
  final class PhysicalCycle extends Reactor:
    val a: Echo^ = child(Echo())
    val b: Echo^ = child(Echo())
    connectPhysical(a.out, b.in)
    connect(b.out, a.in)

  /** Two independent pass-through paths: `in1 -> p -> out1`, `in2 -> q -> out2`. */
  final class TwoPaths extends Reactor:
    val in1: Input[Int]^ = input[Int]
    val in2: Input[Int]^ = input[Int]
    val out1: Output[Int]^ = output[Int]
    val out2: Output[Int]^ = output[Int]
    val p: Echo^ = child(Echo())
    val q: Echo^ = child(Echo())
    connect(in1, p.in)
    connect(p.out, out1)
    connect(in2, q.in)
    connect(q.out, out2)

  /** `w -> m.in1`, `m.out1 -> e -> m.in2`: a loop of reactors (m, e, m), not of reactions. */
  final class FalseLoop extends Reactor:
    val w: Writer^ = child(Writer())
    val m: TwoPaths^ = child(TwoPaths())
    val e: Echo^ = child(Echo())
    connect(w.out, m.in1)
    connect(m.out1, e.in)
    connect(e.out, m.in2)

  /** A composite with one path `in -> p -> out`, fed back from outside: a true loop. */
  final class OnePath extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val p: Echo^ = child(Echo())
    connect(in, p.in)
    connect(p.out, out)

  final class TrueLoop extends Reactor:
    val m: OnePath^ = child(OnePath())
    connect(m.out, m.in)

  /** One reaction outside modes, then one in each of two modes. */
  /** With `outsideLast`, the reaction outside modes is declared after the two modal ones. */
  /** Each reaction writes the state `n` (see [[ThreeOnStartup]]). */
  final class TwoModes(outsideLast: Boolean = false) extends Reactor:
    val n: State.Of[Int, this.type]^ = state(0)
    val a: Mode^ = initialMode
    val b: Mode^ = mode
    if !outsideLast then reaction(startup).writes(n)(n.update(_ + 1))
    inMode(a)
    reaction(startup).writes(n)(n.update(_ + 1))
    inMode(b)
    reaction(startup).writes(n)(n.update(_ + 1))
    noMode()
    if outsideLast then reaction(startup).writes(n)(n.update(_ + 1))

  /** Mode `a` reads `inA` and writes `outB`; mode `b` (or `a` too, if `oneMode`) reads `inB` and
    * writes `outA`. Each reaction switches to the other mode; a 1 ms timer triggers both.
    */
  final class Flip(oneMode: Boolean) extends Reactor:
    val inA: Input[Int]^ = input[Int]
    val inB: Input[Int]^ = input[Int]
    val outA: Output[Int]^ = output[Int]
    val outB: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 1.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    val a: Mode^ = initialMode
    val b: Mode^ = mode
    inMode(a)
    reaction(t, inA).effects(outB, b.reset).writes(n) {
      n.update(_ + 1)
      outB.set(n.get)
      b.reset.set()
    }
    if oneMode then inMode(a) else inMode(b)
    reaction(t, inB).effects(outA, a.reset).writes(n) {
      n.update(_ + 1)
      outA.set(n.get)
      a.reset.set()
    }
    noMode()

  /** `m.outA -> m.inA`, `m.outB -> m.inB`: a loop through the two reactions of `m`. */
  final class FlipLoop(oneMode: Boolean) extends Reactor:
    val m: Flip^ = child(Flip(oneMode))
    connect(m.outA, m.inA)
    connect(m.outB, m.inB)

  /** Two echoes in modes `x` and `y` of the parent, connected in a ring outside modes. */
  /** lfc ModeLoop: mode `two` reads `in2` (declared first); mode `one` writes `out` at startup. */
  final class ModalAcrossLoop extends Reactor:
    val in2: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val two: Mode^ = mode
    val one: Mode^ = initialMode
    inMode(two)
    reaction(in2)(())
    inMode(one)
    reaction(startup).effects(out)(out.set(1))
    noMode()

  /** `out` of the modal reactor goes through an echo back to its `in2`, without delay. */
  final class ModeLoop extends Reactor:
    val m: ModalAcrossLoop^ = childNamed("m", ModalAcrossLoop())
    val e: Echo^ = childNamed("e", Echo())
    connect(m.out, e.in)
    connect(e.out, m.in2)

  final class EchoesInModes extends Reactor:
    val x: Mode^ = initialMode
    val y: Mode^ = mode
    inMode(x)
    val a: Echo^ = childNamed("a", Echo())
    inMode(y)
    val b: Echo^ = childNamed("b", Echo())
    noMode()
    connect(a.out, b.in)
    connect(b.out, a.in)

  final class Work(idx: Int) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(in).effects(out)(
      out.set((1 to 1000).foldLeft(in.get + idx)((a, b) => (a * 31 + b) % 1000003))
    )

  /** A bank of `n` workers fed by a 1 ms timer; their outputs are summed. */
  final class Fan(n: Int) extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 1.ms)
    val count: State.Of[Int, this.type]^ = state(0)
    val ws: Bank^ = bank(n)(Work(_))
    val ins: MultiInput[Int]^ = ws.inputs[Work](_.in)
    val outs: MultiOutput[Int]^ = ws.outputs[Work](_.out)
    val sum: Output[Int]^ = output[Int]
    reaction(t).effects(ins).writes(count) {
      count.update(_ + 1)
      var i = 0
      while i < ins.width do
        ins.set(i, count.get)
        i += 1
    }
    reaction(outs).effects(sum)(sum.set(outs.values.flatten.sum))
