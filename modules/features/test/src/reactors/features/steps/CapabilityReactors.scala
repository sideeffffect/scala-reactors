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

  /** Writes 5 to the child's input through an element of [[Elements]], a pure view that the
    * compiler does not track. Without `declare` the write compiles but is undeclared.
    */
  final class ViaElements(declare: Boolean) extends Stateless:
    private val views: Vector[Forward^{}] = Elements.tabulate(1)(_ => Forward())
    val c: Child.One[Forward] = Child(views(0))
    override def children = Vector(c)
    override def reactions = Vector(
      if declare then Reaction[S].on(startup).effects(views(0).in)((s, _) => (s, views(0).in := 5))
      else Reaction[S].on(startup)((s, _) => (s, views(0).in := 5))
    )

  /** Writes 5 to member 1 of a bank whose inputs are declared: to its input, or (`other`) to its
    * output. The body may use the whole bank, so the engine checks which port it writes.
    */
  final class ToBank(other: Boolean) extends Stateless:
    val b: Bank[Forward] = Bank(2)(_ => Forward())
    override def children = Vector(b)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(b)(_.in) { (s, _) =>
        (s, if other then b(1).out := 5 else b(1).in := 5)
      }
    )

  /** Writes the microstep of the startup tag to `out`: a value from the view. */
  final class ViewReader extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, v) => (s, out := v.tag.microstep.toInt))
    )

  /** A port type that hides a lazy list in a private field: the check of port types does not see it. */
  final class HiddenList(xs: LazyList[Int]):
    def head: Int = xs.head

  /** Sends a lazy list over its view; `forced`: computes it in the body. A `LazyList` hides what it
    * captures (scala/scala3#27947), so both compile.
    */
  final class LazySource(forced: Boolean) extends Stateless:
    val out: Output[HiddenList] = Output[HiddenList]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out) { (s, v) =>
        val xs = LazyList(5).map(_ + v.tag.microstep.toInt)
        (s, out := HiddenList(if forced then xs.force else xs))
      }
    )

  /** Forwards the first element of the list. */
  final class Head extends Stateless:
    val in: Input[HiddenList] = Input[HiddenList]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions =
      Vector(Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in).head)))

  final class LazyPipe(forced: Boolean) extends Stateless:
    val src: LazySource = LazySource(forced)
    val head: Head = Head()
    override def children = Vector[Child[?]](Child.named("src", src), Child.named("head", head))
    override def connections = Vector(src.out ~> head.in)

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
