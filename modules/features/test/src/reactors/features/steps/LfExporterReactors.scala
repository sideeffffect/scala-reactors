package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Scala programs that the scenarios of 024 export (capture-checked, safe mode). The class names
  * appear in the LF.
  */
object LfExporterReactors:
  final class Src extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions =
      Vector(Reaction[S].on(startup).effects(out)((s, _) => (s, out := 1)))

  final class Dst extends Stateless:
    val in: Input[Int] = Input[Int]
    val seen: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S]
        .on(in)
        .effects(seen)
        .tardy((s, _) => (s, seen := -1))((s, v) => (s, seen := v.get(in)))
    )

  final class Fed extends Federation(Coordination.Centralized, Host("10.0.0.1", 15100)):
    val src: Src = Src()
    val dst: Dst = Dst()
    val s: Federate[Src] = Federate(src, at = Host("10.0.0.2", 15101), maxwait = Some(10.ms))
    val d: Federate[Dst] = Federate(dst)
    override def children = Vector(s, d)
    override def connections =
      Vector(Federation.link(s.port(src.out), d.port(dst.in), Some(5.ms), absentAfter = 2.ms))

  final class One extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions =
      Vector(Reaction[S].on(startup).effects(out)((s, _) => (s, out := 1)))

  final class OneFed extends Federation():
    val a: Federate[One] = Federate(One())
    override def children = Vector(a)

  final class FailingFed extends Federation():
    val one: One = One()
    val dst: Dst = Dst()
    val a: Federate[One] = Federate(one, onUnhandledFault = OnUnhandledFault.FailFederate)
    val b: Federate[Dst] = Federate(dst)
    override def children = Vector(a, b)
    override def connections = Vector(Federation.link(a.port(one.out), b.port(dst.in)))

  /** LF `state n: Int = 0`, for the export (a Scala definition has no LF state of its own). */
  private val counterState: LfExtra = LfExtra.State(None, "n", "Int", "0", false)

  final class Hello extends Reactor:
    type S <: Rec { val n: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](n = 0)
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def lfExtras = Vector(counterState)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s.withN(s.n + 1), out := s.n + 1))
    )

  final class Top extends Stateless:
    val h: Child.One[Hello] = Child(Hello())
    override def children = Vector(h)

  final class Dog extends Reactor:
    type S <: Rec { val n: Int; def withN(v: Int): S }
    def initial: S = Rec.of[S](n = 0)
    val a: Action[Unit] = LogicalAction[Unit]()
    val w: Watchdog =
      Watchdog(5.ms).handler[S].effects(a)((s, _) => (s.withN(s.n + 1), Effects.none))
    override def actions = Vector(a)
    override def watchdogs = Vector(w)
    override def lfExtras = Vector(counterState)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(w)((s, _) => (s, w.started())),
      Reaction[S].on(w)((s, _) => (s, Effects.none)),
      Reaction[S].on(a)((s, _) => (s, Effects.none))
    )

  final class Leaf extends Stateless:
    val o: Output[Int] = Output[Int]
    override def outputs = Vector(o)

  final class EnclaveTop extends Stateless:
    val s: Child.One[Leaf] = Child(Leaf(), enclave = true)
    override def children = Vector(s)

  final class Pulse extends Stateless:
    val t: Timer = Timer()
    override def timers = Vector(t)
    override def reactions = Vector(Reaction[S].on(t)((s, _) => (s, Effects.none)))

  final class MaxwaitTop extends Stateless:
    val a: Child.One[Pulse] = Child(Pulse(), enclave = true, maxwait = Some(20.ms))
    override def children = Vector(a)

  final class FaultR extends Stateless:
    val t: Timer = Timer()
    override def timers = Vector(t)
    override def reactions =
      Vector(Reaction[S].on(t).deadlineFault(3.ms)((s, _) => (s, Effects.none)))

  final class FaultTop extends Stateless:
    val r: Child.One[FaultR] = Child(FaultR())
    val sup: Supervisor = Supervisor(r)
    override def children = Vector(r)
    override def supervisors = Vector(sup)

  final class DeadlineR extends Stateless:
    val t: Timer = Timer()
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S]
        .on(t)
        .deadline(3.ms)((s, _) => (s, Effects.none))((s, _) => (s, Effects.none))
    )

  final class DeadlineTop extends Stateless:
    val r: Child.One[DeadlineR] = Child(DeadlineR())
    override def children = Vector(r)
