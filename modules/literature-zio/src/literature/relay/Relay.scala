package literature.relay

import literature.Run
import reactors.*

/* Lohstroh et al., "Toward a Lingua Franca for Deterministic Concurrent Systems", TECS 2021,
 * Fig. 2 (actors) and Fig. 7-8 (reactors). */

/** The state of [[X]] and [[SwappedX]]: one count. */
type Count[S] = Rec { val count: Int; def withCount(c: Int): S }

/** Holds a count. `dbl` doubles it, `inc` adds to it and reports the new count on `log`. */
final class X extends Reactor:
  type S <: Count[S]
  def initial: S = Rec.of[S](count = 1)

  val dbl = Input[Unit]
  val inc = Input[Int]
  val log = Output[Int]

  override def inputs = Vector(dbl, inc)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction(on = Vector(dbl)) { (s, _) =>
      (s.withCount(s.count * 2), Effects.none)
    },
    Reaction(on = Vector(inc), effects = Vector(log)) { (s, v) =>
      val count = s.count + v.get(inc)
      (s.withCount(count), log := count)
    }
  )

/** Same as [[X]] with the two reactions swapped: the order of `reactions` is the priority. */
final class SwappedX extends Reactor:
  type S <: Count[S]
  def initial: S = Rec.of[S](count = 1)

  val dbl = Input[Unit]
  val inc = Input[Int]
  val log = Output[Int]

  override def inputs = Vector(dbl, inc)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction(on = Vector(inc), effects = Vector(log)) { (s, v) =>
      val count = s.count + v.get(inc)
      (s.withCount(count), log := count)
    },
    Reaction(on = Vector(dbl), effects = Vector(log)) { (s, _) =>
      val count = s.count * 2
      (s.withCount(count), log := count)
    }
  )

/** Passes its input through. In the actor version this hop makes the result nondeterministic. */
final class Relay extends Stateless:
  val in = Input[Unit]
  val out = Output[Unit]

  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction(on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in)))
  )

/** At startup sends `dbl` (through the relay) and `inc(1)`, at the same tag. */
final class Y extends Stateless:
  val dbl = Output[Unit]
  val inc = Output[Int]

  override def outputs = Vector(dbl, inc)
  override def reactions = Vector(
    Reaction(on = Vector(startup), effects = Vector(dbl, inc)) { (s, _) =>
      (s, (dbl := ()) ++ (inc := 1))
    }
  )

/** The main reactor of Fig. 8. */
final class Composite extends Stateless:
  val x = Child(X())
  val r = Child(Relay())
  val y = Child(Y())

  override def children = Vector(x, r, y)
  override def connections = Vector(
    y(_.dbl) ~> r(_.in),
    r(_.out) ~> x(_.dbl),
    y(_.inc) ~> x(_.inc)
  )

/** [[Composite]] with [[SwappedX]]. */
final class SwappedComposite extends Stateless:
  val x = Child(SwappedX())
  val r = Child(Relay())
  val y = Child(Y())

  override def children = Vector(x, r, y)
  override def connections = Vector(
    y(_.dbl) ~> r(_.in),
    r(_.out) ~> x(_.dbl),
    y(_.inc) ~> x(_.inc)
  )

@main def relayMain(): Unit = Run.print(Run.fast(Composite(), 1.sec))
