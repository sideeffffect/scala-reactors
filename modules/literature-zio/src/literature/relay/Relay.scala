package literature.relay

import language.experimental.captureChecking

import literature.Run
import reactors.cap.*

/* Lohstroh et al., "Toward a Lingua Franca for Deterministic Concurrent Systems", TECS 2021,
 * Fig. 2 (actors) and Fig. 7-8 (reactors). */

/** Holds a count. `dbl` doubles it, `inc` adds to it and reports the new count on `log`. */
final class X extends Reactor:
  val dbl: Input[Unit]^ = input[Unit]
  val inc: Input[Int]^ = input[Int]
  val log: Output[Int]^ = output[Int]
  val count: State.Of[Int, this.type]^ = state(1)
  reaction(dbl).writes(count)(count.update(_ * 2))
  reaction(inc).effects(log).writes(count) {
    count.update(_ + inc.get)
    log.set(count.get)
  }

/** Same as [[X]] with the two reactions swapped: the lexical order is the priority. */
final class SwappedX extends Reactor:
  val dbl: Input[Unit]^ = input[Unit]
  val inc: Input[Int]^ = input[Int]
  val log: Output[Int]^ = output[Int]
  val count: State.Of[Int, this.type]^ = state(1)
  reaction(inc).effects(log).writes(count) {
    count.update(_ + inc.get)
    log.set(count.get)
  }
  reaction(dbl).effects(log).writes(count) {
    count.update(_ * 2)
    log.set(count.get)
  }

/** Passes its input through. In the actor version this hop makes the result nondeterministic. */
final class Relay extends Reactor:
  val in: Input[Unit]^ = input[Unit]
  val out: Output[Unit]^ = output[Unit]
  reaction(in).effects(out)(out.set(in.get))

/** At startup sends `dbl` (through the relay) and `inc(1)`, at the same tag. */
final class Y extends Reactor:
  val dbl: Output[Unit]^ = output[Unit]
  val inc: Output[Int]^ = output[Int]
  reaction(startup).effects(dbl, inc) {
    dbl.set(())
    inc.set(1)
  }

/** The main reactor of Fig. 8. */
final class Composite extends Reactor:
  val x: X^ = child(X())
  val r: Relay^ = child(Relay())
  val y: Y^ = child(Y())
  connect(y.dbl, r.in)
  connect(r.out, x.dbl)
  connect(y.inc, x.inc)

/** [[Composite]] with [[SwappedX]]. */
final class SwappedComposite extends Reactor:
  val x: SwappedX^ = child(SwappedX())
  val r: Relay^ = child(Relay())
  val y: Y^ = child(Y())
  connect(y.dbl, r.in)
  connect(r.out, x.dbl)
  connect(y.inc, x.inc)

@main def relayMain(): Unit = Run.print(Run.fast(Composite(), 1.sec))
