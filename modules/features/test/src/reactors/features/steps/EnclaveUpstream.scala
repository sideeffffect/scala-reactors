package reactors.features.steps

import reactors.*

/** Enclave tests of the LF test suite (`test/C/src/enclave`), ported. An `LF_TEST` or
  * `lf_print_error_and_exit` check becomes an output that the scenario asserts.
  */
object EnclaveUpstream:

  // PhysicalEnclavedConnection.lf

  final class PhysSrc extends Reactor:
    val t = timer(Duration.Zero)
    val out = output[Long]
    reaction(t).effects(out) {
      Thread.sleep(100)
      out.set(elapsed.toNanos)
    }

  /** `checked`: whether the 1 ms timer ran before the input came (LF: else "stalled"). */
  final class PhysSink extends Reactor:
    val in = input[Long]
    val check = state(false)
    val t = timer(1.ms)
    val checked = output[Boolean]
    reaction(t)(check.set(true))
    reaction(in).effects(checked)(checked.set(check.get))

  final class PhysicalEnclavedConnection extends Reactor:
    val src = enclaveNamed("src", PhysSrc())
    val sink = childNamed("sink", PhysSink())
    connectPhysical(src.out, sink.in)

  // EnclaveBlockingReaction.lf

  final class BlockingReactor extends Reactor:
    val out = output[Int]
    val t = timer(Duration.Zero, 500.ms)
    reaction(t).effects(out) {
      Thread.sleep(500)
      out.set(42)
    }

  final class Print extends Reactor:
    val in = input[Int]
    val got = output[Int]
    reaction(in).effects(got)(got.set(in.get))

  /** `tick`: true when the tick of the main enclave runs within its 300 ms deadline. */
  final class EnclaveBlockingReaction extends Reactor:
    val t = timer(Duration.Zero, 100.ms)
    val blocking = enclaveNamed("blocking", BlockingReactor())
    val print = childNamed("print", Print())
    connectPhysical(blocking.out, print.in)
    val tick = output[Boolean]
    reaction(t).effects(tick)(tick.set(true)).deadline(300.ms)(tick.set(false))

  // ShutdownStarvation1.lf, ShutdownStarvation2.lf

  final class Starving(id: Int) extends Reactor:
    val a = logicalAction[Int](1.sec)
    val cnt = state(0)
    val started = output[Int]
    val triggered = output[Int]
    val stopped = output[Int]
    reaction(startup).effects(started, a) {
      started.set(id)
      if id == 0 then a.schedule(0)
    }
    reaction(a).effects(triggered) {
      cnt.update(_ + 1)
      triggered.set(cnt.get)
    }
    // LF: `cnt == 0` at shutdown of enclave 0 is "Enclave shutdown prematurely".
    reaction(shutdown).effects(stopped)(stopped.set(cnt.get))

  /** Two enclaves; with `scheduleInFirst` the first one schedules an event at 1 s. */
  final class ShutdownStarvation(scheduleInFirst: Boolean) extends Reactor:
    val e1 = enclaveNamed("e1", Starving(if scheduleInFirst then 0 else -1))
    val e2 = enclaveNamed("e2", Starving(1))

  // ContainedEnclaveToParent.lf (lib/SimpleEnclave.lf)

  final class EnclaveSource extends Reactor:
    val t = timer(Duration.Zero, 100.ms)
    val out = output[Long]
    reaction(t).effects(out)(out.set(elapsed.toNanos / 1000000))

  /** `got`: the input (ms); `ordered`: LF's checks `inCnt == tCnt` and `inCnt == tCnt + 1`;
    * `counts`: "inCnt tCnt" at shutdown.
    */
  final class EnclaveSink extends Reactor:
    val in = input[Long]
    val t = timer(75.ms, 100.ms)
    val inCnt = state(0)
    val tCnt = state(0)
    val got = output[Long]
    val ordered = output[Boolean]
    val counts = output[String]
    reaction(in).effects(got, ordered) {
      got.set(in.get)
      ordered.set(inCnt.get == tCnt.get)
      inCnt.update(_ + 1)
    }
    reaction(t).effects(ordered) {
      ordered.set(inCnt.get == tCnt.get + 1)
      tCnt.update(_ + 1)
    }
    reaction(shutdown).effects(counts)(counts.set(s"${inCnt.get} ${tCnt.get}"))

  final class Container extends Reactor:
    val out = output[Long]
    val e = enclaveNamed("e", EnclaveSource())
    connect(e.out, out, 50.ms)

  final class ContainedEnclaveToParent extends Reactor:
    val c = childNamed("c", Container())
    val r = childNamed("r", EnclaveSink())
    connect(c.out, r.in)

  /** Keepalive is explicit, as in lfc (an enclave connection does not set it). reactor-c does not
    * starve an enclave before the timeout; this runtime does (015 deviation), so
    * `PhysicalEnclavedConnection` and `ContainedEnclaveToParent` set keepalive. The C test of
    * `EnclaveBlockingReaction` sets it itself.
    */
  val programs: Map[String, (() => Reactor, RunConfig)] = Map(
    "PhysicalEnclavedConnection" -> (
      () => PhysicalEnclavedConnection(),
      RunConfig(keepalive = true, timeout = Some(1.sec))
    ),
    "EnclaveBlockingReaction" -> (
      () => EnclaveBlockingReaction(),
      RunConfig(keepalive = true, timeout = Some(1.sec))
    ),
    "ShutdownStarvation1" -> (() => ShutdownStarvation(scheduleInFirst = false), RunConfig()),
    "ShutdownStarvation2" -> (() => ShutdownStarvation(scheduleInFirst = true), RunConfig()),
    "ContainedEnclaveToParent" -> (
      () => ContainedEnclaveToParent(),
      RunConfig(fast = true, keepalive = true, timeout = Some(1.sec))
    )
  )
