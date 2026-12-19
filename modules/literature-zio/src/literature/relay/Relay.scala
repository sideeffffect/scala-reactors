package literature.relay

import literature.Run
import reactors.*

/* Lohstroh et al., "Toward a Lingua Franca for Deterministic Concurrent Systems", TECS 2021,
 * Fig. 2 (actors) and Fig. 7-8 (reactors). */

/** Holds a count. `dbl` doubles it, `inc` adds to it and reports the new count on `log`. */
final class X extends Reactor:
  val dbl = input[Unit]
  val inc = input[Int]
  val log = output[Int]
  val count = state(1)
  reaction(dbl)(count.update(_ * 2))
  reaction(inc).effects(log) {
    count.update(_ + inc.get)
    log.set(count.get)
  }

/** Same as [[X]] with the two reactions swapped: the lexical order is the priority. */
final class SwappedX extends Reactor:
  val dbl = input[Unit]
  val inc = input[Int]
  val log = output[Int]
  val count = state(1)
  reaction(inc).effects(log) {
    count.update(_ + inc.get)
    log.set(count.get)
  }
  reaction(dbl).effects(log) {
    count.update(_ * 2)
    log.set(count.get)
  }

/** Passes its input through. In the actor version this hop makes the result nondeterministic. */
final class Relay extends Reactor:
  val in = input[Unit]
  val out = output[Unit]
  reaction(in).effects(out)(out.set(in.get))

/** At startup sends `dbl` (through the relay) and `inc(1)`, at the same tag. */
final class Y extends Reactor:
  val dbl = output[Unit]
  val inc = output[Int]
  reaction(startup).effects(dbl, inc) {
    dbl.set(())
    inc.set(1)
  }

/** The main reactor of Fig. 8. */
final class Composite extends Reactor:
  val x = child(X())
  val r = child(Relay())
  val y = child(Y())
  connect(y.dbl, r.in)
  connect(r.out, x.dbl)
  connect(y.inc, x.inc)

/** [[Composite]] with [[SwappedX]]. */
final class SwappedComposite extends Reactor:
  val x = child(SwappedX())
  val r = child(Relay())
  val y = child(Y())
  connect(y.dbl, r.in)
  connect(r.out, x.dbl)
  connect(y.inc, x.inc)

@main def relayMain(): Unit = Run.print(Run.fast(Composite(), 1.sec))
