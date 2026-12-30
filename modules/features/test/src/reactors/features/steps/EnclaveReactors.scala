package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors of features/015-enclaves (capture-checked, safe mode). */
object EnclaveReactors:

  type NShape[S] = Rec { val n: Int; def withN(v: Int): S }

  final class ESrc(period: Duration) extends Reactor:
    type S <: NShape[S]
    def initial: S = Rec.of[S](n = 0)
    val t: Timer = Timer(Duration.Zero, period)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s.withN(s.n + 1), out := s.n + 1))
    )

  final class ESnk extends Stateless:
    val in: Input[Int] = Input[Int]
    val seen: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S].on(in).effects(seen)((s, v) => (s, seen := v.get(in)))
    )

  /** A 100 ms source and a sink; each may be an enclave. */
  final class Pair(srcEnclave: Boolean, snkEnclave: Boolean, after: Option[Duration])
      extends Stateless:
    val sR: ESrc = ESrc(100.ms)
    val s: Child.One[ESrc] = Child(sR, enclave = srcEnclave)
    val kR: ESnk = ESnk()
    val k: Child.One[ESnk] = Child(kR, enclave = snkEnclave)
    override def children = Vector(s, k)
    override def connections =
      val c = sR.out ~> kR.in
      Vector(after.fold(c)(c.after))

  final class Stopper(at: Duration) extends Stateless:
    val t: Timer = Timer(at)
    val stopped: Output[Long] = Output[Long]
    override def timers = Vector(t)
    override def outputs = Vector(stopped)
    override def reactions = Vector(
      Reaction[S].on(t)((s, _) => (s, Effects.stop)),
      Reaction[S].on(shutdown).effects(stopped)((s, v) => (s, stopped := v.tag.microstep))
    )

  /** Counts 1 ms timer ticks; reports the count at shutdown. */
  final class Runner extends Reactor:
    type S <: NShape[S]
    def initial: S = Rec.of[S](n = 0)
    val t: Timer = Timer(Duration.Zero, 1.ms)
    val ticks: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(ticks)
    override def reactions = Vector(
      Reaction[S].on(t)((s, _) => (s.withN(s.n + 1), Effects.none)),
      Reaction[S].on(shutdown).effects(ticks)((s, _) => (s, ticks := s.n))
    )

  /** A stopper at 50 ms and a free-running 1 ms runner; both enclaves or both children. */
  final class StopAndRun(enclaves: Boolean) extends Stateless:
    val sR: Stopper = Stopper(50.ms)
    val s: Child.One[Stopper] = Child(sR, enclave = enclaves)
    val f: Child.One[Runner] = Child(Runner(), enclave = enclaves)
    override def children = Vector(s, f)

  final class TwoStoppers extends Stateless:
    val s1: Child.One[Stopper] = Child(Stopper(500.ms), enclave = true)
    val s2: Child.One[Stopper] = Child(Stopper(50.ms), enclave = true)
    override def children = Vector(s1, s2)

  final class Ping extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := 0)),
      Reaction[S].on(in).effects(out) { (s, v) =>
        val x = v.get(in)
        (s, Effects.when(x < 3)(out := x + 1))
      }
    )

  /** Two ping enclaves in a cycle with 10 ms delays, and an unconnected sink enclave. */
  final class Cycle(withSink: Boolean) extends Stateless:
    val aR: Ping = Ping()
    val a: Child.One[Ping] = Child(aR, enclave = true)
    val b: Child.One[ESnk] = Child(ESnk(), enclave = true)
    val cR: Ping = Ping()
    val c: Child.One[Ping] = Child(cR, enclave = true)
    override def children = if withSink then Vector(a, b, c) else Vector(a, c)
    override def connections =
      Vector((aR.out ~> cR.in).after(10.ms), (cR.out ~> aR.in).after(10.ms))

  final class Src5 extends Reactor:
    type S <: NShape[S]
    def initial: S = Rec.of[S](n = 0)
    val t: Timer = Timer(Duration.Zero, 5.ms)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s.withN(s.n + 1), out := s.n + 1))
    )

  /** A 5 ms source and a sink enclave, and the ping cycle: coordination races. */
  final class Busy extends Stateless:
    val sR: Src5 = Src5()
    val s: Child.One[Src5] = Child(sR, enclave = true)
    val kR: ESnk = ESnk()
    val k: Child.One[ESnk] = Child(kR, enclave = true)
    val aR: Ping = Ping()
    val a: Child.One[Ping] = Child(aR, enclave = true)
    val cR: Ping = Ping()
    val c: Child.One[Ping] = Child(cR, enclave = true)
    override def children = Vector(s, k, a, c)
    override def connections = Vector(
      (aR.out ~> cR.in).after(10.ms),
      (cR.out ~> aR.in).after(10.ms),
      sR.out ~> kR.in
    )

  final class Echo extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in)))
    )

  final class ZeroCycle extends Stateless:
    val aR: Echo = Echo()
    val a: Child.One[Echo] = Child(aR, enclave = true)
    val bR: Echo = Echo()
    val b: Child.One[Echo] = Child(bR, enclave = true)
    override def children = Vector(a, b)
    override def connections = Vector(aR.out ~> bR.in, bR.out ~> aR.in)

  final class Trespass extends Stateless:
    val kR: ESnk = ESnk()
    val k: Child.One[ESnk] = Child(kR, enclave = true)
    override def children = Vector(k)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(kR.in)((s, _) => (s, kR.in := 1))
    )

  final class Src100 extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s, out := 1))
    )

  final class Quiet extends Stateless:
    val in: Input[Int] = Input[Int]
    override def inputs = Vector(in)
    override def reactions = Vector(Reaction[S].on(in)((s, _) => (s, Effects.none)))

  final class Waiting extends Stateless:
    val sR: Src100 = Src100()
    val s: Child.One[Src100] = Child(sR, enclave = true)
    val kR: Quiet = Quiet()
    val k: Child.One[Quiet] = Child(kR, enclave = true)
    override def children = Vector(s, k)
    override def connections = Vector(sR.out ~> kR.in)
