package literature.causality

import literature.Run
import reactors.*

/* LF handbook, "Causality Loops": a cycle, the same cycle with `after 0`, and with reordered
 * reactions. */

/** Adds 1 to its input. */
final class A extends Reactor:
  val x = input[Int]
  val y = output[Int]
  reaction(x).effects(y)(y.set(x.get + 1))

/** Reports its input and sends 1 at startup. `startupFirst` decides the order of its two reactions,
  * and so whether the cycle through [[A]] is a causality loop.
  */
final class B(startupFirst: Boolean) extends Reactor:
  val x = input[Int]
  val y = output[Int]
  val log = output[Int]
  private def onStartup() = reaction(startup).effects(y)(y.set(1))
  private def onInput() = reaction(x).effects(log)(log.set(x.get))
  if startupFirst then
    onStartup()
    onInput()
  else
    onInput()
    onStartup()

/** `a.y -> b.x` (with `delay`, if given) and `b.y -> a.x`. */
final class Cycle(startupFirst: Boolean, delay: Option[Duration]) extends Reactor:
  val a = child(A())
  val b = child(B(startupFirst))
  delay.fold(connect(a.y, b.x))(d => connect(a.y, b.x, after = d))
  connect(b.y, a.x)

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
