package literature.causality

import literature.Run
import reactors.*

/* LF handbook, "Causality Loops": a cycle, the same cycle with `after 0`, and with reordered
 * reactions. */

/** Adds 1 to its input. */
final class A extends Stateless:
  val x = Input[Int]
  val y = Output[Int]

  override def inputs = Vector(x)
  override def outputs = Vector(y)
  override def reactions = Vector(
    Reaction(on = Vector(x), effects = Vector(y))((s, v) => (s, y := v.get(x) + 1))
  )

/** Reports its input and sends 1 at startup. `startupFirst` decides the order of its two reactions,
  * and so whether the cycle through [[A]] is a causality loop.
  */
final class B(startupFirst: Boolean) extends Stateless:
  val x = Input[Int]
  val y = Output[Int]
  val log = Output[Int]

  override def inputs = Vector(x)
  override def outputs = Vector(y, log)
  override def reactions =
    val onStartup = Reaction[S](on = Vector(startup), effects = Vector(y))((s, _) => (s, y := 1))
    val onInput =
      Reaction[S](on = Vector(x), effects = Vector(log))((s, v) => (s, log := v.get(x)))
    if startupFirst then Vector(onStartup, onInput) else Vector(onInput, onStartup)

/** `a.y -> b.x` (with `delay`, if given) and `b.y -> a.x`. */
final class Cycle(startupFirst: Boolean, delay: Option[Duration]) extends Stateless:
  val a = Child(A())
  val b = Child(B(startupFirst))

  override def children = Vector(a, b)
  override def connections =
    val ab = a(_.y) ~> b(_.x)
    Vector(delay.fold(ab)(ab.after), b(_.y) ~> a(_.x))

/** The handbook's first program: rejected, there is no order that satisfies every precedence. */
def loop: Cycle = Cycle(startupFirst = false, delay = None)

/** Broken with `after 0`: one microstep of logical delay. */
def delayed: Cycle = Cycle(startupFirst = false, delay = Some(Duration.Zero))

/** Broken by declaring the startup reaction first: no delay needed. */
def reordered: Cycle = Cycle(startupFirst = true, delay = None)

@main def causalityMain(): Unit =
  try Assembly.of(loop)
  catch case e: AssemblyError => println(s"rejected: ${e.getMessage}")
  Run.print(Run.fast(delayed, 1.sec))
  Run.print(Run.fast(reordered, 1.sec))
