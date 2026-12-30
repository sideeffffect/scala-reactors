package literature.relay

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/* Lohstroh et al., "Toward a Lingua Franca for Deterministic Concurrent Systems", TECS 2021,
 * Fig. 2 (actors) and Fig. 7-8 (reactors). */

/** The state of [[X]] and [[SwappedX]]: one count. */
type Count[S] = Rec { val count: Int; def withCount(c: Int): S }

/** Holds a count. `dbl` doubles it, `inc` adds to it and reports the new count on `log`. */
final class X extends Reactor:
  type S <: Count[S]
  def initial: S = Rec.of[S](count = 1)

  val dbl: Input[Unit] = Input[Unit]
  val inc: Input[Int] = Input[Int]
  val log: Output[Int] = Output[Int]

  override def inputs = Vector(dbl, inc)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(dbl) { (s, _) =>
      (s.withCount(s.count * 2), Effects.none)
    },
    Reaction[S].on(inc).effects(log) { (s, v) =>
      val count = s.count + v.get(inc)
      (s.withCount(count), log := count)
    }
  )

/** Same as [[X]] with the two reactions swapped: the order of `reactions` is the priority. */
final class SwappedX extends Reactor:
  type S <: Count[S]
  def initial: S = Rec.of[S](count = 1)

  val dbl: Input[Unit] = Input[Unit]
  val inc: Input[Int] = Input[Int]
  val log: Output[Int] = Output[Int]

  override def inputs = Vector(dbl, inc)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(inc).effects(log) { (s, v) =>
      val count = s.count + v.get(inc)
      (s.withCount(count), log := count)
    },
    Reaction[S].on(dbl).effects(log) { (s, _) =>
      val count = s.count * 2
      (s.withCount(count), log := count)
    }
  )

/** Passes its input through. In the actor version this hop makes the result nondeterministic. */
final class Relay extends Stateless:
  val in: Input[Unit] = Input[Unit]
  val out: Output[Unit] = Output[Unit]

  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in)))
  )

/** At startup sends `dbl` (through the relay) and `inc(1)`, at the same tag. */
final class Y extends Stateless:
  val dbl: Output[Unit] = Output[Unit]
  val inc: Output[Int] = Output[Int]

  override def outputs = Vector(dbl, inc)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(dbl, inc) { (s, _) =>
      (s, (dbl := ()) ++ (inc := 1))
    }
  )

/** The main reactor of Fig. 8. */
final class Composite extends Stateless:
  val xR: X = X()
  val x: Child.One[X] = Child(xR)
  val rR: Relay = Relay()
  val r: Child.One[Relay] = Child(rR)
  val yR: Y = Y()
  val y: Child.One[Y] = Child(yR)

  override def children = Vector(x, r, y)
  override def connections = Vector(
    yR.dbl ~> rR.in,
    rR.out ~> xR.dbl,
    yR.inc ~> xR.inc
  )

/** [[Composite]] with [[SwappedX]]. */
final class SwappedComposite extends Stateless:
  val xR: SwappedX = SwappedX()
  val x: Child.One[SwappedX] = Child(xR)
  val rR: Relay = Relay()
  val r: Child.One[Relay] = Child(rR)
  val yR: Y = Y()
  val y: Child.One[Y] = Child(yR)

  override def children = Vector(x, r, y)
  override def connections = Vector(
    yR.dbl ~> rR.in,
    rR.out ~> xR.dbl,
    yR.inc ~> xR.inc
  )
