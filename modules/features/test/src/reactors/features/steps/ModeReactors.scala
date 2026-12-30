package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

// Reactors of features/010-modes (capture-checked, safe mode). `ModeProbe` builds its modes,
// timers and actions from data: they are pure views (`Elements`), untracked by the compiler.

/** One mode of a [[ModeProbe]]. Its reactions are named `<mode>_<what>`. */
final case class ModeDef(
    name: String,
    initial: Boolean,
    timer: Option[(Duration, Option[Duration])] = None,
    action: Option[Duration] = None,
    resetCounter: Boolean = false,
    builtins: Boolean = false
)

/** At `at`, a reaction of mode `from` sets mode `to`. */
final case class ModeSwitch(at: Duration, from: String, to: String, history: Boolean)

/** A modal reactor built from [[ModeDef]]s. Each mode has a counter in the state; its timer
  * reaction increments it and writes it to `out`; the timer may schedule a mode-local action. Each
  * switch is a reaction of its source mode, triggered by `next` (the indices of the switches due).
  */
final class ModeProbe(defs: Vector[ModeDef], switches: Vector[ModeSwitch]) extends Reactor:
  type S <: Rec { val counts: Map[String, Int]; def withCounts(c: Map[String, Int]): S }
  def initial: S = Rec.of[S](counts = defs.map(_.name -> 0).toMap)
  val next: Input[Vector[Int]] = Input[Vector[Int]]
  val out: Output[String] = Output[String]
  private val modeList: Vector[Mode[S]^{}] = Elements.map(defs) { d =>
    val reset: S -> S =
      if d.resetCounter then s => s.withCounts(s.counts.updated(d.name, 0)) else s => s
    Mode.named[S](d.name, d.initial, reset)
  }
  private val ms: Map[String, Mode[S]^{}] = defs.map(_.name).zip(modeList).toMap
  private val withAction: Vector[ModeDef] = defs.filter(_.action.nonEmpty)
  private val acts: Map[String, Action[Unit]^{}] = withAction
    .map(_.name)
    .zip(Elements.map(withAction) { d =>
      Action.named[Unit](
        s"${d.name}_act",
        false,
        d.action.getOrElse(Duration.Zero),
        None,
        Policy.Defer,
        "Unit",
        mode = Some(ms(d.name))
      )
    })
    .toMap
  private val withTimer: Vector[ModeDef] = defs.filter(_.timer.nonEmpty)
  private val ts: Map[String, Timer^{}] = withTimer
    .map(_.name)
    .zip(Elements.map(withTimer) { d =>
      val (o, p) = d.timer.getOrElse((Duration.Zero, None))
      Timer.named(s"${d.name}_t", o, p, mode = Some(ms(d.name)))
    })
    .toMap

  override def inputs = Vector(next)
  override def outputs = Vector(out)
  override def modes = modeList
  override def timers = defs.flatMap(d => ts.get(d.name))
  override def actions = defs.flatMap(d => acts.get(d.name))
  override def reactions = defs.flatMap { d =>
    val m = ms(d.name)
    val act = acts.get(d.name)
    def none(n: String, t: TriggerRef^): Reaction[S] =
      Reaction[S].on(t).inMode(m).named(n)((s, _) => (s, Effects.none))
    val timer = ts.get(d.name).toVector.map { t =>
      val b = Reaction[S].on(t).effects(out).inMode(m).named(s"${d.name}_timer")
      act match
        case None    => b((s, _) => ModeProbe.count(s, d.name, out, Effects.none))
        case Some(a) => b.effects(a)((s, _) => ModeProbe.count(s, d.name, out, a.scheduled(())))
    }
    val action = act.toVector.map(a => none(s"${d.name}_action", a))
    val builtins =
      if d.builtins then
        Vector(
          none(s"${d.name}_startup", startup),
          none(s"${d.name}_reset", reset),
          none(s"${d.name}_shutdown", shutdown)
        )
      else Vector.empty
    val sw = switches.zipWithIndex.filter(_._1.from == d.name).map { (w, i) =>
      val target = ms(w.to)
      val transition = if w.history then target.history else target.reset
      Reaction[S].on(next).effects(transition).inMode(m).named(s"switch_$i") { (s, v) =>
        (s, Effects.when(v.get(next).contains(i))(transition.effect))
      }
    }
    timer ++ action ++ builtins ++ sw
  }

object ModeProbe:
  private def count[S <: Rec { val counts: Map[String, Int]; def withCounts(c: Map[String, Int]): S }](
      s: S,
      name: String,
      out: Output[String]^,
      more: Effects^
  ): (S, Effects^{out, more}) =
    val c = s.counts(name) + 1
    (s.withCounts(s.counts.updated(name, c)), (out := c.toString) ++ more)

/** Drives a [[ModeProbe]] `m`: at each switch time, writes the indices of the switches due. */
final class ModeProbeTop(defs: Vector[ModeDef], switches: Vector[ModeSwitch]) extends Stateless:
  val probe: ModeProbe = ModeProbe(defs, switches)
  val m: Child.One[ModeProbe] = Child(probe)
  private val times: Vector[Duration] = switches.map(_.at).distinct
  private val ts: Vector[Timer^{}] =
    Elements.map(times)(at => Timer.named(s"at_${at.toNanos}", at, None))
  override def children = Vector(m)
  override def timers = ts
  override def reactions = ts.zip(times).map { (t, at) =>
    val due = switches.indices.filter(switches(_).at == at).toVector
    Reaction[S].on(t).effects(probe.next)((s, _) => (s, probe.next := due))
  }

