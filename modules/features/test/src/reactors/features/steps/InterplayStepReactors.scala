package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors of features/019-feature-interplay (capture-checked, safe mode). */
object InterplayStepReactors:

  /** Sends one value at 50 ms from the reaction `send`, whose body takes
    * `InterplaySteps.slowOnceCost`. `sent` is the physical time (ns since the start) at which the
    * value leaves: the end of the body.
    */
  final class SlowOnce extends Stateless:
    val t: Timer = Timer(50.ms)
    val out: Output[Int] = Output[Int]
    val sent: Output[Long] = Output[Long]
    override def timers = Vector(t)
    override def outputs = Vector(out, sent)
    override def reactions = Vector(
      Reaction[S]
        .on(t)
        .effects(out, sent) { (s, v) =>
          (s, (sent := v.physicalNow - v.startTime) ++ (out := 5))
        }
        .named("send")
    )

  /** `GuardedSink` that records the physical time (ns since the start) at which it begins its 60 ms
    * tick on `began` (maxwait 0 lets it run its ticks without the link).
    */
  final class MarkedGuardedSink extends Stateless:
    val in: Input[Int] = Input[Int]
    val sink: FedReactors.FedSink = FedReactors.FedSink(10.ms)
    val s: Child.One[FedReactors.FedSink] = Child.named("s", sink)
    val sup: Supervisor = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), s)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    val tick: Timer = Timer(Duration.Zero, 10.ms)
    val began: Output[Long] = Output[Long]
    override def inputs = Vector(in)
    override def outputs = Vector(log, began)
    override def timers = Vector(tick)
    override def children = Vector(s)
    override def supervisors = Vector(sup)
    override def connections = Vector(in ~> sink.in)
    override def reactions = Vector(
      Reaction[S].on(sup.faults).effects(log)((st, v) => (st, log := v.get(sup.faults))),
      Reaction[S].on(tick).effects(began) { (st, v) =>
        (st, Effects.when(v.elapsed == 60.ms)(began := v.physicalTime - v.startTime))
      }
    )

  /** The guarded pipeline with one value, for 50 ms, whose sender body takes
    * `InterplaySteps.SlowCost`: the value leaves 400 ms after its tag, so it is tardy unless the
    * sink lags its clock by 340 ms.
    */
  final class SlowGuardedPipeline extends Federation(Coordination.Decentralized):
    val source: SlowOnce = SlowOnce()
    val marked: MarkedGuardedSink = MarkedGuardedSink()
    val src: Federate[SlowOnce] = Federate(source)
    val sink: Federate[MarkedGuardedSink] = Federate(marked, maxwait = Some(Duration.Zero))
    override def children = Vector(src, sink)
    override def connections = Vector(Federation.link(src.port(source.out), sink.port(marked.in)))
