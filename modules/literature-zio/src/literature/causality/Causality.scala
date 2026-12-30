package literature.causality

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/* LF handbook, "Causality Loops": a cycle, the same cycle with `after 0`, and with reordered
 * reactions. */

/** Adds 1 to its input. */
final class A extends Stateless:
  val x: Input[Int] = Input[Int]
  val y: Output[Int] = Output[Int]

  override def inputs = Vector(x)
  override def outputs = Vector(y)
  override def reactions = Vector(
    Reaction[S].on(x).effects(y)((s, v) => (s, y := v.get(x) + 1))
  )

/** Reports its input and sends 1 at startup. `startupFirst` decides the order of its two reactions,
  * and so whether the cycle through [[A]] is a causality loop.
  */
final class B(startupFirst: Boolean) extends Stateless:
  val x: Input[Int] = Input[Int]
  val y: Output[Int] = Output[Int]
  val log: Output[Int] = Output[Int]

  override def inputs = Vector(x)
  override def outputs = Vector(y, log)
  override def reactions =
    val onStartup = Reaction[S].on(startup).effects(y)((s, _) => (s, y := 1))
    val onInput =
      Reaction[S].on(x).effects(log)((s, v) => (s, log := v.get(x)))
    if startupFirst then Vector(onStartup, onInput) else Vector(onInput, onStartup)

/** `a.y -> b.x` (with `delay`, if given) and `b.y -> a.x`. */
final class Cycle(startupFirst: Boolean, delay: Option[Duration]) extends Stateless:
  val aR: A = A()
  val a: Child.One[A] = Child(aR)
  val bR: B = B(startupFirst)
  val b: Child.One[B] = Child(bR)

  override def children = Vector(a, b)
  override def connections =
    val ab = aR.y ~> bR.x
    Vector(delay.fold(ab)(ab.after), bR.y ~> aR.x)

/** The handbook's first program: rejected, there is no order that satisfies every precedence. */
def loop: Cycle = Cycle(startupFirst = false, delay = None)

/** Broken with `after 0`: one microstep of logical delay. */
def delayed: Cycle = Cycle(startupFirst = false, delay = Some(Duration.Zero))

/** Broken by declaring the startup reaction first: no delay needed. */
def reordered: Cycle = Cycle(startupFirst = true, delay = None)
