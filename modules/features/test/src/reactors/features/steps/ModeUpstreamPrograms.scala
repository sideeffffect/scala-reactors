package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

/** Programs ported from the LF test suite (`test/C/src/modal_models`, `concurrent`). Names follow
  * the LF files; the trace checks of `TraceTesting` become port values in the scenarios.
  */
object ModeUpstreamPrograms:

  /** `Counter` of `modal_models`: timer `t(0, period)` writes `curval++` (`reset state`). */
  final class Counter(period: Duration, resetState: Boolean = true) extends Reactor:
    val value: Output[Int]^ = outputNamed("value", "Int")
    private val t: Timer^ = timerNamed("t", Duration.Zero, Some(period))
    private val curval = stateNamed[Int]("curval", () => 0, resetState, "Int", "0")
    reaction(t).effects(value).writes(curval) {
      value.set(curval.get)
      curval.update(_ + 1)
    }

  /** `MultipleOutputFeeder_2Connections` (`viaReaction = false`) and
    * `MultipleOutputFeeder_ReactionConnections` (`true`): both modes feed `count`.
    */
  final class Feeder(viaReaction: Boolean) extends Reactor:
    val next: Input[Boolean]^ = inputNamed("next", "Boolean")
    val count: Output[Int]^ = outputNamed("count", "Int")
    private val one: Mode^ = modeNamed("One", initial = true)
    private val two: Mode^ = modeNamed("Two", initial = false)
    inMode(one)
    val c1: Counter^ = childNamed("counter1", Counter(250.ms))
    connect(c1.value, count)
    reaction(next).effects(two.reset)(two.reset.set())
    inMode(two)
    val c2: Counter^ = childNamed("counter2", Counter(100.ms))
    if viaReaction then reaction(c2.value).effects(count)(count.set(c2.value.get * 10))
    else connect(c2.value, count)
    reaction(next).effects(one.history)(one.history.set())
    noMode()

  final class FeederMain(viaReaction: Boolean) extends Reactor:
    val seen: Output[Int]^ = outputNamed("seen", "Int")
    private val stepper: Timer^ = timerNamed("stepper", 500.ms, Some(500.ms))
    val m: Feeder^ = childNamed("m", Feeder(viaReaction))
    reaction(stepper).effects(m.next)(m.next.set(true))
    reaction(m.count).effects(seen)(seen.set(m.count.get))

  /** `MultipleOutputFeeder` variants that LF rejects: a second source of `count` outside modes
    * (`where = "outside"`), or both sources in mode `One` (`"same mode"`).
    */
  final class FeederClash(where: String, second: String) extends Reactor:
    val next: Input[Boolean]^ = inputNamed("next", "Boolean")
    val count: Output[Int]^ = outputNamed("count", "Int")
    private val one: Mode^ = modeNamed("One", initial = true)
    private val two: Mode^ = modeNamed("Two", initial = false)
    inMode(one)
    val c1: Counter^ = childNamed("counter1", Counter(250.ms))
    connect(c1.value, count)
    if where == "same mode" then
      val c2: Counter^ = childNamed("counter2", Counter(100.ms))
      if second == "reaction" then reaction(c2.value).effects(count)(count.set(c2.value.get))
      else connect(c2.value, count)
    reaction(next).effects(two.reset)(two.reset.set())
    inMode(two)
    reaction(next).effects(one.history)(one.history.set())
    noMode()
    if where == "outside" then
      val c2: Counter^ = childNamed("counter2", Counter(100.ms))
      if second == "reaction" then reaction(c2.value).effects(count)(count.set(c2.value.get))
      else connect(c2.value, count)

  final class FeederClashMain(where: String, second: String) extends Reactor:
    val m: FeederClash^ = childNamed("m", FeederClash(where, second))

  /** `ModalStartupShutdown`: startup, reset and shutdown in modes; `Four` re-enters itself.
    * Reactions that only switch are named `switch_*`.
    */
  final class StartupShutdown extends Reactor:
    val next: Input[Boolean]^ = inputNamed("next", "Boolean")
    private val one: Mode^ = modeNamed("One", initial = true)
    private val two: Mode^ = modeNamed("Two", initial = false)
    private val three: Mode^ = modeNamed("Three", initial = false)
    private val four: Mode^ = modeNamed("Four", initial = false)
    private val five: Mode^ = modeNamed("Five", initial = false)
    inMode(one)
    reaction(startup).named("startup1")(())
    reaction(next).named("switch_1_2").effects(two.reset)(two.reset.set())
    inMode(two)
    reaction(startup).named("startup2")(())
    reaction(next).named("switch_2_3").effects(three.reset)(three.reset.set())
    reaction(shutdown).named("shutdown2")(())
    inMode(three)
    reaction(next).named("switch_3_4").effects(four.reset)(four.reset.set())
    reaction(shutdown).named("shutdown3")(())
    inMode(four)
    reaction(startup).named("startup4")(())
    reaction(reset).named("reset4")(())
    reaction(next).named("switch_4_4").effects(four.reset)(four.reset.set())
    reaction(shutdown).named("shutdown4")(())
    // Unreachable.
    inMode(five)
    reaction(startup).named("startup5")(())
    reaction(reset).named("reset5")(())
    reaction(shutdown).named("shutdown5")(())
    noMode()

  final class StartupShutdownMain extends Reactor:
    private val stepper: Timer^ = timerNamed("stepper", 500.ms, Some(500.ms))
    val m: StartupShutdown^ = childNamed("m", StartupShutdown())
    reaction(stepper).effects(m.next)(m.next.set(true))

  /** `Producer` of `ModalAfter`: timer `t(0, 750 ms)`. */
  final class Producer extends Reactor:
    val product: Output[Int]^ = outputNamed("product", "Int")
    private val t: Timer^ = timerNamed("t", Duration.Zero, Some(750.ms))
    reaction(t).effects(product)(product.set(1))

  final class Consumer extends Reactor:
    val product: Input[Int]^ = inputNamed("product", "Int")
    val report: Output[Int]^ = outputNamed("report", "Int")
    reaction(product).effects(report)(report.set(1))

  /** `ModalAfter`: a connection `after 500 ms` inside each mode. */
  final class After extends Reactor:
    val next: Input[Boolean]^ = inputNamed("next", "Boolean")
    private val one: Mode^ = modeNamed("One", initial = true)
    private val two: Mode^ = modeNamed("Two", initial = false)
    inMode(one)
    val p1: Producer^ = childNamed("producer1", Producer())
    val q1: Consumer^ = childNamed("consumer1", Consumer())
    connect(p1.product, q1.product, 500.ms)
    reaction(next).effects(two.reset)(two.reset.set())
    inMode(two)
    val p2: Producer^ = childNamed("producer2", Producer())
    val q2: Consumer^ = childNamed("consumer2", Consumer())
    connect(p2.product, q2.product, 500.ms)
    reaction(next).effects(one.history)(one.history.set())
    noMode()

  final class AfterMain extends Reactor:
    private val stepper: Timer^ = timerNamed("stepper", 1000.ms, Some(1000.ms))
    val m: After^ = childNamed("m", After())
    reaction(stepper).effects(m.next)(m.next.set(true))

  /** `ModalCycleBreaker`: `out -> in2` outside; `reaction(in2)` of mode `Two` is declared before
    * `reaction(in1) -> out` of mode `One`. Without modes this is a causality loop.
    */
  final class CycleBreaker extends Reactor:
    val in1: Input[Int]^ = inputNamed("in1", "Int")
    val in2: Input[Int]^ = inputNamed("in2", "Int")
    val out: Output[Int]^ = outputNamed("out", "Int")
    private val two: Mode^ = modeNamed("Two", initial = false)
    private val one: Mode^ = modeNamed("One", initial = true)
    inMode(two)
    private val w: Timer^ = timerNamed("wait", 150.ms, Some(1000.ms))
    reaction(in2)(())
    reaction(w).effects(one.reset)(one.reset.set())
    inMode(one)
    reaction(in1).effects(out)(out.set(in1.get))
    reaction(in1).effects(two.reset)(if in1.get % 5 == 4 then two.reset.set())
    noMode()

  final class CycleBreakerMain extends Reactor:
    val seen: Output[Int]^ = outputNamed("seen", "Int")
    val counter: Counter^ = childNamed("counter", Counter(100.ms, resetState = false))
    val m: CycleBreaker^ = childNamed("m", CycleBreaker())
    connect(counter.value, m.in1)
    connect(m.out, m.in2)
    reaction(m.out).effects(seen)(seen.set(m.out.get))

  /** `Destination` of `ModalMultiport`: echoes each present channel. */
  final class Destination(n: Int) extends Reactor:
    val req: MultiInput[Int]^ = multiInputNamed("req", "Int", n, n.toString)
    val rsp: MultiOutput[Int]^ = multiOutputNamed("rsp", "Int", n, n.toString)
    reaction(req).effects(rsp) {
      var i = 0
      while i < req.width do
        if req.isPresent(i) then rsp.set(i, req.get(i))
        i += 1
    }

  /** `Source` of `ModalMultiport`: writes `i` on channel `i` every 1 ms; `got` lists the replies.
    */
  final class Source(n: Int) extends Reactor:
    val req: MultiOutput[Int]^ = multiOutputNamed("req", "Int", n, n.toString)
    val rsp: MultiInput[Int]^ = multiInputNamed("rsp", "Int", n, n.toString)
    val got: Output[String]^ = outputNamed("got", "String")
    private val t: Timer^ = timerNamed("t", Duration.Zero, Some(1.ms))
    reaction(t).effects(req) {
      var i = 0
      while i < n do
        req.set(i, i)
        i += 1
    }
    reaction(rsp).effects(got)(got.set(rsp.values.map(_.fold("-")(_.toString)).mkString(", ")))

  /** `Selector` of `ModalMultiport` (`bank = 1`) and `ModalMultiportBank` (`bank = 2`): each mode
    * routes the multiport through its own destination (bank); startup switches to `DST_2`.
    */
  final class Selector(n: Int, bank: Int) extends Reactor:
    val inReq: MultiInput[Int]^ = multiInputNamed("in_req", "Int", n, n.toString)
    val outRsp: MultiOutput[Int]^ = multiOutputNamed("out_rsp", "Int", n, n.toString)
    private val dst1Mode: Mode^ = modeNamed("DST_1", initial = true)
    private val dst2Mode: Mode^ = modeNamed("DST_2", initial = false)
    inMode(dst1Mode)
    if bank == 1 then
      val d: Destination^ = childNamed("dst1", Destination(n))
      connect(inReq, d.req)
      connect(d.rsp, outRsp)
    else
      val b: Bank^ = bankNamed("dst1", bank)(_ => Destination(n / bank))
      connect(inReq, b.inputs[Destination](_.req))
      connect(b.outputs[Destination](_.rsp), outRsp)
    reaction(startup).effects(dst2Mode.reset)(dst2Mode.reset.set())
    inMode(dst2Mode)
    if bank == 1 then
      val d: Destination^ = childNamed("dst2", Destination(n))
      connect(inReq, d.req)
      connect(d.rsp, outRsp)
    else
      val b: Bank^ = bankNamed("dst2", bank)(_ => Destination(n / bank))
      connect(inReq, b.inputs[Destination](_.req))
      connect(b.outputs[Destination](_.rsp), outRsp)
    noMode()

  final class MultiportMain(n: Int, bank: Int) extends Reactor:
    val src: Source^ = childNamed("src", Source(n))
    val sel: Selector^ = childNamed("sel", Selector(n, bank))
    connect(src.req, sel.inReq)
    connect(sel.outRsp, src.rsp)

  /** `ModalStateReset` (`auto = false`: `reaction(reset)` resets the counters) and
    * `ModalStateResetAuto` (`auto = true`: `reset state`).
    */
  final class StateReset(auto: Boolean) extends Reactor:
    val next: Input[Boolean]^ = inputNamed("next", "Boolean")
    val count0: Output[Int]^ = outputNamed("count0", "Int")
    val count1: Output[Int]^ = outputNamed("count1", "Int")
    val count2: Output[Int]^ = outputNamed("count2", "Int")
    private val counter0 = stateNamed[Int]("counter0", () => 0, false, "Int", "0")
    reaction(next).effects(count0).writes(counter0) {
      count0.set(counter0.get)
      counter0.update(_ + 1)
    }
    private val one: Mode^ = modeNamed("One", initial = true)
    private val two: Mode^ = modeNamed("Two", initial = false)
    inMode(one)
    private val counter1 = stateNamed[Int]("counter1", () => 0, auto, "Int", "0")
    private val t1: Timer^ = timerNamed("T1", Duration.Zero, Some(250.ms))
    if !auto then reaction(reset).writes(counter1)(counter1.set(0))
    reaction(t1).effects(count1).writes(counter1) {
      count1.set(counter1.get)
      counter1.update(_ + 1)
    }
    reaction(next).effects(two.reset)(two.reset.set())
    inMode(two)
    private val counter2 = stateNamed[Int]("counter2", () => -2, auto, "Int", "-2")
    private val t2: Timer^ = timerNamed("T2", Duration.Zero, Some(250.ms))
    if !auto then reaction(reset).writes(counter2)(counter2.set(-2))
    reaction(t2).effects(count2).writes(counter2) {
      count2.set(counter2.get)
      counter2.update(_ + 1)
    }
    reaction(next).effects(one.history)(one.history.set())
    noMode()

  /** `BanksModalStateReset`: two banks of two modal reactors. */
  final class BanksStateResetMain extends Reactor:
    private val stepper: Timer^ = timerNamed("stepper", 1000.ms, Some(1000.ms))
    val reset1: Bank^ = bankNamed("reset1", 2)(_ => StateReset(auto = false))
    val reset2: Bank^ = bankNamed("reset2", 2)(_ => StateReset(auto = true))
    private val next1: MultiInput[Boolean]^ = reset1.inputs[StateReset](_.next)
    private val next2: MultiInput[Boolean]^ = reset2.inputs[StateReset](_.next)
    reaction(stepper).effects(next1) {
      var i = 0
      while i < next1.width do
        next1.set(i, true)
        i += 1
    }
    reaction(stepper).effects(next2) {
      var i = 0
      while i < next2.width do
        next2.set(i, true)
        i += 1
    }

  /** `concurrent/ModesWithWatchdog`: the watchdog (outside the modes) expires in `Primary`. */
  final class Arbitrator extends Reactor:
    val in1: Input[Double]^ = inputNamed("in1", "Double")
    val in2: Input[Double]^ = inputNamed("in2", "Double")
    val expired: Output[Int]^ = outputNamed("expired", "Int")
    private val handled = stateNamed[Int]("handled", () => 0, false, "Int", "0")
    private val watcher: Watchdog^ =
      watchdogNamed("watcher", 100.ms).writes(handled)(handled.update(_ + 1))
    private val primary: Mode^ = modeNamed("Primary", initial = true)
    private val backup: Mode^ = modeNamed("Backup", initial = false)
    inMode(primary)
    reaction(in1).named("primary_in1").effects(watcher)(watcher.start())
    reaction(watcher).named("primary_watcher").effects(backup.reset, expired).reads(handled) {
      expired.set(handled.get)
      backup.reset.set()
    }
    inMode(backup)
    reaction(in2).named("backup_in2").effects(watcher)(watcher.start())
    noMode()

  final class WatchdogMain extends Reactor:
    private val t: Timer^ = timerNamed("t", Duration.Zero, Some(100.ms))
    val m: Arbitrator^ = childNamed("m", Arbitrator())
    reaction(t).effects(m.in1, m.in2) {
      m.in1.set(0.0)
      m.in2.set(0.0)
    }
