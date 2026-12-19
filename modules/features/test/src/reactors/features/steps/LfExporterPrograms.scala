package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

/** Scala programs that the scenarios of 024 export. The class names appear in the LF. */
object LfExporterPrograms:
  final class Src extends Reactor:
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(out)(out.set(1))

  final class Dst extends Reactor:
    val in: Input[Int]^ = input[Int]
    val seen: Output[Int]^ = output[Int]
    reaction(in).effects(seen)(seen.set(in.get)).tardy(seen.set(-1))

  final class Fed extends Federation(Coordination.Centralized, Host("10.0.0.1", 15100)):
    val s: Federate[Src] = federate[Src](Src(), at = Host("10.0.0.2", 15101), maxwait = Some(10.ms))
    val d: Federate[Dst] = federate[Dst](Dst())
    link(s.out(_.out), d.in(_.in), Some(5.ms), absentAfter = 2.ms)

  final class One extends Reactor:
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(out)(out.set(1))

  final class OneFed extends Federation():
    val a: Federate[One] = federate[One](One())

  final class FailingFed extends Federation():
    val a: Federate[One] = federate[One](One(), onUnhandledFault = OnUnhandledFault.FailFederate)
    val b: Federate[Dst] = federate[Dst](Dst())
    link(a.out(_.out), b.in(_.in))

  final class Hello extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    reaction(t).writes(n).effects(out) {
      n.update(_ + 1)
      out.set(n.get)
    }

  final class Top extends Reactor:
    val h: Hello^ = child(Hello())

  final class Dog extends Reactor:
    val a: LogicalAction[Unit]^ = logicalAction[Unit]()
    val n: State.Of[Int, this.type]^ = state(0)
    val w: Watchdog^ = watchdog(5.ms).effects(a).writes(n)(n.update(_ + 1))
    reaction(startup).effects(w)(w.start())
    reaction(w)(())
    reaction(a)(())

  final class Leaf extends Reactor:
    val o: Output[Int]^ = output[Int]

  final class EnclaveTop extends Reactor:
    val s: Leaf^ = enclave(Leaf())

  final class Pulse extends Reactor:
    val t: Timer^ = timer()
    reaction(t)(())

  final class MaxwaitTop extends Reactor:
    val a: Pulse^ = enclave(Pulse(), 20.ms)

  final class FaultR extends Reactor:
    val t: Timer^ = timer()
    reaction(t)(()).deadlineFault(3.ms)

  final class FaultTop extends Reactor:
    val r: FaultR^ = child(FaultR())
    val sup: Supervisor^ = supervise(Strategy(), r)

  final class DeadlineR extends Reactor:
    val t: Timer^ = timer()
    reaction(t)(()).deadline(3.ms)(())

  final class DeadlineTop extends Reactor:
    val r: DeadlineR^ = child(DeadlineR())

  final class PhysicalTop extends Reactor:
    val t: Timer^ = timer()
    reaction(t)(())
    reaction(t).withPhysicalTime(sleep(1.ms))