/** A modal reactor whose reaction declares a mode of its child as a target. */
final class ModeForeignTarget extends Stateless:
  val probe: ModeProbe = ModeProbe(Vector(ModeDef("x", initial = true)), Vector.empty)
  val c: Child.One[ModeProbe] = Child(probe)
  val a: Mode[Rec] = Mode[Rec](initial = true)
  private val cx: Mode[?]^ = probe.modes.head
  override def children = Vector(c)
  override def modes = Vector(a)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(cx.reset).inMode(a)((s, _) => (s, cx.reset.effect))
  )

/** Inner modal reactor: mode `x` (initial) and `y`, each with a 10 ms timer; `next` goes x -> y. */
final class ModeInner extends Stateless:
  val next: Input[Unit] = Input[Unit]
  val x: Mode[Rec] = Mode[Rec](initial = true)
  val y: Mode[Rec] = Mode[Rec]()
  val tx: Timer = Timer(Duration.Zero, 10.ms, mode = Some(x))
  val ty: Timer = Timer(Duration.Zero, 10.ms, mode = Some(y))
  override def inputs = Vector(next)
  override def modes = Vector(x, y)
  override def timers = Vector(tx, ty)
  override def reactions = Vector(
    Reaction[S].on(tx).inMode(x).named("x_timer")((s, _) => (s, Effects.none)),
    Reaction[S].on(next).effects(y.reset).inMode(x).named("switch_xy")((s, _) =>
      (s, y.reset.effect)
    ),
    Reaction[S].on(ty).inMode(y).named("y_timer")((s, _) => (s, Effects.none))
  )

/** Outer modal reactor with [[ModeInner]] in mode `b`. Commands: 1 = a -> b (reset), 2 = inner x ->
  * y, 3 = b -> a (history), 4 = a -> b with `reentry`.
  */
final class ModeOuter(historyReentry: Boolean) extends Stateless:
  val cmd: Input[Int] = Input[Int]
  val a: Mode[Rec] = Mode[Rec](initial = true)
  val b: Mode[Rec] = Mode[Rec]()
  val innerR: ModeInner = ModeInner()
  val inner: Child.One[ModeInner] = Child(innerR, mode = Some(b))
  private val reentry: ModeTransition = if historyReentry then b.history else b.reset
  override def inputs = Vector(cmd)
  override def modes = Vector(a, b)
  override def children = Vector(inner)
  override def reactions = Vector(
    Reaction[S].on(cmd).effects(b.reset).inMode(a) { (s, v) =>
      (s, Effects.when(v.get(cmd) == 1)(b.reset.effect))
    },
    Reaction[S].on(cmd).effects(reentry).inMode(a) { (s, v) =>
      (s, Effects.when(v.get(cmd) == 4)(reentry.effect))
    },
    Reaction[S].on(cmd).effects(innerR.next).inMode(b) { (s, v) =>
      (s, Effects.when(v.get(cmd) == 2)(innerR.next := ()))
    },
    Reaction[S].on(cmd).effects(a.history).inMode(b) { (s, v) =>
      (s, Effects.when(v.get(cmd) == 3)(a.history.effect))
    }
  )

final class ModeNestedTop(historyReentry: Boolean) extends Stateless:
  val outerR: ModeOuter = ModeOuter(historyReentry)
  val outer: Child.One[ModeOuter] = Child(outerR)
  private val cmdList: Vector[(Int, Int)] = Vector(5 -> 1, 12 -> 2, 20 -> 3, 30 -> 4)
  private val cmds: Vector[Timer^{}] =
    Elements.map(cmdList)((at, c) => Timer.named(s"cmd$c", at.ms, None))
  override def children = Vector(outer)
  override def timers = cmds
  override def reactions = cmds.zip(cmdList.map(_._2)).map { (t, c) =>
    Reaction[S].on(t).effects(outerR.cmd)((s, _) => (s, outerR.cmd := c))
  }

/** Two copies of a network in modes `a` (initial) and `b`; a reset transition at `switch`. */
final class ModeSwitched(spec: RandomReactors.NetSpec, switch: Duration) extends Stateless:
  val a: Mode[Rec] = Mode[Rec](initial = true)
  val b: Mode[Rec] = Mode[Rec]()
  val x: Child.One[RandomReactors.RNet] = Child(RandomReactors.RNet(spec), mode = Some(a))
  val y: Child.One[RandomReactors.RNet] = Child(RandomReactors.RNet(spec), mode = Some(b))
  val go: Timer = Timer(switch, mode = Some(a))
  override def modes = Vector(a, b)
  override def children = Vector(x, y)
  override def timers = Vector(go)
  override def reactions = Vector(
    Reaction[S].on(go).effects(b.reset).inMode(a)((s, _) => (s, b.reset.effect))
  )

/** Copies of a network in modes `a` (initial) and `b`: reset to `b` at `s1`, history back at `s2`.
  */
final class ModeToggled(spec: RandomReactors.NetSpec, s1: Duration, s2: Duration)
    extends Stateless:
  val a: Mode[Rec] = Mode[Rec](initial = true)
  val b: Mode[Rec] = Mode[Rec]()
  val x: Child.One[RandomReactors.RNet] = Child(RandomReactors.RNet(spec), mode = Some(a))
  val y: Child.One[RandomReactors.RNet] = Child(RandomReactors.RNet(spec), mode = Some(b))
  val go: Timer = Timer(s1, mode = Some(a))
  val back: Timer = Timer(s2 - s1, mode = Some(b))
  override def modes = Vector(a, b)
  override def children = Vector(x, y)
  override def timers = Vector(go, back)
  override def reactions = Vector(
    Reaction[S].on(go).effects(b.reset).inMode(a)((s, _) => (s, b.reset.effect)),
    Reaction[S].on(back).effects(a.history).inMode(b)((s, _) => (s, a.history.effect))
  )
