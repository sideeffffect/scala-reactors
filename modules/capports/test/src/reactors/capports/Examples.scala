package reactors.capports

import language.experimental.captureChecking

import reactors.{Duration, ms}

// Example reactors in the capability style.

/** Counts timer ticks: state, a timer, one output. */
final class CapCounter extends CapReactor:
  val out: Port[Int]^ = output[Int]
  val tick: Trigger^ = timer(Duration.Zero, 1.ms)
  val count: State[Int]^{local} = state(0)
  reaction(tick).effects(out) {
    count.set(count.get + 1)
    out.set(count.get)
  }

final class CapDoubler extends CapReactor:
  val in: Port[Int]^ = input[Int]
  val out: Port[Int]^ = output[Int]
  reaction(in).effects(out)(out.set(in.get * 2))

/** "Prints" to an output port, so that the trace records the lines. */
final class CapPrinter extends CapReactor:
  val in: Port[Int]^ = input[Int]
  val line: Port[String]^ = output[String]
  reaction(in).effects(line)(line.set(s"got ${in.get}"))

final class CapPipeline extends CapReactor:
  val c: CapCounter^ = child(CapCounter())
  val d: CapDoubler^ = child(CapDoubler())
  val p: CapPrinter^ = child(CapPrinter())
  connect(c.out, d.in)
  connect(d.out, p.in)

/** A logical action and state: each input comes back 1 ms later, plus the number of echoes. */
final class Echo extends CapReactor:
  val in: Port[Int]^ = input[Int]
  val out: Port[Int]^ = output[Int]
  val again: LogicalAction[Int]^ = logicalAction[Int](1.ms)
  val echoes: State[Int]^{local} = state(0)
  reaction(in).effects(again)(again.schedule(in.get))
  reaction(again).effects(out) {
    echoes.set(echoes.get + 1)
    out.set(again.get + echoes.get)
  }

/** A parent that writes a child's input and reads its output (as source and as trigger). */
final class EchoDriver extends CapReactor:
  val e: Echo^ = child(Echo())
  val result: Port[Int]^ = output[Int]
  val seen: State[Int]^{local} = state(0)
  reaction(startup).effects(e.in)(e.in.set(10))
  reaction(e.out).effects(result) {
    seen.set(seen.get + 1)
    result.set(e.out.get * 100 + seen.get)
  }
