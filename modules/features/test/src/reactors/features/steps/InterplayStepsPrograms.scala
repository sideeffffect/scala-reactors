package reactors.features.steps

import language.experimental.captureChecking

import java.util.concurrent.{CountDownLatch, TimeUnit}

import reactors.FedPrograms
import reactors.cap.*

object InterplayStepsPrograms:

  /** Sends one value at 50 ms, after the sink opened `gate`; opens `posted` at (50 ms, 1), when the
    * value has been sent (remote outputs leave at the end of the tag).
    */
  final class GatedOnce(gate: CountDownLatch, posted: CountDownLatch) extends Reactor:
    val t: Timer^ = timer(50.ms)
    val sent: LogicalAction[Unit]^ = logicalAction[Unit]()
    val out: Output[Int]^ = output[Int]
    val gated: Output[Boolean]^ = output[Boolean]
    reaction(t).effects(out, gated, sent) {
      gated.set(gate.await(5, TimeUnit.SECONDS))
      out.set(5)
      sent.schedule(())
    }
    reaction(sent)(posted.countDown())

  /** `GuardedSink` that opens `gate` at its 60 ms tick, when it has left 50 ms (maxwait 0 lets it
    * run its ticks without the link), and at 100 ms waits for `posted` (`waited` tells whether it
    * opened).
    */
  final class GatedGuardedSink(gate: CountDownLatch, posted: CountDownLatch) extends Reactor:
    val in: Input[Int]^ = input[Int]
    val s: FedPrograms.FedSink^ = child(FedPrograms.FedSink(10.ms))
    val sup: Supervisor^ = supervise(Strategy.oneForOne.otherwise(Directive.Resume), s)
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    val tick: Timer^ = timer(Duration.Zero, 10.ms)
    val waited: Output[Boolean]^ = output[Boolean]
    connect(in, s.in)
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))
    reaction(tick).effects(waited) {
      if elapsed == 60.ms then gate.countDown()
      if elapsed == 100.ms then waited.set(posted.await(5, TimeUnit.SECONDS))
    }

  /** The guarded pipeline with one value, for 50 ms, that the sender holds until the sink has left
    * 50 ms: the value is tardy however loaded the machine is.
    */
  final class GatedGuardedPipeline extends Federation(Coordination.Decentralized):
    private val gate = CountDownLatch(1)
    private val posted = CountDownLatch(1)
    val src: Federate[GatedOnce] = federate[GatedOnce](GatedOnce(gate, posted))
    val sink: Federate[GatedGuardedSink] = federate[GatedGuardedSink](GatedGuardedSink(gate, posted), maxwait = Some(Duration.Zero))
    link(src.out(_.out), sink.in(_.in))
