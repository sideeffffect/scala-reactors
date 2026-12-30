package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors ported from the LF enclave tests for features/015 (capture-checked, safe mode). */
object EnclaveUpstreamReactors:

  /** `busy` takes 100 ms, its virtual cost in [[costs]] (LF: a busy reaction, `lf_sleep`). */
  final class PhysSrc extends Stateless:
    val t: Timer = Timer(Duration.Zero)
    val out: Output[Long] = Output[Long]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S]
        .on(t)
        .effects(out)((s, v) => (s, out := v.elapsed.toNanos))
        .named("busy")
    )

  /** `checked`: whether the 1 ms timer ran before the input came (LF: else "stalled"). */
  final class PhysSink extends Reactor:
    type S <: Rec { val check: Boolean; def withCheck(v: Boolean): S }
    def initial: S = Rec.of[S](check = false)
    val in: Input[Long] = Input[Long]
    val t: Timer = Timer(1.ms)
    val checked: Output[Boolean] = Output[Boolean]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(checked)
    override def reactions = Vector(
      Reaction[S].on(t)((s, _) => (s.withCheck(true), Effects.none)),
      Reaction[S].on(in).effects(checked)((s, _) => (s, checked := s.check))
    )

  final class PhysicalEnclavedConnection extends Stateless:
    val srcR: PhysSrc = PhysSrc()
    val src: Child.One[PhysSrc] = Child(srcR, enclave = true)
    val sinkR: PhysSink = PhysSink()
    val sink: Child.One[PhysSink] = Child(sinkR)
    override def children = Vector(src, sink)
    override def connections = Vector((srcR.out ~> sinkR.in).asPhysical)

  /** `busy` takes 500 ms, its virtual cost in [[costs]] (LF: a blocking reaction, `lf_sleep`). */
  final class BlockingReactor extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 500.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s, out := 42)).named("busy")
    )

  final class Print extends Stateless:
    val in: Input[Int] = Input[Int]
    val got: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) => (s, got := v.get(in)))
    )

  /** `tick`: true when the tick of the main enclave runs within its 300 ms deadline. */
  final class EnclaveBlockingReaction extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    val blockingR: BlockingReactor = BlockingReactor()
    val blocking: Child.One[BlockingReactor] = Child(blockingR, enclave = true)
    val printR: Print = Print()
    val print: Child.One[Print] = Child(printR)
    val tick: Output[Boolean] = Output[Boolean]
    override def timers = Vector(t)
    override def outputs = Vector(tick)
    override def children = Vector(blocking, print)
    override def connections = Vector((blockingR.out ~> printR.in).asPhysical)
    override def reactions = Vector(
      Reaction[S].on(t).effects(tick).deadline(300.ms)((s, _) => (s, tick := false)) { (s, _) =>
        (s, tick := true)
      }
    )

  /** With `stopAtA`, the reaction to `a` requests stop (a variant, not in LF). */
  final class Starving(id: Int, stopAtA: Boolean = false) extends Reactor:
    type S <: Rec { val cnt: Int; def withCnt(v: Int): S }
    def initial: S = Rec.of[S](cnt = 0)
    val a: Action[Int] = LogicalAction[Int](1.sec)
    val started: Output[Int] = Output[Int]
    val triggered: Output[Int] = Output[Int]
    val stopped: Output[Int] = Output[Int]
    override def actions = Vector(a)
    override def outputs = Vector(started, triggered, stopped)
    override def reactions = Vector(
      Reaction[S]
        .on(startup)
        .effects(started, a)((s, _) =>
          (s, (started := id) ++ Effects.when(id == 0)(a.scheduled(0)))
        ),
      Reaction[S].on(a).effects(triggered) { (s, _) =>
        val c = s.cnt + 1
        (s.withCnt(c), (triggered := c) ++ Effects.when(stopAtA)(Effects.stop))
      },
      // LF: `cnt == 0` at shutdown of enclave 0 is "Enclave shutdown prematurely".
      Reaction[S].on(shutdown).effects(stopped)((s, _) => (s, stopped := s.cnt))
    )

  /** Two enclaves; with `scheduleInFirst` the first one schedules an event at 1 s. Variants: the
    * first one requests stop at 1 s (`stopAtA`); no enclaves (`enclaves = false`).
    */
  final class ShutdownStarvation(
      scheduleInFirst: Boolean,
      stopAtA: Boolean = false,
      enclaves: Boolean = true
  ) extends Stateless:
    val e1: Child.One[Starving] =
      Child(Starving(if scheduleInFirst then 0 else -1, stopAtA), enclave = enclaves)
    val e2: Child.One[Starving] = Child(Starving(1), enclave = enclaves)
    override def children = Vector(e1, e2)

  final class EnclaveSource extends Stateless:
    val t: Timer = Timer(Duration.Zero, 100.ms)
    val out: Output[Long] = Output[Long]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, v) => (s, out := v.elapsed.toNanos / 1000000))
    )

  /** `got`: the input (ms); `ordered`: LF's checks `inCnt == tCnt` and `inCnt == tCnt + 1`;
    * `counts`: "inCnt tCnt" at shutdown.
    */
  final class EnclaveSink extends Reactor:
    type S <: Rec {
      val inCnt: Int; def withInCnt(v: Int): S; val tCnt: Int; def withTCnt(v: Int): S
    }
    def initial: S = Rec.of[S](inCnt = 0, tCnt = 0)
    val in: Input[Long] = Input[Long]
    val t: Timer = Timer(75.ms, 100.ms)
    val got: Output[Long] = Output[Long]
    val ordered: Output[Boolean] = Output[Boolean]
    val counts: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(got, ordered, counts)
    override def reactions = Vector(
      Reaction[S]
        .on(in)
        .effects(got, ordered)((s, v) =>
          (s.withInCnt(s.inCnt + 1), (got := v.get(in)) ++ (ordered := s.inCnt == s.tCnt))
        ),
      Reaction[S]
        .on(t)
        .effects(ordered)((s, _) => (s.withTCnt(s.tCnt + 1), ordered := s.inCnt == s.tCnt + 1)),
      Reaction[S].on(shutdown).effects(counts)((s, _) => (s, counts := s"${s.inCnt} ${s.tCnt}"))
    )

  final class Container extends Stateless:
    val out: Output[Long] = Output[Long]
    val eR: EnclaveSource = EnclaveSource()
    val e: Child.One[EnclaveSource] = Child(eR, enclave = true)
    override def outputs = Vector(out)
    override def children = Vector(e)
    override def connections = Vector((eR.out ~> out).after(50.ms))

  final class ContainedEnclaveToParent extends Stateless:
    val cR: Container = Container()
    val c: Child.One[Container] = Child(cR)
    val rR: EnclaveSink = EnclaveSink()
    val r: Child.One[EnclaveSink] = Child(rR)
    override def children = Vector(c, r)
    override def connections = Vector(cR.out ~> rR.in)
