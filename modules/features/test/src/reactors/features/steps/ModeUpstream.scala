package reactors.features.steps

import reactors.*

/** Programs ported from the LF test suite (`test/C/src/modal_models`, `concurrent`). Names follow
  * the LF files; the trace checks of `TraceTesting` become port values in the scenarios.
  */
object ModeUpstream:

  /** `Counter` of `modal_models`: timer `t(0, period)` writes `curval++` (`reset state`). */
  final class Counter(period: Duration, resetState: Boolean = true) extends Reactor:
    type S <: Rec { val curval: Int; def withCurval(v: Int): S }
    def initial: S = Rec.of[S](curval = 0)
    override def onReset: S => S = if resetState then _.withCurval(0) else s => s
    val value = Output[Int]
    private val t = Timer(Duration.Zero, period)
    override def outputs = Vector(value)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(value)) { (s, _) =>
        (s.withCurval(s.curval + 1), value := s.curval)
      }
    )

  private def nothing[S](on: TriggerRef, mode: Option[Mode[?]], name: String): Reaction[S] =
    Reaction[S](on = Vector(on), mode = mode)((s, _) => (s, Effects.none)).named(name)

  /** A reaction of `mode` to `next` that enters `to`. */
  private def switchOn[S](next: Input[Boolean], mode: Mode[?], to: ModeTransition): Reaction[S] =
    Reaction[S](on = Vector(next), effects = Vector(to), mode = Some(mode))((s, _) =>
      (s, to.effect)
    )

  /** `MultipleOutputFeeder_2Connections` (`viaReaction = false`) and
    * `MultipleOutputFeeder_ReactionConnections` (`true`): both modes feed `count`.
    */
  final class Feeder(viaReaction: Boolean) extends Stateless:
    val next = Input[Boolean]
    val count = Output[Int]
    private val one = Mode.named[Rec]("One", initial = true)
    private val two = Mode.named[Rec]("Two", initial = false)
    val counter1 = Child(Counter(250.ms), mode = Some(one))
    val counter2 = Child(Counter(100.ms), mode = Some(two))
    override def inputs = Vector(next)
    override def outputs = Vector(count)
    override def modes = Vector(one, two)
    override def children = Vector(counter1, counter2)
    override def connections =
      Vector((counter1(_.value) ~> count).within(one)) ++
        Vector((counter2(_.value) ~> count).within(two)).filter(_ => !viaReaction)
    override def reactions =
      Vector(switchOn[S](next, one, two.reset)) ++
        Vector(
          Reaction[S](on = Vector(counter2(_.value)), effects = Vector(count), mode = Some(two)) {
            (s, v) => (s, count := v.get(counter2(_.value)) * 10)
          }
        ).filter(_ => viaReaction) ++
        Vector(switchOn[S](next, two, one.history))

  final class FeederMain(viaReaction: Boolean) extends Stateless:
    val seen = Output[Int]
    private val stepper = Timer(500.ms, 500.ms)
    val m = Child(Feeder(viaReaction))
    override def outputs = Vector(seen)
    override def timers = Vector(stepper)
    override def children = Vector(m)
    override def reactions = Vector(
      Reaction[S](on = Vector(stepper), effects = Vector(m(_.next)))((s, _) =>
        (s, m(_.next) := true)
      ),
      Reaction[S](on = Vector(m(_.count)), effects = Vector(seen))((s, v) =>
        (s, seen := v.get(m(_.count)))
      )
    )

  /** `MultipleOutputFeeder` variants that LF rejects: a second source of `count` outside modes
    * (`where = "outside"`), or both sources in mode `One` (`"same mode"`).
    */
  final class FeederClash(where: String, second: String) extends Stateless:
    val next = Input[Boolean]
    val count = Output[Int]
    private val one = Mode.named[Rec]("One", initial = true)
    private val two = Mode.named[Rec]("Two", initial = false)
    val counter1 = Child(Counter(250.ms), mode = Some(one))
    // The second source: in mode `One` or outside the modes.
    private val secondMode = Option.when(where == "same mode")(one)
    val counter2 = Child(Counter(100.ms), mode = secondMode)
    private val byReaction = second == "reaction"
    private def feedConnection: Vector[Connection] =
      if byReaction then Vector.empty
      else
        val c = counter2(_.value) ~> count
        Vector(secondMode.fold(c)(c.within))
    private def feedReaction: Vector[Reaction[S]] =
      if !byReaction then Vector.empty
      else
        Vector(
          Reaction[S](on = Vector(counter2(_.value)), effects = Vector(count), mode = secondMode) {
            (s, v) => (s, count := v.get(counter2(_.value)))
          }
        )
    private val outside = where == "outside"
    override def inputs = Vector(next)
    override def outputs = Vector(count)
    override def modes = Vector(one, two)
    override def children = Vector(counter1, counter2)
    override def connections = Vector((counter1(_.value) ~> count).within(one)) ++ feedConnection
    override def reactions =
      (if outside then Vector.empty else feedReaction) ++
        Vector(switchOn[S](next, one, two.reset), switchOn[S](next, two, one.history)) ++
        (if outside then feedReaction else Vector.empty)

  final class FeederClashMain(where: String, second: String) extends Stateless:
    val m = Child(FeederClash(where, second))
    override def children = Vector(m)

  /** `ModalStartupShutdown`: startup, reset and shutdown in modes; `Four` re-enters itself.
    * Reactions that only switch are named `switch_*`.
    */
  final class StartupShutdown extends Stateless:
    val next = Input[Boolean]
    private val one = Mode.named[Rec]("One", initial = true)
    private val two = Mode.named[Rec]("Two", initial = false)
    private val three = Mode.named[Rec]("Three", initial = false)
    private val four = Mode.named[Rec]("Four", initial = false)
    private val five = Mode.named[Rec]("Five", initial = false)
    override def inputs = Vector(next)
    override def modes = Vector(one, two, three, four, five)
    override def reactions = Vector(
      nothing[S](startup, Some(one), "startup1"),
      switchOn[S](next, one, two.reset).named("switch_1_2"),
      nothing[S](startup, Some(two), "startup2"),
      switchOn[S](next, two, three.reset).named("switch_2_3"),
      nothing[S](shutdown, Some(two), "shutdown2"),
      switchOn[S](next, three, four.reset).named("switch_3_4"),
      nothing[S](shutdown, Some(three), "shutdown3"),
      nothing[S](startup, Some(four), "startup4"),
      nothing[S](reset, Some(four), "reset4"),
      switchOn[S](next, four, four.reset).named("switch_4_4"),
      nothing[S](shutdown, Some(four), "shutdown4"),
      // Unreachable.
      nothing[S](startup, Some(five), "startup5"),
      nothing[S](reset, Some(five), "reset5"),
      nothing[S](shutdown, Some(five), "shutdown5")
    )

  final class StartupShutdownMain extends Stateless:
    private val stepper = Timer(500.ms, 500.ms)
    val m = Child(StartupShutdown())
    override def timers = Vector(stepper)
    override def children = Vector(m)
    override def reactions = Vector(
      Reaction[S](on = Vector(stepper), effects = Vector(m(_.next)))((s, _) =>
        (s, m(_.next) := true)
      )
    )

  /** `Producer` of `ModalAfter`: timer `t(0, 750 ms)`. */
  final class Producer extends Stateless:
    val product = Output[Int]
    private val t = Timer(Duration.Zero, 750.ms)
    override def outputs = Vector(product)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(product))((s, _) => (s, product := 1))
    )

  final class Consumer extends Stateless:
    val product = Input[Int]
    val report = Output[Int]
    override def inputs = Vector(product)
    override def outputs = Vector(report)
    override def reactions = Vector(
      Reaction[S](on = Vector(product), effects = Vector(report))((s, _) => (s, report := 1))
    )

  /** `ModalAfter`: a connection `after 500 ms` inside each mode. */
  final class After extends Stateless:
    val next = Input[Boolean]
    private val one = Mode.named[Rec]("One", initial = true)
    private val two = Mode.named[Rec]("Two", initial = false)
    val producer1 = Child(Producer(), mode = Some(one))
    val consumer1 = Child(Consumer(), mode = Some(one))
    val producer2 = Child(Producer(), mode = Some(two))
    val consumer2 = Child(Consumer(), mode = Some(two))
    override def inputs = Vector(next)
    override def modes = Vector(one, two)
    override def children = Vector(producer1, consumer1, producer2, consumer2)
    override def connections = Vector(
      (producer1(_.product) ~> consumer1(_.product)).after(500.ms).within(one),
      (producer2(_.product) ~> consumer2(_.product)).after(500.ms).within(two)
    )
    override def reactions =
      Vector(switchOn[S](next, one, two.reset), switchOn[S](next, two, one.history))

  final class AfterMain extends Stateless:
    private val stepper = Timer(1000.ms, 1000.ms)
    val m = Child(After())
    override def timers = Vector(stepper)
    override def children = Vector(m)
    override def reactions = Vector(
      Reaction[S](on = Vector(stepper), effects = Vector(m(_.next)))((s, _) =>
        (s, m(_.next) := true)
      )
    )

  /** `ModalCycleBreaker`: `out -> in2` outside; `reaction(in2)` of mode `Two` is declared before
    * `reaction(in1) -> out` of mode `One`. Without modes this is a causality loop.
    */
  final class CycleBreaker extends Stateless:
    val in1 = Input[Int]
    val in2 = Input[Int]
    val out = Output[Int]
    private val two = Mode.named[Rec]("Two", initial = false)
    private val one = Mode.named[Rec]("One", initial = true)
    private val w = Timer.named("wait", 150.ms, Some(1000.ms), mode = Some(two))
    override def inputs = Vector(in1, in2)
    override def outputs = Vector(out)
    override def modes = Vector(two, one)
    override def timers = Vector(w)
    override def reactions = Vector(
      Reaction[S](on = Vector(in2), mode = Some(two))((s, _) => (s, Effects.none)),
      Reaction[S](on = Vector(w), effects = Vector(one.reset), mode = Some(two))((s, _) =>
        (s, one.reset.effect)
      ),
      Reaction[S](on = Vector(in1), effects = Vector(out), mode = Some(one))((s, v) =>
        (s, out := v.get(in1))
      ),
      Reaction[S](on = Vector(in1), effects = Vector(two.reset), mode = Some(one))((s, v) =>
        (s, Effects.when(v.get(in1) % 5 == 4)(two.reset.effect))
      )
    )

  final class CycleBreakerMain extends Stateless:
    val seen = Output[Int]
    val counter = Child(Counter(100.ms, resetState = false))
    val m = Child(CycleBreaker())
    override def outputs = Vector(seen)
    override def children = Vector(counter, m)
    override def connections = Vector(counter(_.value) ~> m(_.in1), m(_.out) ~> m(_.in2))
    override def reactions = Vector(
      Reaction[S](on = Vector(m(_.out)), effects = Vector(seen))((s, v) =>
        (s, seen := v.get(m(_.out)))
      )
    )

  /** `Destination` of `ModalMultiport`: echoes each present channel. */
  final class Destination(n: Int) extends Stateless:
    val req = MultiPort.named[Int]("req", "Int", isInput = true, n, n.toString)
    val rsp = MultiPort.named[Int]("rsp", "Int", isInput = false, n, n.toString)
    override def inputs = Vector(req)
    override def outputs = Vector(rsp)
    override def reactions = Vector(
      Reaction[S](on = Vector(req), effects = Vector(rsp)) { (s, v) =>
        (s, Effects.all(req.channels.indices.flatMap(i => v(req(i)).map(x => rsp(i) := x))))
      }
    )

  /** `Source` of `ModalMultiport`: writes `i` on channel `i` every 1 ms; `got` lists the replies.
    */
  final class Source(n: Int) extends Stateless:
    val req = MultiPort.named[Int]("req", "Int", isInput = false, n, n.toString)
    val rsp = MultiPort.named[Int]("rsp", "Int", isInput = true, n, n.toString)
    val got = Output[String]
    private val t = Timer(Duration.Zero, 1.ms)
    override def inputs = Vector(rsp)
    override def outputs = Vector(req, got)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(req)) { (s, _) =>
        (s, Effects.all((0 until n).map(i => req(i) := i)))
      },
      Reaction[S](on = Vector(rsp), effects = Vector(got)) { (s, v) =>
        (s, got := v.values(rsp).map(_.fold("-")(_.toString)).mkString(", "))
      }
    )

  /** `Selector` of `ModalMultiport` (`bank = 1`) and `ModalMultiportBank` (`bank = 2`): each mode
    * routes the multiport through its own destination (bank); startup switches to `DST_2`.
    */
  final class Selector(n: Int, bank: Int) extends Stateless:
    val inReq = MultiPort.named[Int]("in_req", "Int", isInput = true, n, n.toString)
    val outRsp = MultiPort.named[Int]("out_rsp", "Int", isInput = false, n, n.toString)
    private val dst1Mode = Mode.named[Rec]("DST_1", initial = true)
    private val dst2Mode = Mode.named[Rec]("DST_2", initial = false)

    /** The destination (bank) of mode `m` and its connections. */
    private def route(name: String, m: Mode[Rec]): (Child[Reactor], Vector[Connection]) =
      if bank == 1 then
        val d = Child.named(name, Destination(n), mode = Some(m))
        (d, Vector(inReq ~> d(_.req), d(_.rsp) ~> outRsp).map(_.within(m)))
      else
        val b = Bank.named(name, bank, mode = Some(m))(_ => Destination(n / bank))
        (b, Vector(inReq ~> b.ports(_.req), b.ports(_.rsp) ~> outRsp).map(_.within(m)))
    private val routes = Vector(route("dst1", dst1Mode), route("dst2", dst2Mode))
    override def inputs = Vector(inReq)
    override def outputs = Vector(outRsp)
    override def modes = Vector(dst1Mode, dst2Mode)
    override def children = routes.map(_._1)
    override def connections = routes.flatMap(_._2)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(dst2Mode.reset), mode = Some(dst1Mode)) {
        (s, _) => (s, dst2Mode.reset.effect)
      }
    )

  final class MultiportMain(n: Int, bank: Int) extends Stateless:
    val src = Child(new Source(n))
    val sel = Child(Selector(n, bank))
    override def children = Vector(src, sel)
    override def connections = Vector(src(_.req) ~> sel(_.inReq), sel(_.outRsp) ~> src(_.rsp))

  /** `ModalStateReset` (`auto = false`: `reaction(reset)` resets the counters) and
    * `ModalStateResetAuto` (`auto = true`: `reset state`).
    */
  final class StateReset(auto: Boolean) extends Reactor:
    type S <: Rec {
      val counter0: Int; val counter1: Int; val counter2: Int
      def withCounter0(v: Int): S; def withCounter1(v: Int): S; def withCounter2(v: Int): S
    }
    def initial: S = Rec.of[S](counter0 = 0, counter1 = 0, counter2 = -2)
    val next = Input[Boolean]
    val count0 = Output[Int]
    val count1 = Output[Int]
    val count2 = Output[Int]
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
        Reaction[S](on = Vector(next), effects = Vector(count0)) { (s, _) =>
          (s.withCounter0(s.counter0 + 1), count0 := s.counter0)
        }
      ) ++ Vector(
        Reaction[S](on = Vector(reset), mode = Some(one))((s, _) =>
          (s.withCounter1(0), Effects.none)
        )
      ).filter(_ => !auto) ++ Vector(
        Reaction[S](on = Vector(t1), effects = Vector(count1), mode = Some(one)) { (s, _) =>
          (s.withCounter1(s.counter1 + 1), count1 := s.counter1)
        },
        switchOn[S](next, one, two.reset)
      ) ++ Vector(
        Reaction[S](on = Vector(reset), mode = Some(two))((s, _) =>
          (s.withCounter2(-2), Effects.none)
        )
      ).filter(_ => !auto) ++ Vector(
        Reaction[S](on = Vector(t2), effects = Vector(count2), mode = Some(two)) { (s, _) =>
          (s.withCounter2(s.counter2 + 1), count2 := s.counter2)
        },
        switchOn[S](next, two, one.history)
      )

  /** `BanksModalStateReset`: two banks of two modal reactors. */
  final class BanksStateResetMain extends Stateless:
    private val stepper = Timer(1000.ms, 1000.ms)
    val reset1 = Bank(2)(_ => StateReset(auto = false))
    val reset2 = Bank(2)(_ => StateReset(auto = true))
    override def timers = Vector(stepper)
    override def children = Vector(reset1, reset2)
    override def reactions = Vector(
      Reaction[S](on = Vector(stepper), effects = Vector(reset1.ports(_.next))) { (s, _) =>
        (s, Effects.all(reset1.members.map(_.next := true)))
      },
      Reaction[S](on = Vector(stepper), effects = Vector(reset2.ports(_.next))) { (s, _) =>
        (s, Effects.all(reset2.members.map(_.next := true)))
      }
    )

  /** `concurrent/ModesWithWatchdog`: the watchdog (outside the modes) expires in `Primary`. */
  final class Arbitrator extends Reactor:
    type S <: Rec { val handled: Int; def withHandled(v: Int): S }
    def initial: S = Rec.of[S](handled = 0)
    val in1 = Input[Double]
    val in2 = Input[Double]
    val expired = Output[Int]
    private val watcher =
      Watchdog(100.ms).onExpiry[S]((s, _) => (s.withHandled(s.handled + 1), Effects.none))
    private val primary = Mode.named[S]("Primary", initial = true)
    private val backup = Mode.named[S]("Backup", initial = false)
    override def inputs = Vector(in1, in2)
    override def outputs = Vector(expired)
    override def watchdogs = Vector(watcher)
    override def modes = Vector(primary, backup)
    override def reactions = Vector(
      Reaction[S](on = Vector(in1), effects = Vector(watcher), mode = Some(primary)) { (s, _) =>
        (s, watcher.started())
      }.named("primary_in1"),
      Reaction[S](
        on = Vector(watcher),
        effects = Vector(backup.reset, expired),
        mode = Some(primary)
      ) { (s, _) =>
        (s, (expired := s.handled) ++ backup.reset.effect)
      }.named("primary_watcher"),
      Reaction[S](on = Vector(in2), effects = Vector(watcher), mode = Some(backup)) { (s, _) =>
        (s, watcher.started())
      }.named("backup_in2")
    )

  final class WatchdogMain extends Stateless:
    private val t = Timer(Duration.Zero, 100.ms)
    val m = Child(Arbitrator())
    override def timers = Vector(t)
    override def children = Vector(m)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(m(_.in1), m(_.in2))) { (s, _) =>
        (s, (m(_.in1) := 0.0) ++ (m(_.in2) := 0.0))
      }
    )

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
