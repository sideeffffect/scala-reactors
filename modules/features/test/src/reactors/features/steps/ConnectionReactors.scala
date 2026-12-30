package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors of features/003-connections (capture-checked, safe mode). */
object ConnectionReactors:

  /** `from ~> to`: direct, after `delay`, or physical (with an optional delay). */
  private def link(
      from: PortSet[?]^,
      to: PortSet[?]^,
      delay: Option[Duration],
      physical: Boolean
  ): Connection =
    val c = delay.fold(from ~> to)((from ~> to).after)
    if physical then c.asPhysical else c

  /** Sends `v` at startup. */
  final class Emit(v: Int) extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := v))
    )

  /** Copies its input to `got`, in a reaction named `recv`. */
  final class Recv extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) => (s, got := v.get(in)))
        .named("recv")
    )

  /** `e.out` to `r.in`: direct, after `delay`, or physical (with an optional delay). */
  final class Link(delay: Option[Duration], physical: Boolean) extends Stateless:
    val eR: Emit = Emit(42)
    val e: Child.One[Emit] = Child(eR)
    val rR: Recv = Recv()
    val r: Child.One[Recv] = Child(rR)
    override def children = Vector(e, r)
    override def connections = Vector(link(eR.out, rR.in, delay, physical))

  /** `busy` at startup takes the time [[BusyEmit.cost]] gives it under a virtual clock; then a
    * second reaction records the physical time of sending (since the start) in `sentAt` and sends 42.
    */
  final class BusyEmit extends Stateless:
    val out: Output[Int] = Output[Int]
    val sentAt: Output[Long] = Output[Long]
    override def outputs = Vector(out, sentAt)
    override def reactions = Vector(
      Reaction[S].on(startup)((s, _) => (s, Effects.none)).named("busy"),
      Reaction[S].on(startup).effects(out, sentAt) { (s, v) =>
        (s, (sentAt := v.physicalTime - v.startTime) ++ (out := 42))
      }.named("send")
    )

  object BusyEmit:
    /** `busy` of the sender `main.e` takes `d`. */
    def cost(d: Duration): (String, Tag) => Duration =
      (f, _) => if f == "main.e.busy" then d else Duration.Zero

  /** A busy sender linked to `r.in`: direct, after `delay`, or physical. */
  final class BusyLink(delay: Option[Duration], physical: Boolean) extends Stateless:
    val eR: BusyEmit = BusyEmit()
    val e: Child.One[BusyEmit] = Child(eR)
    val rR: Recv = Recv()
    val r: Child.One[Recv] = Child(rR)
    override def children = Vector(e, r)
    override def connections = Vector(link(eR.out, rR.in, delay, physical))

  /** Sends 42 at `at` (a timer) over a physical connection after `delay`. */
  final class TimedEmit(at: Duration) extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(at)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s, out := 42))
    )

  final class TimedLink(at: Duration, delay: Duration) extends Stateless:
    val eR: TimedEmit = TimedEmit(at)
    val e: Child.One[TimedEmit] = Child(eR)
    val rR: Recv = Recv()
    val r: Child.One[Recv] = Child(rR)
    override def children = Vector(e, r)
    override def connections = Vector(link(eR.out, rR.in, Some(delay), physical = true))

  /** A composite: `in -> d.in` (down), `d.out -> out` (up). LF `Hierarchy.lf`, `SendingInside`. */
  final class Middle extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val dR: Doubler = Doubler()
    val d: Child.One[Doubler] = Child(dR)
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def children = Vector(d)
    override def connections = Vector(in ~> dR.in, dR.out ~> out)

  /** `e.out -> m.in`, `m.out -> r.in`: a value passes down and up through `m`. */
  final class PassThrough extends Stateless:
    val eR: Emit = Emit(21)
    val e: Child.One[Emit] = Child(eR)
    val mR: Middle = Middle()
    val m: Child.One[Middle] = Child(mR)
    val rR: Recv = Recv()
    val r: Child.One[Recv] = Child(rR)
    override def children = Vector(e, m, r)
    override def connections = Vector(eR.out ~> mR.in, mR.out ~> rR.in)

  /** Connects to the input of a grandchild: skips a level of hierarchy. */
  final class ToGrandchild extends Stateless:
    val eR: Emit = Emit(1)
    val e: Child.One[Emit] = Child(eR)
    val mR: Middle = Middle()
    val m: Child.One[Middle] = Child(mR)
    override def children = Vector(e, m)
    override def connections = Vector(eR.out ~> mR.dR.in)

  /** Connects from the output of a grandchild: skips a level of hierarchy. */
  final class FromGrandchild extends Stateless:
    val mR: Middle = Middle()
    val m: Child.One[Middle] = Child(mR)
    val sR: Sink = Sink()
    val s: Child.One[Sink] = Child(sR)
    override def children = Vector(m, s)
    override def connections = Vector(mR.dR.out ~> sR.in)

  /** Two reactions write `out` at one tag (1, then 2); `out -> r.in after 1 ms`. */
  final class TwoWrites extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := 1)),
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := 2))
    )

  final class TwoWritesAfter extends Stateless:
    val wR: TwoWrites = TwoWrites()
    val w: Child.One[TwoWrites] = Child(wR)
    val rR: Recv = Recv()
    val r: Child.One[Recv] = Child(rR)
    override def children = Vector(w, r)
    override def connections = Vector((wR.out ~> rR.in).after(1.ms))

  final class InputAsSource extends Stateless:
    val sR: Sink = Sink()
    val s: Child.One[Sink] = Child(sR)
    val tR: Sink = Sink()
    val t: Child.One[Sink] = Child(tR)
    override def children = Vector(s, t)
    override def connections = Vector(sR.in ~> tR.in)

  final class Backwards extends Stateless:
    val aR: Emit = Emit(1)
    val a: Child.One[Emit] = Child(aR)
    val sR: Sink = Sink()
    val s: Child.One[Sink] = Child(sR)
    override def children = Vector(a, s)
    override def connections = Vector(sR.in ~> aR.out)

  final class OutputAsDestination extends Stateless:
    val aR: Emit = Emit(1)
    val a: Child.One[Emit] = Child(aR)
    val bR: Emit = Emit(2)
    val b: Child.One[Emit] = Child(bR)
    override def children = Vector(a, b)
    override def connections = Vector(aR.out ~> bR.out)

  final class TwoSources extends Stateless:
    val aR: Emit = Emit(1)
    val a: Child.One[Emit] = Child(aR)
    val bR: Emit = Emit(2)
    val b: Child.One[Emit] = Child(bR)
    val sR: Sink = Sink()
    val s: Child.One[Sink] = Child(sR)
    override def children = Vector(a, b, s)
    override def connections = Vector(aR.out ~> sR.in, bR.out ~> sR.in)

  final class WriterAndConnection extends Stateless:
    val aR: Emit = Emit(1)
    val a: Child.One[Emit] = Child(aR)
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def children = Vector(a)
    override def connections = Vector(aR.out ~> out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := 2))
    )

  final class FanOut extends Stateless:
    val eR: Emit = Emit(9)
    val e: Child.One[Emit] = Child(eR)
    val r1R: Recv = Recv()
    val r1: Child.One[Recv] = Child(r1R)
    val r2R: Recv = Recv()
    val r2: Child.One[Recv] = Child(r2R)
    override def children = Vector(e, r1, r2)
    override def connections = Vector(eR.out ~> r1R.in, eR.out ~> r2R.in)

  final class Gather3 extends Stateless:
    val in: MultiPort[Int] = MultiPort.input[Int](3)
    val got: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) =>
        (s, got := v.values(in).map(_.fold("-")(_.toString)).mkString(","))
      )
    )

  final class Broadcast extends Stateless:
    val eR: Emit = Emit(9)
    val e: Child.One[Emit] = Child(eR)
    val gR: Gather3 = Gather3()
    val g: Child.One[Gather3] = Child(gR)
    override def children = Vector(e, g)
    override def connections = Vector((eR.out ~> gR.in).asBroadcast)

  /** Reads its input as a source, every 10 ms. */
  final class Looker extends Stateless:
    val in: Input[Int] = Input[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val got: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(t).uses(in).effects(got)((s, v) =>
        (s, got := v(in).fold("absent")(_.toString))
      )
    )

  final class LateRead extends Stateless:
    val eR: Emit = Emit(9)
    val e: Child.One[Emit] = Child(eR)
    val rR: Looker = Looker()
    val r: Child.One[Looker] = Child(rR)
    override def children = Vector(e, r)
    override def connections = Vector(eR.out ~> rR.in)
