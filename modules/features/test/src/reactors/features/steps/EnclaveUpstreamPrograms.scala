package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

object EnclaveUpstreamPrograms:

  final class PhysSrc extends Reactor:
    val t: Timer^ = timer(Duration.Zero)
    val out: Output[Long]^ = output[Long]
    reaction(t).effects(out).withPhysicalTime {
      sleep(100.ms)
      out.set(elapsed.toNanos)
    }

  /** `checked`: whether the 1 ms timer ran before the input came (LF: else "stalled"). */
  final class PhysSink extends Reactor:
    val in: Input[Long]^ = input[Long]
    val check: State.Of[Boolean, this.type]^ = state(false)
    val t: Timer^ = timer(1.ms)
    val checked: Output[Boolean]^ = output[Boolean]
    reaction(t).writes(check)(check.set(true))
    reaction(in).reads(check).effects(checked)(checked.set(check.get))

  final class PhysicalEnclavedConnection extends Reactor:
    val src: PhysSrc^ = enclaveNamed("src", PhysSrc())
    val sink: PhysSink^ = childNamed("sink", PhysSink())
    connectPhysical(src.out, sink.in)

  final class BlockingReactor extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 500.ms)
    reaction(t).effects(out).withPhysicalTime {
      sleep(500.ms)
      out.set(42)
    }

  final class Print extends Reactor:
    val in: Input[Int]^ = input[Int]
    val got: Output[Int]^ = output[Int]
    reaction(in).effects(got)(got.set(in.get))

  /** `tick`: true when the tick of the main enclave runs within its 300 ms deadline. */
  final class EnclaveBlockingReaction extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 100.ms)
    val blocking: BlockingReactor^ = enclaveNamed("blocking", BlockingReactor())
    val print: Print^ = childNamed("print", Print())
    connectPhysical(blocking.out, print.in)
    val tick: Output[Boolean]^ = output[Boolean]
    reaction(t).effects(tick)(tick.set(true)).deadline(300.ms)(tick.set(false))

  /** With `stopAtA`, the reaction to `a` requests stop (a variant, not in LF). */
  final class Starving(id: Int, stopAtA: Boolean = false) extends Reactor:
    val a: LogicalAction[Int]^ = logicalAction[Int](1.sec)
    val cnt: State.Of[Int, this.type]^ = state(0)
    val started: Output[Int]^ = output[Int]
    val triggered: Output[Int]^ = output[Int]
    val stopped: Output[Int]^ = output[Int]
    reaction(startup).effects(started, a) {
      started.set(id)
      if id == 0 then a.schedule(0)
    }
    reaction(a).writes(cnt).effects(triggered) {
      cnt.update(_ + 1)
      triggered.set(cnt.get)
      if stopAtA then requestStop()
    }
    // LF: `cnt == 0` at shutdown of enclave 0 is "Enclave shutdown prematurely".
    reaction(shutdown).reads(cnt).effects(stopped)(stopped.set(cnt.get))

  /** Two enclaves; with `scheduleInFirst` the first one schedules an event at 1 s. Variants: the
    * first one requests stop at 1 s (`stopAtA`); no enclaves (`enclaves = false`).
    */
  final class ShutdownStarvation(
      scheduleInFirst: Boolean,
      stopAtA: Boolean = false,
      enclaves: Boolean = true
  ) extends Reactor:
    private def place(n: String, r: Starving^): Starving^{r} =
      if enclaves then enclaveNamed(n, r) else childNamed(n, r)
    val e1: Starving^ = place("e1", Starving(if scheduleInFirst then 0 else -1, stopAtA))
    val e2: Starving^ = place("e2", Starving(1))

  final class EnclaveSource extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 100.ms)
    val out: Output[Long]^ = output[Long]
    reaction(t).effects(out)(out.set(elapsed.toNanos / 1000000))

  /** `got`: the input (ms); `ordered`: LF's checks `inCnt == tCnt` and `inCnt == tCnt + 1`;
    * `counts`: "inCnt tCnt" at shutdown.
    */
  final class EnclaveSink extends Reactor:
    val in: Input[Long]^ = input[Long]
    val t: Timer^ = timer(75.ms, 100.ms)
    val inCnt: State.Of[Int, this.type]^ = state(0)
    val tCnt: State.Of[Int, this.type]^ = state(0)
    val got: Output[Long]^ = output[Long]
    val ordered: Output[Boolean]^ = output[Boolean]
    val counts: Output[String]^ = output[String]
    reaction(in).reads(tCnt).writes(inCnt).effects(got, ordered) {
      got.set(in.get)
      ordered.set(inCnt.get == tCnt.get)
      inCnt.update(_ + 1)
    }
    reaction(t).reads(inCnt).writes(tCnt).effects(ordered) {
      ordered.set(inCnt.get == tCnt.get + 1)
      tCnt.update(_ + 1)
    }
    reaction(shutdown).reads(inCnt, tCnt).effects(counts)(counts.set(s"${inCnt.get} ${tCnt.get}"))

  final class Container extends Reactor:
    val out: Output[Long]^ = output[Long]
    val e: EnclaveSource^ = enclaveNamed("e", EnclaveSource())
    connect(e.out, out, 50.ms)

  final class ContainedEnclaveToParent extends Reactor:
    val c: Container^ = childNamed("c", Container())
    val r: EnclaveSink^ = childNamed("r", EnclaveSink())
    connect(c.out, r.in)
