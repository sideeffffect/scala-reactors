package reactors.features.steps

import language.experimental.captureChecking

import java.util.concurrent.{CountDownLatch, TimeUnit}

import reactors.SupervisionPrograms
import reactors.SupervisionPrograms.*
import reactors.cap.*
import reactors.features.steps.SupervisionSteps.WorkerFailure

object SupervisionStepsPrograms:

  /** A counting worker without a supervisor. */
  final class Lone(failAt: Set[Duration]) extends Reactor:
    val a: SupervisionPrograms.Worker^ = child(SupervisionPrograms.Worker(failAt))

  /** As [[SupervisionPrograms.Worker]], but its reaction declares the checked [[WorkerFailure]]
    * (`throws`) and throws it at `failAt`.
    */
  final class CheckedWorker(failAt: Set[Duration]) extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    val out: Output[Int]^ = output[Int]
    reaction(t).writes(n).effects(out).throws[WorkerFailure] {
      n.update(_ + 1)
      if failAt(elapsed) && tag.microstep == 0 then throw WorkerFailure()
      out.set(n.get)
    }

  /** A [[CheckedWorker]] without a supervisor: the assembly rejects it. */
  final class CheckedLone extends Reactor:
    val a: CheckedWorker^ = child(CheckedWorker(Set.empty))

  /** A [[CheckedWorker]] under a supervisor; `log` outputs the faults. */
  final class CheckedTeam(failAt: Set[Duration]) extends Reactor:
    val a: CheckedWorker^ = child(CheckedWorker(failAt))
    val sup: Supervisor^ = supervise(Strategy.oneForOne, a)
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  /** Primary and backup as in `Controller`, with or without a supervisor that watches the primary's
    * watchdog. The primary hangs at 30 ms; its watchdog expires at 45 ms. On the expiry the
    * supervisor switches to the backup, or with `switch = false` resumes the primary.
    */
  final class WatchdogHost(supervised: Boolean, watched: Boolean, switch: Boolean = true)
      extends Reactor:
    val p: Primary^ = child(Primary(30.ms, 25.ms, recordLag = false))
    val b: Backup^ = child(Backup())
    val normal: Mode^ = initialMode
    val degraded: Mode^ = mode
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    if supervised then
      val directive = if switch then Directive.Switch(degraded.reset) else Directive.Resume
      val base = Strategy.oneForOne.on(FaultKind.WatchdogExpired, directive)
      val sup = superviseNamed("sup", Vector(p), if watched then base.watch(p.wd) else base)
      reaction(sup.faults).effects(log)(log.set(sup.faults.get))
      ()
    val out: Output[Int]^ = output[Int]
    inMode(normal)
    reaction(p.out).effects(out)(out.set(p.out.get))
    inMode(degraded)
    reaction(b.out).effects(out)(out.set(b.out.get))
    noMode()

  /** A receiver with a plain 10 ms deadline: on a miss its handler outputs -1. */
  final class PlainReceiver extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(in).effects(out)(out.set(in.get)).deadline(10.ms)(out.set(-1))

  /** `DeadlineHost` with a plain deadline; the receiver is supervised (resume). */
  final class PlainDeadlineHost(block: Long) extends Reactor:
    val s: Slow^ = child(Slow(block))
    val r: PlainReceiver^ = child(PlainReceiver())
    connect(s.out, r.in)
    val sup: Supervisor^ = supervise(Strategy.oneForOne.otherwise(Directive.Resume), r)
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  /** `TardyReceiver` without a supervisor. */
  final class BareReceiver extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer(Duration.Zero, 50.ms)
    val k: TardySink^ = child(TardySink())
    connect(in, k.in)
    reaction(t)(())

  /** `TardyHost` whose receiver has no supervisor. */
  final class BareTardyHost(block: Long, maxwait: Duration) extends Reactor:
    val s: Slow^ = enclaveNamed("s", Slow(block))
    val r: BareReceiver^ = enclaveNamed("r", BareReceiver(), Some(maxwait))
    connect(s.out, r.in)

  /** Sends one message, at 50 ms: it first waits for `gate` (at most 5 s) and writes whether the
    * gate opened on `gated`. At (50 ms, 1), after the end of 50 ms put the message in the
    * receiver's queue, it opens `posted`.
    */
  final class GatedSender(gate: CountDownLatch, posted: CountDownLatch) extends Reactor:
    val t: Timer^ = timer(50.ms)
    val after: LogicalAction[Unit]^ = logicalAction[Unit]()
    val out: Output[Int]^ = output[Int]
    val gated: Output[Boolean]^ = output[Boolean]
    reaction(t).effects(out, gated, after) {
      gated.set(gate.await(5, TimeUnit.SECONDS))
      out.set(1)
      after.schedule(())
    }
    reaction(after)(posted.countDown())

  /** `TardyReceiver` that opens `gate` when it has begun 50 ms, and at 100 ms waits for `posted`
    * (at most 5 s; `waited` tells whether it opened). So the late message is in its queue before it
    * leaves 100 ms.
    */
  final class GatedReceiver(gate: CountDownLatch, posted: CountDownLatch) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer(Duration.Zero, 50.ms)
    val k: TardySink^ = child(TardySink())
    connect(in, k.in)
    val sup: Supervisor^ = supervise(Strategy.oneForOne.otherwise(Directive.Resume), k)
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    val waited: Output[Boolean]^ = output[Boolean]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))
    reaction(t).effects(waited) {
      if elapsed == 50.ms then gate.countDown()
      if elapsed == 100.ms then waited.set(posted.await(5, TimeUnit.SECONDS))
    }

  /** `TardyReceiver` that opens `ended` in its shutdown reaction, at its last tag. */
  final class ShutdownGatedReceiver(ended: CountDownLatch) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer(Duration.Zero, 50.ms)
    val k: TardySink^ = child(TardySink())
    connect(in, k.in)
    val sup: Supervisor^ = supervise(Strategy.oneForOne.otherwise(Directive.Resume), k)
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))
    reaction(t)(())
    reaction(shutdown)(ended.countDown())

  /** The sender enclave holds its only message (50 ms) until the receiver enclave has shut down:
    * the message comes after the receiver's last tag whatever the load of the machine.
    */
  final class ShutdownGatedHost(maxwait: Duration) extends Reactor:
    private val ended = CountDownLatch(1)
    val s: GatedSender^ = enclaveNamed("s", GatedSender(ended, CountDownLatch(1)))
    val r: ShutdownGatedReceiver^ = enclaveNamed("r", ShutdownGatedReceiver(ended), Some(maxwait))
    connect(s.out, r.in)

  /** The sender enclave holds its only message (50 ms) until the receiver enclave has begun 50 ms
    * (which `maxwait` allows): the message is late whatever the load of the machine. The receiver
    * does not leave 100 ms before the message is in its queue: it is delivered by then, not after
    * the last tag. No other message exists that load could make late.
    */
  final class GatedTardyHost(maxwait: Duration) extends Reactor:
    private val gate = CountDownLatch(1)
    private val posted = CountDownLatch(1)
    val s: GatedSender^ = enclaveNamed("s", GatedSender(gate, posted))
    val r: GatedReceiver^ = enclaveNamed("r", GatedReceiver(gate, posted), Some(maxwait))
    connect(s.out, r.in)

  /** Supervises `a` twice and a grandchild. */
  final class Bad extends Reactor:
    val a: SupervisionPrograms.Worker^ = child(SupervisionPrograms.Worker(Set.empty))
    val x: Team^ = child(Team(Strategy.oneForOne, Set.empty, Set.empty))
    val s1: Supervisor^ = supervise(Strategy(), a)
    val s2: Supervisor^ = supervise(Strategy(), a, x.a)
