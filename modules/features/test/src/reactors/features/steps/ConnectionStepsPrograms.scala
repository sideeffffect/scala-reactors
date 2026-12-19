package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*
import reactors.{Doubler, Sink}

/** Reactors of `features/003-connections`. */
object ConnectionStepsPrograms:

  /** Sends `v` at startup. */
  final class Emit(v: Int) extends Reactor:
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(out)(out.set(v))

  /** Copies its input to `got`, in a reaction named `recv`. */
  final class Recv extends Reactor:
    val in: Input[Int]^ = input[Int]
    val got: Output[Int]^ = output[Int]
    reaction(in).effects(got).named("recv")(got.set(in.get))

  /** `e.out` to `r.in`: direct, after `delay`, or physical (with an optional delay). */
  final class Link(delay: Option[Duration], physical: Boolean) extends Reactor:
    val e: Emit^ = child(Emit(42))
    val r: Recv^ = child(Recv())
    connectAll(Vector(e.out), Vector(r.in), iterated = false, delay, physical)

  /** Busy for `busy` (real time) at startup; then a second reaction records the physical time of
    * sending (since the start) in `sentAt` and sends 42.
    */
  final class BusyEmit(busy: Duration) extends Reactor:
    val out: Output[Int]^ = output[Int]
    val sentAt: Output[Long]^ = output[Long]
    reaction(startup).named("busy").withPhysicalTime(sleep(busy))
    reaction(startup).effects(out, sentAt).named("send").withPhysicalTime {
      sentAt.set(physicalTime.toNanos - startTime)
      out.set(42)
    }

  /** A busy sender linked to `r.in`: direct, after `delay`, or physical. */
  final class BusyLink(busy: Duration, delay: Option[Duration], physical: Boolean) extends Reactor:
    val e: BusyEmit^ = child(BusyEmit(busy))
    val r: Recv^ = child(Recv())
    connectAll(Vector(e.out), Vector(r.in), iterated = false, delay, physical)

  /** Sends 42 at `at` (a timer) over a physical connection after `delay`. */
  final class TimedEmit(at: Duration) extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(at)
    reaction(t).effects(out)(out.set(42))

  final class TimedLink(at: Duration, delay: Duration) extends Reactor:
    val e: TimedEmit^ = child(TimedEmit(at))
    val r: Recv^ = child(Recv())
    connectAll(Vector(e.out), Vector(r.in), iterated = false, Some(delay), physical = true)

  /** A composite: `in -> d.in` (down), `d.out -> out` (up). LF `Hierarchy.lf`, `SendingInside`. */
  final class Middle extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val d: Doubler^ = child(Doubler())
    connect(in, d.in)
    connect(d.out, out)

  /** `e.out -> m.in`, `m.out -> r.in`: a value passes down and up through `m`. */
  final class PassThrough extends Reactor:
    val e: Emit^ = child(Emit(21))
    val m: Middle^ = child(Middle())
    val r: Recv^ = child(Recv())
    connect(e.out, m.in)
    connect(m.out, r.in)

  // The misdirected connections below are rejected by the assembly (direction and hierarchy are
  // not in the types of `connectAll`).

  /** Connects to the input of a grandchild: skips a level of hierarchy. */
  final class ToGrandchild extends Reactor:
    val e: Emit^ = child(Emit(1))
    val m: Middle^ = child(Middle())
    connectAll(Vector(e.out), Vector(m.d.in), iterated = false, None, physical = false)

  /** Connects from the output of a grandchild: skips a level of hierarchy. */
  final class FromGrandchild extends Reactor:
    val m: Middle^ = child(Middle())
    val s: Sink^ = child(Sink())
    connectAll(Vector(m.d.out), Vector(s.in), iterated = false, None, physical = false)

  /** Two reactions write `out` at one tag (1, then 2); `out -> r.in after 1 ms`. */
  final class TwoWrites extends Reactor:
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(out)(out.set(1))
    reaction(startup).effects(out)(out.set(2))

  final class TwoWritesAfter extends Reactor:
    val w: TwoWrites^ = child(TwoWrites())
    val r: Recv^ = child(Recv())
    connect(w.out, r.in, 1.ms)

  final class InputAsSource extends Reactor:
    val s: Sink^ = child(Sink())
    val t: Sink^ = child(Sink())
    connectAll(Vector(s.in), Vector(t.in), iterated = false, None, physical = false)

  final class Backwards extends Reactor:
    val a: Emit^ = child(Emit(1))
    val s: Sink^ = child(Sink())
    connectAll(Vector(s.in), Vector(a.out), iterated = false, None, physical = false)

  final class OutputAsDestination extends Reactor:
    val a: Emit^ = child(Emit(1))
    val b: Emit^ = child(Emit(2))
    connectAll(Vector(a.out), Vector(b.out), iterated = false, None, physical = false)

  final class TwoSources extends Reactor:
    val a: Emit^ = child(Emit(1))
    val b: Emit^ = child(Emit(2))
    val s: Sink^ = child(Sink())
    connect(a.out, s.in)
    connect(b.out, s.in)

  final class WriterAndConnection extends Reactor:
    val a: Emit^ = child(Emit(1))
    val out: Output[Int]^ = output[Int]
    connect(a.out, out)
    reaction(startup).effects(out)(out.set(2))

  final class FanOut extends Reactor:
    val e: Emit^ = child(Emit(9))
    val r1: Recv^ = child(Recv())
    val r2: Recv^ = child(Recv())
    connect(e.out, r1.in)
    connect(e.out, r2.in)

  final class Gather3 extends Reactor:
    val in: MultiInput[Int]^ = multiInput[Int](3)
    val got: Output[String]^ = output[String]
    reaction(in).effects(got)(got.set(in.values.map(_.fold("-")(_.toString)).mkString(",")))

  final class Broadcast extends Reactor:
    val e: Emit^ = child(Emit(9))
    val g: Gather3^ = child(Gather3())
    broadcast(e.out, g.in)

  /** Reads its input as a source, every 10 ms. */
  final class Looker extends Reactor:
    val in: Input[Int]^ = input[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val got: Output[String]^ = output[String]
    reaction(t).sources(in).effects(got)(got.set(in.getOption.fold("absent")(_.toString)))

  final class LateRead extends Reactor:
    val e: Emit^ = child(Emit(9))
    val r: Looker^ = child(Looker())
    connect(e.out, r.in)

  def assemblyError(main: => Any): String =
    try
      reactors.Assembly.of(Program.coreOf(main))
      throw AssertionError("the assembly did not fail")
    catch case e: reactors.AssemblyError => e.getMessage
