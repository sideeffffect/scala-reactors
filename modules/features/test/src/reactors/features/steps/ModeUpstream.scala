package reactors.features.steps

import reactors.*

/** Programs ported from the LF test suite (`test/C/src/modal_models`, `concurrent`). Names follow
  * the LF files; the trace checks of `TraceTesting` become port values in the scenarios.
  */
object ModeUpstream:
  export ModeUpstreamReactors.*

  // Bank parents stay on the old API, without capture checking (S2-11 in
  // `wiki/scala/capture-checking-compiler-issues.md`): `Selector` (a bank per mode, or one child
  // through a selector), `MultiportMain` (holds it), `BanksStateResetMain`.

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
