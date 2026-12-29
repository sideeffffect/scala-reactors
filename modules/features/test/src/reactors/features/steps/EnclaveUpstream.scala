package reactors.features.steps

import reactors.*

/** Enclave tests of the LF test suite (`test/C/src/enclave`), ported. An `LF_TEST` or
  * `lf_print_error_and_exit` check becomes an output that the scenario asserts.
  */
object EnclaveUpstream:

  // PhysicalEnclavedConnection.lf

  /** `busy` takes 100 ms, its virtual cost in [[costs]] (LF: a busy reaction, `lf_sleep`). */
  final class PhysSrc extends Stateless:
    val t = Timer(Duration.Zero)
    val out = Output[Long]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, v) => (s, out := v.elapsed.toNanos))
        .named("busy")
    )

  /** `checked`: whether the 1 ms timer ran before the input came (LF: else "stalled"). */
  final class PhysSink extends Reactor:
    type S <: Rec { val check: Boolean; def withCheck(v: Boolean): S }
    def initial: S = Rec.of[S](check = false)
    val in = Input[Long]
    val t = Timer(1.ms)
    val checked = Output[Boolean]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(checked)
    override def reactions = Vector(
      Reaction[S](on = Vector(t))((s, _) => (s.withCheck(true), Effects.none)),
      Reaction[S](on = Vector(in), effects = Vector(checked))((s, _) => (s, checked := s.check))
    )

  final class PhysicalEnclavedConnection extends Stateless:
    val src = Child(PhysSrc(), enclave = true)
    val sink = Child(PhysSink())
    override def children = Vector(src, sink)
    override def connections = Vector((src(_.out) ~> sink(_.in)).asPhysical)

  // EnclaveBlockingReaction.lf

  /** `busy` takes 500 ms, its virtual cost in [[costs]] (LF: a blocking reaction, `lf_sleep`). */
  final class BlockingReactor extends Stateless:
    val out = Output[Int]
    val t = Timer(Duration.Zero, 500.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s, out := 42)).named("busy")
    )

  final class Print extends Stateless:
    val in = Input[Int]
    val got = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) => (s, got := v.get(in)))
    )

  /** `tick`: true when the tick of the main enclave runs within its 300 ms deadline. */
  final class EnclaveBlockingReaction extends Stateless:
    val t = Timer(Duration.Zero, 100.ms)
    val blocking = Child(BlockingReactor(), enclave = true)
    val print = Child(Print())
    val tick = Output[Boolean]
    override def timers = Vector(t)
    override def outputs = Vector(tick)
    override def children = Vector(blocking, print)
    override def connections = Vector((blocking(_.out) ~> print(_.in)).asPhysical)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(tick))((s, _) => (s, tick := true))
        .deadline(300.ms)((s, _) => (s, tick := false))
    )

  // ShutdownStarvation1.lf, ShutdownStarvation2.lf

  /** With `stopAtA`, the reaction to `a` requests stop (a variant, not in LF). */
  final class Starving(id: Int, stopAtA: Boolean = false) extends Reactor:
    type S <: Rec { val cnt: Int; def withCnt(v: Int): S }
    def initial: S = Rec.of[S](cnt = 0)
    val a = LogicalAction[Int](1.sec)
    val started = Output[Int]
    val triggered = Output[Int]
    val stopped = Output[Int]
    override def actions = Vector(a)
    override def outputs = Vector(started, triggered, stopped)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(started, a))((s, _) =>
        (s, (started := id) ++ Effects.when(id == 0)(a.scheduled(0)))
      ),
      Reaction[S](on = Vector(a), effects = Vector(triggered)) { (s, _) =>
        val c = s.cnt + 1
        (s.withCnt(c), (triggered := c) ++ Effects.when(stopAtA)(Effects.stop))
      },
      // LF: `cnt == 0` at shutdown of enclave 0 is "Enclave shutdown prematurely".
      Reaction[S](on = Vector(shutdown), effects = Vector(stopped))((s, _) => (s, stopped := s.cnt))
    )

  /** Two enclaves; with `scheduleInFirst` the first one schedules an event at 1 s. Variants: the
    * first one requests stop at 1 s (`stopAtA`); no enclaves (`enclaves = false`).
    */
  final class ShutdownStarvation(
      scheduleInFirst: Boolean,
      stopAtA: Boolean = false,
      enclaves: Boolean = true
  ) extends Stateless:
    val e1 = Child(Starving(if scheduleInFirst then 0 else -1, stopAtA), enclave = enclaves)
    val e2 = Child(Starving(1), enclave = enclaves)
    override def children = Vector(e1, e2)

  // ContainedEnclaveToParent.lf (lib/SimpleEnclave.lf)

  final class EnclaveSource extends Stateless:
    val t = Timer(Duration.Zero, 100.ms)
    val out = Output[Long]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, v) =>
        (s, out := v.elapsed.toNanos / 1000000)
      )
    )

  /** `got`: the input (ms); `ordered`: LF's checks `inCnt == tCnt` and `inCnt == tCnt + 1`;
    * `counts`: "inCnt tCnt" at shutdown.
    */
  final class EnclaveSink extends Reactor:
    type S <: Rec {
      val inCnt: Int; def withInCnt(v: Int): S; val tCnt: Int; def withTCnt(v: Int): S
    }
    def initial: S = Rec.of[S](inCnt = 0, tCnt = 0)
    val in = Input[Long]
    val t = Timer(75.ms, 100.ms)
    val got = Output[Long]
    val ordered = Output[Boolean]
    val counts = Output[String]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(got, ordered, counts)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got, ordered))((s, v) =>
        (s.withInCnt(s.inCnt + 1), (got := v.get(in)) ++ (ordered := s.inCnt == s.tCnt))
      ),
      Reaction[S](on = Vector(t), effects = Vector(ordered))((s, _) =>
        (s.withTCnt(s.tCnt + 1), ordered := s.inCnt == s.tCnt + 1)
      ),
      Reaction[S](on = Vector(shutdown), effects = Vector(counts))((s, _) =>
        (s, counts := s"${s.inCnt} ${s.tCnt}")
      )
    )

  final class Container extends Stateless:
    val out = Output[Long]
    val e = Child(EnclaveSource(), enclave = true)
    override def outputs = Vector(out)
    override def children = Vector(e)
    override def connections = Vector((e(_.out) ~> out).after(50.ms))

  final class ContainedEnclaveToParent extends Stateless:
    val c = Child(Container())
    val r = Child(EnclaveSink())
    override def children = Vector(c, r)
    override def connections = Vector(c(_.out) ~> r(_.in))

  /** Keepalive is explicit, as in lfc (an enclave connection does not set it). The C test of
    * `EnclaveBlockingReaction` sets it itself. Names with `+` are variants of an LF test.
    */
  val programs: Map[String, (() => Reactor, RunConfig)] = Map(
    "PhysicalEnclavedConnection" -> (
      () => PhysicalEnclavedConnection(),
      RunConfig(timeout = Some(1.sec))
    ),
    "EnclaveBlockingReaction" -> (
      () => EnclaveBlockingReaction(),
      RunConfig(keepalive = true, timeout = Some(1.sec))
    ),
    "ShutdownStarvation1" -> (() => ShutdownStarvation(scheduleInFirst = false), RunConfig()),
    "ShutdownStarvation2" -> (() => ShutdownStarvation(scheduleInFirst = true), RunConfig()),
    "ShutdownStarvation1 + timeout 1 s" -> (
      () => ShutdownStarvation(scheduleInFirst = false),
      RunConfig(timeout = Some(1.sec))
    ),
    "ShutdownStarvation1 + timeout 1 s + no enclaves" -> (
      () => ShutdownStarvation(scheduleInFirst = false, enclaves = false),
      RunConfig(timeout = Some(1.sec))
    ),
    "ShutdownStarvation2 + keepalive + stop at 1 s" -> (
      () => ShutdownStarvation(scheduleInFirst = true, stopAtA = true),
      RunConfig(keepalive = true)
    ),
    "ContainedEnclaveToParent" -> (
      () => ContainedEnclaveToParent(),
      RunConfig(fast = true, timeout = Some(1.sec))
    )
  )

  /** Programs whose LF bodies sleep (`lf_sleep`). A pure body cannot sleep: they run under a
    * virtual clock, and a body takes its virtual cost (by reaction fqn) instead.
    */
  val costs: Map[String, (String, Tag) => Duration] = Map(
    "PhysicalEnclavedConnection" -> ((f, _) =>
      if f == "main.src.busy" then 100.ms else Duration.Zero
    ),
    "EnclaveBlockingReaction" -> ((f, _) =>
      if f == "main.blocking.busy" then 500.ms else Duration.Zero
    )
  )
