package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

object EnclaveStepsPrograms:

  final class ESrc(period: Duration) extends Reactor:
    val t: Timer^ = timer(Duration.Zero, period)
    val n: State.Of[Int, this.type]^ = state(0)
    val out: Output[Int]^ = output[Int]
    reaction(t).writes(n).effects(out) {
      n.update(_ + 1)
      out.set(n.get)
    }

  final class ESnk extends Reactor:
    val in: Input[Int]^ = input[Int]
    val seen: Output[Int]^ = output[Int]
    reaction(in).effects(seen)(seen.set(in.get))

  /** A 100 ms source and a sink; each may be an enclave. */
  final class Pair(srcEnclave: Boolean, snkEnclave: Boolean, after: Option[Duration])
      extends Reactor:
    val s: ESrc^ = if srcEnclave then enclave(ESrc(100.ms)) else child(ESrc(100.ms))
    val k: ESnk^ = if snkEnclave then enclave(ESnk()) else child(ESnk())
    after match
      case None    => connect(s.out, k.in)
      case Some(d) => connect(s.out, k.in, d)

  final class Stopper(at: Duration) extends Reactor:
    val t: Timer^ = timer(at)
    val stopped: Output[Long]^ = output[Long]
    reaction(t)(requestStop())
    reaction(shutdown).effects(stopped)(stopped.set(tag.microstep))

  /** Counts 1 ms timer ticks; reports the count at shutdown. */
  final class Runner extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 1.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    val ticks: Output[Int]^ = output[Int]
    reaction(t).writes(n)(n.update(_ + 1))
    reaction(shutdown).reads(n).effects(ticks)(ticks.set(n.get))

  /** A stopper at 50 ms and a free-running 1 ms runner; both enclaves or both children. */
  final class StopAndRun(enclaves: Boolean) extends Reactor:
    val s: Stopper^ = if enclaves then enclave(Stopper(50.ms)) else child(Stopper(50.ms))
    val f: Runner^ = if enclaves then enclave(Runner()) else child(Runner())

  final class TwoStoppers extends Reactor:
    val s1: Stopper^ = enclave(Stopper(500.ms))
    val s2: Stopper^ = enclave(Stopper(50.ms))

  final class Ping extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(out)(out.set(0))
    reaction(in).effects(out)(if in.get < 3 then out.set(in.get + 1))

  /** Two ping enclaves in a cycle with 10 ms delays, and an unconnected sink enclave. */
  final class Cycle(withSink: Boolean) extends Reactor:
    val a: Ping^ = enclave(Ping())
    if withSink then
      val _ = enclaveNamed("b", ESnk())
    val c: Ping^ = enclave(Ping())
    connect(a.out, c.in, 10.ms)
    connect(c.out, a.in, 10.ms)

  final class Src5 extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 5.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    val out: Output[Int]^ = output[Int]
    reaction(t).writes(n).effects(out) {
      n.update(_ + 1)
      out.set(n.get)
    }

  /** A 5 ms source and a sink enclave, and the ping cycle: coordination races. */
  final class Busy extends Reactor:
    val s: Src5^ = enclave(Src5())
    val k: ESnk^ = enclave(ESnk())
    val a: Ping^ = enclave(Ping())
    val c: Ping^ = enclave(Ping())
    connect(a.out, c.in, 10.ms)
    connect(c.out, a.in, 10.ms)
    connect(s.out, k.in)

  final class Echo extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(in).effects(out)(out.set(in.get))

  final class ZeroCycle extends Reactor:
    val a: Echo^ = enclave(Echo())
    val b: Echo^ = enclave(Echo())
    connect(a.out, b.in)
    connect(b.out, a.in)

  final class Trespass extends Reactor:
    val k: ESnk^ = enclave(ESnk())
    reaction(startup).effects(k.in)(k.in.set(1))

  final class Src100 extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 100.ms)
    val out: Output[Int]^ = output[Int]
    reaction(t).effects(out)(out.set(1))

  final class Quiet extends Reactor:
    val in: Input[Int]^ = input[Int]
    reaction(in)(())

  final class Waiting extends Reactor:
    val s: Src100^ = enclave(Src100())
    val k: Quiet^ = enclave(Quiet())
    connect(s.out, k.in)
