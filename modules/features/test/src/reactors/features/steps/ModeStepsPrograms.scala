package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

/** Programs of `features/010-modes` with static reactions. */
object ModeStepsPrograms:

  /** Inner modal reactor: mode `x` (initial) and `y`, each with a 10 ms timer; `next` goes x -> y.
    */
  final class ModeInner extends Reactor:
    val next: Input[Unit]^ = inputNamed("next", "Unit")
    val x: Mode^ = modeNamed("x", initial = true)
    val y: Mode^ = modeNamed("y", initial = false)
    inMode(x)
    val tx: Timer^ = timerNamed("tx", Duration.Zero, Some(10.ms))
    reaction(tx).named("x_timer")(())
    reaction(next).named("switch_xy").effects(y.reset)(y.reset.set())
    inMode(y)
    val ty: Timer^ = timerNamed("ty", Duration.Zero, Some(10.ms))
    reaction(ty).named("y_timer")(())
    noMode()

  /** Outer modal reactor with [[ModeInner]] in mode `b`. Commands: 1 = a -> b (reset), 2 = inner x
    * -> y, 3 = b -> a (history), 4 = a -> b with `reentry`.
    */
  final class ModeOuter(historyReentry: Boolean) extends Reactor:
    val cmd: Input[Int]^ = inputNamed("cmd", "Int")
    val a: Mode^ = modeNamed("a", initial = true)
    val b: Mode^ = modeNamed("b", initial = false)
    inMode(a)
    reaction(cmd).effects(b.reset)(if cmd.get == 1 then b.reset.set())
    if historyReentry then reaction(cmd).effects(b.history)(if cmd.get == 4 then b.history.set())
    else reaction(cmd).effects(b.reset)(if cmd.get == 4 then b.reset.set())
    inMode(b)
    val inner: ModeInner^ = childNamed("inner", ModeInner())
    reaction(cmd).effects(inner.next)(if cmd.get == 2 then inner.next.set(()))
    reaction(cmd).effects(a.history)(if cmd.get == 3 then a.history.set())
    noMode()

  final class ModeNestedTop(historyReentry: Boolean) extends Reactor:
    val outer: ModeOuter^ = childNamed("outer", ModeOuter(historyReentry))
    private val c1: Timer^ = timerNamed("cmd1", 5.ms, None)
    private val c2: Timer^ = timerNamed("cmd2", 12.ms, None)
    private val c3: Timer^ = timerNamed("cmd3", 20.ms, None)
    private val c4: Timer^ = timerNamed("cmd4", 30.ms, None)
    reaction(c1).effects(outer.cmd)(outer.cmd.set(1))
    reaction(c2).effects(outer.cmd)(outer.cmd.set(2))
    reaction(c3).effects(outer.cmd)(outer.cmd.set(3))
    reaction(c4).effects(outer.cmd)(outer.cmd.set(4))
