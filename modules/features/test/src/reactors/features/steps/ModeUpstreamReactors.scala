package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors ported from the LF modal tests for features/010 (capture-checked, safe mode). */
object ModeUpstreamReactors:

  /** `Counter` of `modal_models`: timer `t(0, period)` writes `curval++` (`reset state`). */
  final class Counter(period: Duration, resetState: Boolean = true) extends Reactor:
    type S <: Rec { val curval: Int; def withCurval(v: Int): S }
    def initial: S = Rec.of[S](curval = 0)
    override def onReset: S -> S = if resetState then _.withCurval(0) else s => s
    val value: Output[Int] = Output[Int]
    private val t: Timer = Timer(Duration.Zero, period)
    override def outputs = Vector(value)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(value) { (s, _) =>
        (s.withCurval(s.curval + 1), value := s.curval)
      }
    )

  private def nothing[S](on: TriggerRef^, mode: Mode[?]^, name: String): Reaction[S] =
    Reaction[S].on(on).inMode(mode).named(name)((s, _) => (s, Effects.none))

  /** A reaction of `mode` to `next` that enters `to`. */
  private def switchOn[S](next: Input[Boolean], mode: Mode[?], to: ModeTransition): Reaction[S] =
    Reaction[S].on(next).effects(to).inMode(mode)((s, _) =>
      (s, to.effect)
    )

  /** `MultipleOutputFeeder_2Connections` (`viaReaction = false`) and
    * `MultipleOutputFeeder_ReactionConnections` (`true`): both modes feed `count`.
    */
  final class Feeder(viaReaction: Boolean) extends Stateless:
    val next: Input[Boolean] = Input[Boolean]
    val count: Output[Int] = Output[Int]
    private val one: Mode[Rec] = Mode.named[Rec]("One", initial = true)
    private val two: Mode[Rec] = Mode.named[Rec]("Two", initial = false)
    val counter1R: Counter = Counter(250.ms)
    val counter1: Child.One[Counter] = Child(counter1R, mode = Some(one))
    val counter2R: Counter = Counter(100.ms)
    val counter2: Child.One[Counter] = Child(counter2R, mode = Some(two))
    override def inputs = Vector(next)
    override def outputs = Vector(count)
    override def modes = Vector(one, two)
    override def children = Vector(counter1, counter2)
    override def connections =
      Vector((counter1R.value ~> count).within(one)) ++
        Vector((counter2R.value ~> count).within(two)).filter(_ => !viaReaction)
    override def reactions =
      Vector(switchOn[S](next, one, two.reset)) ++
        Vector(
          Reaction[S].on(counter2R.value).effects(count).inMode(two) {
            (s, v) => (s, count := v.get(counter2R.value) * 10)
          }
        ).filter(_ => viaReaction) ++
        Vector(switchOn[S](next, two, one.history))

  final class FeederMain(viaReaction: Boolean) extends Stateless:
    val seen: Output[Int] = Output[Int]
    private val stepper: Timer = Timer(500.ms, 500.ms)
    val mR: Feeder = Feeder(viaReaction)
    val m: Child.One[Feeder] = Child(mR)
    override def outputs = Vector(seen)
    override def timers = Vector(stepper)
    override def children = Vector(m)
    override def reactions = Vector(
      Reaction[S].on(stepper).effects(mR.next)((s, _) =>
        (s, mR.next := true)
      ),
      Reaction[S].on(mR.count).effects(seen)((s, v) =>
        (s, seen := v.get(mR.count))
      )
    )

  /** `MultipleOutputFeeder` variants that LF rejects: a second source of `count` outside modes
    * (`where = "outside"`), or both sources in mode `One` (`"same mode"`).
    */
  final class FeederClash(where: String, second: String) extends Stateless:
    val next: Input[Boolean] = Input[Boolean]
    val count: Output[Int] = Output[Int]
    private val one: Mode[Rec] = Mode.named[Rec]("One", initial = true)
    private val two: Mode[Rec] = Mode.named[Rec]("Two", initial = false)
    val counter1R: Counter = Counter(250.ms)
    val counter1: Child.One[Counter] = Child(counter1R, mode = Some(one))
    // The second source: in mode `One` or outside the modes.
    private val sameMode = where == "same mode"
    val counter2R: Counter = Counter(100.ms)
    val counter2: Child.One[Counter] = Child(counter2R, mode = if sameMode then Some(one) else None)
    private val byReaction = second == "reaction"
    private def feedConnection: Vector[Connection] =
      if byReaction then Vector.empty
      else
        val c = counter2R.value ~> count
        Vector(if sameMode then c.within(one) else c)
    private def feedReaction: Vector[Reaction[S]] =
      if !byReaction then Vector.empty
      else
        val b = Reaction[S].on(counter2R.value).effects(count)
        Vector((if sameMode then b.inMode(one) else b)((s, v) => (s, count := v.get(counter2R.value))))
    private val outside = where == "outside"
    override def inputs = Vector(next)
    override def outputs = Vector(count)
    override def modes = Vector(one, two)
    override def children = Vector(counter1, counter2)
    override def connections = Vector((counter1R.value ~> count).within(one)) ++ feedConnection
    override def reactions =
      (if outside then Vector.empty else feedReaction) ++
        Vector(switchOn[S](next, one, two.reset), switchOn[S](next, two, one.history)) ++
        (if outside then feedReaction else Vector.empty)

  final class FeederClashMain(where: String, second: String) extends Stateless:
    val mR: FeederClash = FeederClash(where, second)
    val m: Child.One[FeederClash] = Child(mR)
    override def children = Vector(m)

  /** `ModalStartupShutdown`: startup, reset and shutdown in modes; `Four` re-enters itself.
    * Reactions that only switch are named `switch_*`.
    */
  final class StartupShutdown extends Stateless:
    val next: Input[Boolean] = Input[Boolean]
    private val one: Mode[Rec] = Mode.named[Rec]("One", initial = true)
    private val two: Mode[Rec] = Mode.named[Rec]("Two", initial = false)
    private val three: Mode[Rec] = Mode.named[Rec]("Three", initial = false)
    private val four: Mode[Rec] = Mode.named[Rec]("Four", initial = false)
    private val five: Mode[Rec] = Mode.named[Rec]("Five", initial = false)
    override def inputs = Vector(next)
    override def modes = Vector(one, two, three, four, five)
    override def reactions = Vector(
      nothing[S](startup, one, "startup1"),
      switchOn[S](next, one, two.reset).named("switch_1_2"),
      nothing[S](startup, two, "startup2"),
      switchOn[S](next, two, three.reset).named("switch_2_3"),
      nothing[S](shutdown, two, "shutdown2"),
      switchOn[S](next, three, four.reset).named("switch_3_4"),
      nothing[S](shutdown, three, "shutdown3"),
      nothing[S](startup, four, "startup4"),
      nothing[S](reset, four, "reset4"),
      switchOn[S](next, four, four.reset).named("switch_4_4"),
      nothing[S](shutdown, four, "shutdown4"),
      // Unreachable.
      nothing[S](startup, five, "startup5"),
      nothing[S](reset, five, "reset5"),
      nothing[S](shutdown, five, "shutdown5")
    )

  final class StartupShutdownMain extends Stateless:
    private val stepper: Timer = Timer(500.ms, 500.ms)
    val mR: StartupShutdown = StartupShutdown()
    val m: Child.One[StartupShutdown] = Child(mR)
    override def timers = Vector(stepper)
    override def children = Vector(m)
    override def reactions = Vector(
      Reaction[S].on(stepper).effects(mR.next)((s, _) =>
        (s, mR.next := true)
      )
    )

  /** `Producer` of `ModalAfter`: timer `t(0, 750 ms)`. */
  final class Producer extends Stateless:
    val product: Output[Int] = Output[Int]
    private val t: Timer = Timer(Duration.Zero, 750.ms)
    override def outputs = Vector(product)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(product)((s, _) => (s, product := 1))
    )

  final class Consumer extends Stateless:
    val product: Input[Int] = Input[Int]
    val report: Output[Int] = Output[Int]
    override def inputs = Vector(product)
    override def outputs = Vector(report)
    override def reactions = Vector(
      Reaction[S].on(product).effects(report)((s, _) => (s, report := 1))
    )

  /** `ModalAfter`: a connection `after 500 ms` inside each mode. */
  final class After extends Stateless:
    val next: Input[Boolean] = Input[Boolean]
    private val one: Mode[Rec] = Mode.named[Rec]("One", initial = true)
    private val two: Mode[Rec] = Mode.named[Rec]("Two", initial = false)
    val producer1R: Producer = Producer()
    val producer1: Child.One[Producer] = Child(producer1R, mode = Some(one))
    val consumer1R: Consumer = Consumer()
    val consumer1: Child.One[Consumer] = Child(consumer1R, mode = Some(one))
    val producer2R: Producer = Producer()
    val producer2: Child.One[Producer] = Child(producer2R, mode = Some(two))
    val consumer2R: Consumer = Consumer()
    val consumer2: Child.One[Consumer] = Child(consumer2R, mode = Some(two))
    override def inputs = Vector(next)
    override def modes = Vector(one, two)
    override def children = Vector(producer1, consumer1, producer2, consumer2)
    override def connections = Vector(
      (producer1R.product ~> consumer1R.product).after(500.ms).within(one),
      (producer2R.product ~> consumer2R.product).after(500.ms).within(two)
    )
    override def reactions =
      Vector(switchOn[S](next, one, two.reset), switchOn[S](next, two, one.history))

  final class AfterMain extends Stateless:
    private val stepper: Timer = Timer(1000.ms, 1000.ms)
    val mR: After = After()
    val m: Child.One[After] = Child(mR)
    override def timers = Vector(stepper)
    override def children = Vector(m)
    override def reactions = Vector(
      Reaction[S].on(stepper).effects(mR.next)((s, _) =>
        (s, mR.next := true)
      )
    )

  /** `ModalCycleBreaker`: `out -> in2` outside; `reaction(in2)` of mode `Two` is declared before
    * `reaction(in1) -> out` of mode `One`. Without modes this is a causality loop.
    */
  final class CycleBreaker extends Stateless:
    val in1: Input[Int] = Input[Int]
    val in2: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    private val two: Mode[Rec] = Mode.named[Rec]("Two", initial = false)
    private val one: Mode[Rec] = Mode.named[Rec]("One", initial = true)
    private val w = Timer.named("wait", 150.ms, Some(1000.ms), mode = Some(two))
    override def inputs = Vector(in1, in2)
    override def outputs = Vector(out)
    override def modes = Vector(two, one)
    override def timers = Vector(w)
    override def reactions = Vector(
      Reaction[S].on(in2).inMode(two)((s, _) => (s, Effects.none)),
      Reaction[S].on(w).effects(one.reset).inMode(two)((s, _) =>
        (s, one.reset.effect)
      ),
      Reaction[S].on(in1).effects(out).inMode(one)((s, v) =>
        (s, out := v.get(in1))
      ),
      Reaction[S].on(in1).effects(two.reset).inMode(one)((s, v) =>
        (s, Effects.when(v.get(in1) % 5 == 4)(two.reset.effect))
      )
    )

  final class CycleBreakerMain extends Stateless:
    val seen: Output[Int] = Output[Int]
    val counterR: Counter = Counter(100.ms, resetState = false)
    val counter: Child.One[Counter] = Child(counterR)
    val mR: CycleBreaker = CycleBreaker()
    val m: Child.One[CycleBreaker] = Child(mR)
    override def outputs = Vector(seen)
    override def children = Vector(counter, m)
    override def connections = Vector(counterR.value ~> mR.in1, mR.out ~> mR.in2)
    override def reactions = Vector(
      Reaction[S].on(mR.out).effects(seen)((s, v) =>
        (s, seen := v.get(mR.out))
      )
    )

  /** `Destination` of `ModalMultiport`: echoes each present channel. */
  final class Destination(n: Int) extends Stateless:
    val req: MultiPort[Int] = MultiPort.named[Int]("req", "Int", isInput = true, n, n.toString)
    val rsp: MultiPort[Int] = MultiPort.named[Int]("rsp", "Int", isInput = false, n, n.toString)
    override def inputs = Vector(req)
    override def outputs = Vector(rsp)
    override def reactions = Vector(
      Reaction[S].on(req).effects(rsp) { (s, v) =>
        (s, Effects.all(req.channels.indices.flatMap(i => v(req(i)).map(x => rsp(i) := x))))
      }
    )

  /** `Source` of `ModalMultiport`: writes `i` on channel `i` every 1 ms; `got` lists the replies.
    */
  final class Source(n: Int) extends Stateless:
    val req: MultiPort[Int] = MultiPort.named[Int]("req", "Int", isInput = false, n, n.toString)
    val rsp: MultiPort[Int] = MultiPort.named[Int]("rsp", "Int", isInput = true, n, n.toString)
    val got: Output[String] = Output[String]
    private val t: Timer = Timer(Duration.Zero, 1.ms)
    override def inputs = Vector(rsp)
    override def outputs = Vector(req, got)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(req) { (s, _) =>
        (s, Effects.all((0 until n).map(i => req(i) := i)))
      },
      Reaction[S].on(rsp).effects(got) { (s, v) =>
        (s, got := v.values(rsp).map(_.fold("-")(_.toString)).mkString(", "))
      }
    )

  /** `ModalStateReset` (`auto = false`: `reaction(reset)` resets the counters) and
    * `ModalStateResetAuto` (`auto = true`: `reset state`).
    */
  // Footprints of `StateReset`: each reaction uses one counter.
  type Counter0[S] = Rec { val counter0: Int; def withCounter0(v: Int): S }
  type Counter1[S] = Rec { val counter1: Int; def withCounter1(v: Int): S }
  type Counter2[S] = Rec { val counter2: Int; def withCounter2(v: Int): S }

  final class StateReset(auto: Boolean) extends Reactor:
    type S <: Rec {
      val counter0: Int; val counter1: Int; val counter2: Int
      def withCounter0(v: Int): S; def withCounter1(v: Int): S; def withCounter2(v: Int): S
    }
    def initial: S = Rec.of[S](counter0 = 0, counter1 = 0, counter2 = -2)
    val next: Input[Boolean] = Input[Boolean]
    val count0: Output[Int] = Output[Int]
    val count1: Output[Int] = Output[Int]
    val count2: Output[Int] = Output[Int]
    private val one =
      Mode.named[S]("One", initial = true, if auto then _.withCounter1(0) else s => s)
    private val two =
      Mode.named[S]("Two", initial = false, if auto then _.withCounter2(-2) else s => s)
    private val t1 = Timer.named("T1", Duration.Zero, Some(250.ms), mode = Some(one))
    private val t2 = Timer.named("T2", Duration.Zero, Some(250.ms), mode = Some(two))
    override def inputs = Vector(next)
    override def outputs = Vector(count0, count1, count2)
    override def modes = Vector(one, two)
    override def timers = Vector(t1, t2)
    override def reactions =
      Vector(
        Reaction[S].on(next).effects(count0).state[Counter0] { (s, _) =>
          (s.withCounter0(s.counter0 + 1), count0 := s.counter0)
        }
      ) ++ Vector(
        Reaction[S].on(reset).inMode(one).state[Counter1]((s, _) =>
          (s.withCounter1(0), Effects.none)
        )
      ).filter(_ => !auto) ++ Vector(
        Reaction[S].on(t1).effects(count1).inMode(one).state[Counter1] { (s, _) =>
          (s.withCounter1(s.counter1 + 1), count1 := s.counter1)
        },
        switchOn[S](next, one, two.reset)
      ) ++ Vector(
        Reaction[S].on(reset).inMode(two).state[Counter2]((s, _) =>
          (s.withCounter2(-2), Effects.none)
        )
      ).filter(_ => !auto) ++ Vector(
        Reaction[S].on(t2).effects(count2).inMode(two).state[Counter2] { (s, _) =>
          (s.withCounter2(s.counter2 + 1), count2 := s.counter2)
        },
        switchOn[S](next, two, one.history)
      )

  /** `concurrent/ModesWithWatchdog`: the watchdog (outside the modes) expires in `Primary`. */
  final class Arbitrator extends Reactor:
    type S <: Rec { val handled: Int; def withHandled(v: Int): S }
    def initial: S = Rec.of[S](handled = 0)
    val in1: Input[Double] = Input[Double]
    val in2: Input[Double] = Input[Double]
    val expired: Output[Int] = Output[Int]
    private val watcher =
      Watchdog(100.ms).handler[S]((s, _) => (s.withHandled(s.handled + 1), Effects.none))
    private val primary = Mode.named[S]("Primary", initial = true)
    private val backup = Mode.named[S]("Backup", initial = false)
    override def inputs = Vector(in1, in2)
    override def outputs = Vector(expired)
    override def watchdogs = Vector(watcher)
    override def modes = Vector(primary, backup)
    override def reactions = Vector(
      Reaction[S].on(in1).effects(watcher).inMode(primary) { (s, _) =>
        (s, watcher.started())
      }.named("primary_in1"),
      Reaction[S].on(watcher).effects(backup.reset, expired).inMode(primary) { (s, _) =>
        (s, (expired := s.handled) ++ backup.reset.effect)
      }.named("primary_watcher"),
      Reaction[S].on(in2).effects(watcher).inMode(backup) { (s, _) =>
        (s, watcher.started())
      }.named("backup_in2")
    )

  final class WatchdogMain extends Stateless:
    private val t: Timer = Timer(Duration.Zero, 100.ms)
    val mR: Arbitrator = Arbitrator()
    val m: Child.One[Arbitrator] = Child(mR)
    override def timers = Vector(t)
    override def children = Vector(m)
    override def reactions = Vector(
      Reaction[S].on(t).effects(mR.in1, mR.in2) { (s, _) =>
        (s, (mR.in1 := 0.0) ++ (mR.in2 := 0.0))
      }
    )

  /** A destination of [[Selector]] (a child or a bank) and its connections, within its mode. */
  final case class Route(child: Child[?]^{}, connections: Vector[Connection])

  private def pureView(c: Child[?]^): Child[?]^{} = Elements.map(Vector(()))(_ => c)(0)

  /** The destination `name` of mode `m`: one child (`bank == 1`) or a bank of `bank` members. */
  def route(
      name: String,
      m: Mode[Rec]^,
      n: Int,
      bank: Int,
      inReq: MultiPort[Int]^,
      outRsp: MultiPort[Int]^
  ): Route =
    // `Route` is data: it keeps the child as a pure view.
    if bank == 1 then
      val dR: Destination = Destination(n)
      val d: Child[?] = Child.named(name, dR, mode = Some(m))
      Route(pureView(d), Vector(inReq ~> dR.req, dR.rsp ~> outRsp).map(_.within(m)))
    else
      val b: Bank[Destination] = Bank.named(name, bank, mode = Some(m))(_ => Destination(n / bank))
      Route(pureView(b), Vector(inReq ~> b.ports(_.req), b.ports(_.rsp) ~> outRsp).map(_.within(m)))

  /** `Selector` of `ModalMultiport` (`bank = 1`) and `ModalMultiportBank` (`bank = 2`): each mode
    * routes the multiport through its own destination (bank); startup switches to `DST_2`.
    */
  final class Selector(n: Int, bank: Int) extends Stateless:
    val inReq: MultiPort[Int] = MultiPort.named[Int]("in_req", "Int", isInput = true, n, n.toString)
    val outRsp: MultiPort[Int] =
      MultiPort.named[Int]("out_rsp", "Int", isInput = false, n, n.toString)
    private val dst1Mode: Mode[Rec] = Mode.named[Rec]("DST_1", initial = true)
    private val dst2Mode: Mode[Rec] = Mode.named[Rec]("DST_2", initial = false)
    private val route1: Route = route("dst1", dst1Mode, n, bank, inReq, outRsp)
    private val route2: Route = route("dst2", dst2Mode, n, bank, inReq, outRsp)
    override def inputs = Vector(inReq)
    override def outputs = Vector(outRsp)
    override def modes = Vector(dst1Mode, dst2Mode)
    override def children = Vector(route1.child, route2.child)
    override def connections = route1.connections ++ route2.connections
    override def reactions = Vector(
      Reaction[S].on(startup).effects(dst2Mode.reset).inMode(dst1Mode) { (s, _) =>
        (s, dst2Mode.reset.effect)
      }
    )

  final class MultiportMain(n: Int, bank: Int) extends Stateless:
    val srcR: Source = new Source(n)
    val src: Child.One[Source] = Child(srcR)
    val selR: Selector = Selector(n, bank)
    val sel: Child.One[Selector] = Child(selR)
    override def children = Vector(src, sel)
    override def connections = Vector(srcR.req ~> selR.inReq, selR.outRsp ~> srcR.rsp)

  /** `BanksModalStateReset`: two banks of two modal reactors. */
  final class BanksStateResetMain extends Stateless:
    private val stepper: Timer = Timer(1000.ms, 1000.ms)
    val reset1: Bank[StateReset] = Bank(2)(_ => StateReset(auto = false))
    val reset2: Bank[StateReset] = Bank(2)(_ => StateReset(auto = true))
    val next1: BankPorts[Boolean] = reset1.ports(_.next)
    val next2: BankPorts[Boolean] = reset2.ports(_.next)
    override def timers = Vector(stepper)
    override def children = Vector(reset1, reset2)
    override def reactions = Vector(
      Reaction[S].on(stepper).effects(next1) { (s, _) =>
        (s, Effects.all(next1.channels.map(_ := true)))
      },
      Reaction[S].on(stepper).effects(next2) { (s, _) =>
        (s, Effects.all(next2.channels.map(_ := true)))
      }
    )
