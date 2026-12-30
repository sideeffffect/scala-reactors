package reactors

import language.experimental.captureChecking
import language.experimental.safe

/** Reactors that use every option of the typed builder (capture-checked, safe mode). */
object BuilderPrograms:
  type Counts[S] = Rec {
    val hits: Int; def withHits(v: Int): S
    val misses: Int; def withMisses(v: Int): S
  }

  /** The part of [[Counts]] that the counting reaction reads and writes. */
  type HitsOnly[S] = Rec { val hits: Int; def withHits(v: Int): S }

  final class Everything extends Reactor:
    type S <: Counts[S]
    def initial: S = Rec.of[S](hits = 0, misses = 0)
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val late: Output[Int] = Output[Int]
    val a: Action[Int] = LogicalAction[Int](1.ms)
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val on: Mode[S] = Mode[S](initial = true)
    val wd: Watchdog = Watchdog(5.ms).handler[S].effects(a)((s, _) => (s, a.scheduled(-1)))
    override def inputs = Vector(in)
    override def outputs = Vector(out, late)
    override def actions = Vector(a)
    override def timers = Vector(t)
    override def modes = Vector(on)
    override def watchdogs = Vector(wd)
    override def reactions = Vector(
      Reaction[S]
        .on(in)
        .effects(out, a)
        .state[HitsOnly[S]]
        .named("count")
        .inMode(on)
        .deadline(2.ms)((s, _) => (s.withMisses(s.misses + 1), Effects.none))
        .tardy((s, _) => (s, Effects.none)) { (s, v) =>
          (s.withHits(s.hits + 1), (out := v.get(in)) ++ a.scheduled(v.get(in)))
        },
      Reaction[S]
        .on(a)
        .uses(in)
        .effects(late)
        .deadlineHint(1.ms)((s, v) => (s, Effects.when(v(in).isEmpty)(late := v.get(a)))),
      Reaction[S].on(t).effects(wd).deadlineFault(1.sec)((s, _) => (s, wd.started()))
    )
