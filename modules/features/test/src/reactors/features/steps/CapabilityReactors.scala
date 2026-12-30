package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors of `features/034-capability-typed-reactions` (capture-checked, safe mode). */
object CapabilityReactors:

  /** A helper outside the reactor: it takes the element as a capability parameter, so its result
    * is charged to the caller's declarations (a reactor method would capture `this`).
    */
  def send(out: Output[Int]^, v: Int): Effects^{out} = out := v

  /** Writes 7 to `out` at startup through [[send]]. */
  final class HelperUser extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, send(out, 7)))
    )

  /** Writes 1 to `a` and 2 to `b` at startup in one result: `Effects^{a, b}`. */
  final class TwoEffects extends Stateless:
    val a: Output[Int] = Output[Int]
    val b: Output[Int] = Output[Int]
    override def outputs = Vector(a, b)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(a, b)((s, _) => (s, (a := 1) ++ (b := 2)))
    )

  /** Forwards `in` to `out`. */
  final class Forward extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in)))
    )

  /** Writes 5 to the child's input through `c.reactor.in`, a member of a pure view that the
    * compiler does not track (register S5-3). With `declare` the reaction declares the input as
    * an effect (through the tracked field `sR.in`); without, the write compiles but is undeclared.
    */
  final class ViaView(declare: Boolean) extends Stateless:
    val sR: Forward = Forward()
    val c: Child.One[Forward] = Child(sR)
    override def children = Vector(c)
    override def reactions = Vector(
      if declare then Reaction[S].on(startup).effects(sR.in)((s, _) => (s, c.reactor.in := 5))
      else Reaction[S].on(startup)((s, _) => (s, c.reactor.in := 5))
    )

  /** An output only. */
  final class W extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)

  /** Two children: one reactor object at two places, or two objects. */
  final class Pair(reuse: Boolean) extends Stateless:
    val wR: W = W()
    val other: W = W()
    val a: Child.One[W] = Child(wR)
    val b: Child.One[W] = if reuse then Child(wR) else Child(other)
    override def children = Vector(a, b)
