package reactors.features.steps

import reactors.*

/** Programs ported from the LF test suite (`test/C/src/modal_models`, `concurrent`). Names follow
  * the LF files; the trace checks of `TraceTesting` become port values in the scenarios.
  */
object ModeUpstream:

  /** `Counter` of `modal_models`: timer `t(0, period)` writes `curval++` (`reset state`). */
  final class Counter(period: Duration, resetState: Boolean = true) extends Reactor:
    val value: Output[Int] = outputNamed("value", "Int")
    private val t = timerNamed("t", Duration.Zero, Some(period))
    private val curval = stateNamed[Int]("curval", () => 0, resetState, "Int", "0")
    reaction(t).effects(value) {
      value.set(curval.get)
      curval.update(_ + 1)
    }

  /** `MultipleOutputFeeder_2Connections` (`viaReaction = false`) and
    * `MultipleOutputFeeder_ReactionConnections` (`true`): both modes feed `count`.
    */
  final class Feeder(viaReaction: Boolean) extends Reactor:
    val next: Input[Boolean] = inputNamed("next", "Boolean")
    val count: Output[Int] = outputNamed("count", "Int")
    private val one = modeNamed("One", initial = true)
    private val two = modeNamed("Two", initial = false)
    inMode(one) {
      val c1 = childNamed("counter1", Counter(250.ms))
      connect(c1.value, count)
      reaction(next).effects(two.reset)(setMode(two))
    }
    inMode(two) {
      val c2 = childNamed("counter2", Counter(100.ms))
      if viaReaction then reaction(c2.value).effects(count)(count.set(c2.value.get * 10))
      else connect(c2.value, count)
      reaction(next).effects(one.history)(setMode(one))
    }

  final class FeederMain(viaReaction: Boolean) extends Reactor:
    val seen: Output[Int] = outputNamed("seen", "Int")
    private val stepper = timerNamed("stepper", 500.ms, Some(500.ms))
    val m: Feeder = childNamed("m", Feeder(viaReaction))
    reaction(stepper).effects(m.next)(m.next.set(true))
    reaction(m.count).effects(seen)(seen.set(m.count.get))

  /** `MultipleOutputFeeder` variants that LF rejects: a second source of `count` outside modes
    * (`where = "outside"`), or both sources in mode `One` (`"same mode"`).
    */
  final class FeederClash(where: String, second: String) extends Reactor:
    val next: Input[Boolean] = inputNamed("next", "Boolean")
    val count: Output[Int] = outputNamed("count", "Int")
    private val one = modeNamed("One", initial = true)
    private val two = modeNamed("Two", initial = false)
    private def feed(c: Counter): Unit =
      if second == "reaction" then reaction(c.value).effects(count)(count.set(c.value.get))
      else connect(c.value, count)
    inMode(one) {
      val c1 = childNamed("counter1", Counter(250.ms))
      connect(c1.value, count)
      if where == "same mode" then feed(childNamed("counter2", Counter(100.ms)))
      reaction(next).effects(two.reset)(setMode(two))
    }
    inMode(two)(reaction(next).effects(one.history)(setMode(one)))
    if where == "outside" then feed(childNamed("counter2", Counter(100.ms)))

  final class FeederClashMain(where: String, second: String) extends Reactor:
    val m: FeederClash = childNamed("m", FeederClash(where, second))

  /** `ModalStartupShutdown`: startup, reset and shutdown in modes; `Four` re-enters itself.
    * Reactions that only switch are named `switch_*`.
    */
  final class StartupShutdown extends Reactor:
    val next: Input[Boolean] = inputNamed("next", "Boolean")
    private val one = modeNamed("One", initial = true)
    private val two = modeNamed("Two", initial = false)
    private val three = modeNamed("Three", initial = false)
    private val four = modeNamed("Four", initial = false)
    private val five = modeNamed("Five", initial = false)
    inMode(one) {
      reaction(startup).named("startup1")(())
      reaction(next).named("switch_1_2").effects(two.reset)(setMode(two))
    }
    inMode(two) {
      reaction(startup).named("startup2")(())
      reaction(next).named("switch_2_3").effects(three.reset)(setMode(three))
      reaction(shutdown).named("shutdown2")(())
    }
    inMode(three) {
      reaction(next).named("switch_3_4").effects(four.reset)(setMode(four))
      reaction(shutdown).named("shutdown3")(())
    }
    inMode(four) {
      reaction(startup).named("startup4")(())
      reaction(reset).named("reset4")(())
      reaction(next).named("switch_4_4").effects(four.reset)(setMode(four))
      reaction(shutdown).named("shutdown4")(())
    }
    // Unreachable.
    inMode(five) {
      reaction(startup).named("startup5")(())
      reaction(reset).named("reset5")(())
      reaction(shutdown).named("shutdown5")(())
    }

  final class StartupShutdownMain extends Reactor:
    private val stepper = timerNamed("stepper", 500.ms, Some(500.ms))
    val m: StartupShutdown = childNamed("m", StartupShutdown())
    reaction(stepper).effects(m.next)(m.next.set(true))

  /** `Producer` of `ModalAfter`: timer `t(0, 750 ms)`. */
  final class Producer extends Reactor:
    val product: Output[Int] = outputNamed("product", "Int")
    private val t = timerNamed("t", Duration.Zero, Some(750.ms))
    reaction(t).effects(product)(product.set(1))

  final class Consumer extends Reactor:
    val product: Input[Int] = inputNamed("product", "Int")
    val report: Output[Int] = outputNamed("report", "Int")
    reaction(product).effects(report)(report.set(1))

  /** `ModalAfter`: a connection `after 500 ms` inside each mode. */
  final class After extends Reactor:
    val next: Input[Boolean] = inputNamed("next", "Boolean")
    private val one = modeNamed("One", initial = true)
    private val two = modeNamed("Two", initial = false)
    inMode(one) {
      val p = childNamed("producer1", Producer())
      val c = childNamed("consumer1", Consumer())
      connect(p.product, c.product, 500.ms)
      reaction(next).effects(two.reset)(setMode(two))
    }
    inMode(two) {
      val p = childNamed("producer2", Producer())
      val c = childNamed("consumer2", Consumer())
      connect(p.product, c.product, 500.ms)
      reaction(next).effects(one.history)(setMode(one))
    }

  final class AfterMain extends Reactor:
    private val stepper = timerNamed("stepper", 1000.ms, Some(1000.ms))
    val m: After = childNamed("m", After())
    reaction(stepper).effects(m.next)(m.next.set(true))

  /** `ModalCycleBreaker`: `out -> in2` outside; `reaction(in2)` of mode `Two` is declared before
    * `reaction(in1) -> out` of mode `One`. Without modes this is a causality loop.
    */
  final class CycleBreaker extends Reactor:
    val in1: Input[Int] = inputNamed("in1", "Int")
    val in2: Input[Int] = inputNamed("in2", "Int")
    val out: Output[Int] = outputNamed("out", "Int")
    private val two = modeNamed("Two", initial = false)
    private val one = modeNamed("One", initial = true)
    inMode(two) {
      val w = timerNamed("wait", 150.ms, Some(1000.ms))
      reaction(in2)(())
      reaction(w).effects(one.reset)(setMode(one))
    }
    inMode(one) {
      reaction(in1).effects(out)(out.set(in1.get))
      reaction(in1).effects(two.reset)(if in1.get % 5 == 4 then setMode(two))
    }

  final class CycleBreakerMain extends Reactor:
    val seen: Output[Int] = outputNamed("seen", "Int")
    val counter: Counter = childNamed("counter", Counter(100.ms, resetState = false))
    val m: CycleBreaker = childNamed("m", CycleBreaker())
    connect(counter.value, m.in1)
    connect(m.out, m.in2)
    reaction(m.out).effects(seen)(seen.set(m.out.get))

  /** `Destination` of `ModalMultiport`: echoes each present channel. */
  final class Destination(n: Int) extends Reactor:
    val req: MultiPort[Int] = multiportNamed("req", "Int", isInput = true, n, n.toString)
    val rsp: MultiPort[Int] = multiportNamed("rsp", "Int", isInput = false, n, n.toString)
    reaction(req).effects(rsp)(req.channels.indices.foreach { i =>
      req(i).getOption.foreach(v => rsp(i).set(v))
    })

  /** `Source` of `ModalMultiport`: writes `i` on channel `i` every 1 ms; `got` lists the replies.
    */
  final class Source(n: Int) extends Reactor:
    val req: MultiPort[Int] = multiportNamed("req", "Int", isInput = false, n, n.toString)
    val rsp: MultiPort[Int] = multiportNamed("rsp", "Int", isInput = true, n, n.toString)
    val got: Output[String] = outputNamed("got", "String")
    private val t = timerNamed("t", Duration.Zero, Some(1.ms))
    reaction(t).effects(req)((0 until n).foreach(i => req(i).set(i)))
    reaction(rsp).effects(got)(got.set(rsp.values.map(_.fold("-")(_.toString)).mkString(", ")))

  /** `Selector` of `ModalMultiport` (`bank = 1`) and `ModalMultiportBank` (`bank = 2`): each mode
    * routes the multiport through its own destination (bank); startup switches to `DST_2`.
    */
  final class Selector(n: Int, bank: Int) extends Reactor:
    val inReq: MultiPort[Int] = multiportNamed("in_req", "Int", isInput = true, n, n.toString)
    val outRsp: MultiPort[Int] = multiportNamed("out_rsp", "Int", isInput = false, n, n.toString)
    private val dst1Mode = modeNamed("DST_1", initial = true)
    private val dst2Mode = modeNamed("DST_2", initial = false)
    private def route(name: String): Unit =
      if bank == 1 then
        val d = childNamed(name, Destination(n))
        connect(inReq, d.req)
        connect(d.rsp, outRsp)
      else
        val b = bankNamed(name, bank)(_ => Destination(n / bank))
        connect(inReq, b.ports(_.req))
        connect(b.ports(_.rsp), outRsp)
    inMode(dst1Mode) {
      route("dst1")
      reaction(startup).effects(dst2Mode.reset)(setMode(dst2Mode))
    }
    inMode(dst2Mode)(route("dst2"))

  final class MultiportMain(n: Int, bank: Int) extends Reactor:
    val src: Source = childNamed("src", Source(n))
    val sel: Selector = childNamed("sel", Selector(n, bank))
    connect(src.req, sel.inReq)
    connect(sel.outRsp, src.rsp)

  /** `ModalStateReset` (`auto = false`: `reaction(reset)` resets the counters) and
    * `ModalStateResetAuto` (`auto = true`: `reset state`).
    */
  final class StateReset(auto: Boolean) extends Reactor:
    val next: Input[Boolean] = inputNamed("next", "Boolean")
    val count0: Output[Int] = outputNamed("count0", "Int")
    val count1: Output[Int] = outputNamed("count1", "Int")
    val count2: Output[Int] = outputNamed("count2", "Int")
    private val counter0 = stateNamed[Int]("counter0", () => 0, false, "Int", "0")
    reaction(next).effects(count0) {
      count0.set(counter0.get)
      counter0.update(_ + 1)
    }
    private val one = modeNamed("One", initial = true)
    private val two = modeNamed("Two", initial = false)
    inMode(one) {
      val counter1 = stateNamed[Int]("counter1", () => 0, auto, "Int", "0")
      val t1 = timerNamed("T1", Duration.Zero, Some(250.ms))
      if !auto then reaction(reset)(counter1.set(0))
      reaction(t1).effects(count1) {
        count1.set(counter1.get)
        counter1.update(_ + 1)
      }
      reaction(next).effects(two.reset)(setMode(two))
    }
    inMode(two) {
      val counter2 = stateNamed[Int]("counter2", () => -2, auto, "Int", "-2")
      val t2 = timerNamed("T2", Duration.Zero, Some(250.ms))
      if !auto then reaction(reset)(counter2.set(-2))
      reaction(t2).effects(count2) {
        count2.set(counter2.get)
        counter2.update(_ + 1)
      }
      reaction(next).effects(one.history)(setMode(one))
    }

  /** `BanksModalStateReset`: two banks of two modal reactors. */
  final class BanksStateResetMain extends Reactor:
    private val stepper = timerNamed("stepper", 1000.ms, Some(1000.ms))
    val reset1: Bank[StateReset] = bankNamed("reset1", 2)(_ => StateReset(auto = false))
    val reset2: Bank[StateReset] = bankNamed("reset2", 2)(_ => StateReset(auto = true))
    reaction(stepper).effects(reset1.ports(_.next))(reset1.members.foreach(_.next.set(true)))
    reaction(stepper).effects(reset2.ports(_.next))(reset2.members.foreach(_.next.set(true)))

  /** `concurrent/ModesWithWatchdog`: the watchdog (outside the modes) expires in `Primary`. */
  final class Arbitrator extends Reactor:
    val in1: Input[Double] = inputNamed("in1", "Double")
    val in2: Input[Double] = inputNamed("in2", "Double")
    val expired: Output[Int] = outputNamed("expired", "Int")
    private val handled = stateNamed[Int]("handled", () => 0, false, "Int", "0")
    private val watcher = watchdogNamed("watcher", 100.ms)(handled.update(_ + 1))
    private val primary = modeNamed("Primary", initial = true)
    private val backup = modeNamed("Backup", initial = false)
    inMode(primary) {
      reaction(in1).named("primary_in1").effects(watcher)(watcher.start())
      reaction(watcher).named("primary_watcher").effects(backup.reset, expired) {
        expired.set(handled.get)
        setMode(backup)
      }
    }
    inMode(backup) {
      reaction(in2).named("backup_in2").effects(watcher)(watcher.start())
    }

  final class WatchdogMain extends Reactor:
    private val t = timerNamed("t", Duration.Zero, Some(100.ms))
    val m: Arbitrator = childNamed("m", Arbitrator())
    reaction(t).effects(m.in1, m.in2) {
      m.in1.set(0.0)
      m.in2.set(0.0)
    }

  /** The programs by LF file name, with the run configuration of the LF target. */
  val programs: Map[String, (() => Reactor, RunConfig)] =
    def fast(d: Duration, keepalive: Boolean = false) =
      RunConfig(fast = true, timeout = Some(d), keepalive = keepalive)
    Map(
      "MultipleOutputFeeder_2Connections" -> (() => FeederMain(viaReaction = false), fast(2000.ms)),
      "MultipleOutputFeeder_ReactionConnections" -> (
        () => FeederMain(viaReaction = true),
        fast(2000.ms)
      ),
      "ModalStartupShutdown" -> (() => StartupShutdownMain(), fast(3000.ms)),
      "ModalAfter" -> (() => AfterMain(), fast(4000.ms)),
      "ModalCycleBreaker" -> (() => CycleBreakerMain(), fast(1000.ms)),
      "ModalMultiport" -> (() => MultiportMain(2, 1), fast(1.ms)),
      "ModalMultiportBank" -> (() => MultiportMain(4, 2), fast(1.ms)),
      "BanksModalStateReset" -> (() => BanksStateResetMain(), fast(4000.ms)),
      "ModesWithWatchdog" -> (() => WatchdogMain(), fast(1000.ms, keepalive = true))
    )
