package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

/** Reactors of `features/003-connections`. */
object ConnectionSteps:

  /** Sends `v` at startup. */
  final class Emit(v: Int) extends Reactor:
    val out = output[Int]
    reaction(startup).effects(out)(out.set(v))

  /** Copies its input to `got`, in a reaction named `recv`. */
  final class Recv extends Reactor:
    val in = input[Int]
    val got = output[Int]
    reaction(in).effects(got).named("recv")(got.set(in.get))

  /** `e.out` to `r.in`: direct, after `delay`, or physical (with an optional delay). */
  final class Link(delay: Option[Duration], physical: Boolean) extends Reactor:
    val e = child(Emit(42))
    val r = child(Recv())
    connectAll(Vector(e.out), Vector(r.in), iterated = false, delay, physical)

  /** Busy for `busy` (real time) at startup; then a second reaction records the physical time of
    * sending (since the start) in `sentAt` and sends 42.
    */
  final class BusyEmit(busy: Duration) extends Reactor:
    val out = output[Int]
    val sentAt = output[Long]
    reaction(startup).named("busy").withPhysicalTime(sleep(busy))
    reaction(startup).effects(out, sentAt).named("send").withPhysicalTime {
      sentAt.set(physicalTime.toNanos - startTime)
      out.set(42)
    }

  /** A busy sender linked to `r.in`: direct, after `delay`, or physical. */
  final class BusyLink(busy: Duration, delay: Option[Duration], physical: Boolean) extends Reactor:
    val e = child(BusyEmit(busy))
    val r = child(Recv())
    connectAll(Vector(e.out), Vector(r.in), iterated = false, delay, physical)

  /** Sends 42 at `at` (a timer) over a physical connection after `delay`. */
  final class TimedEmit(at: Duration) extends Reactor:
    val out = output[Int]
    val t = timer(at)
    reaction(t).effects(out)(out.set(42))

  final class TimedLink(at: Duration, delay: Duration) extends Reactor:
    val e = child(TimedEmit(at))
    val r = child(Recv())
    connectAll(Vector(e.out), Vector(r.in), iterated = false, Some(delay), physical = true)

  /** A composite: `in -> d.in` (down), `d.out -> out` (up). LF `Hierarchy.lf`, `SendingInside`. */
  final class Middle extends Reactor:
    val in = input[Int]
    val out = output[Int]
    val d = child(Doubler())
    connect(in, d.in)
    connect(d.out, out)

  /** `e.out -> m.in`, `m.out -> r.in`: a value passes down and up through `m`. */
  final class PassThrough extends Reactor:
    val e = child(Emit(21))
    val m = child(Middle())
    val r = child(Recv())
    connect(e.out, m.in)
    connect(m.out, r.in)

  // The misdirected connections below do not compile with `connect` (typed ends); they test the
  // run-time check of the assembly through `connectDynamic`.

  /** Connects to the input of a grandchild: skips a level of hierarchy. */
  final class ToGrandchild extends Reactor:
    val e = child(Emit(1))
    val m = child(Middle())
    connectDynamic(Vector(e.out), Vector(m.d.in), iterated = false, None, physical = false)

  /** Connects from the output of a grandchild: skips a level of hierarchy. */
  final class FromGrandchild extends Reactor:
    val m = child(Middle())
    val s = child(Sink())
    connectDynamic(Vector(m.d.out), Vector(s.in), iterated = false, None, physical = false)

  /** Two reactions write `out` at one tag (1, then 2); `out -> r.in after 1 ms`. */
  final class TwoWrites extends Reactor:
    val out = output[Int]
    reaction(startup).effects(out)(out.set(1))
    reaction(startup).effects(out)(out.set(2))

  final class TwoWritesAfter extends Reactor:
    val w = child(TwoWrites())
    val r = child(Recv())
    connect(w.out, r.in, 1.ms)

  final class InputAsSource extends Reactor:
    val s = child(Sink())
    val t = child(Sink())
    connectDynamic(Vector(s.in), Vector(t.in), iterated = false, None, physical = false)

  final class Backwards extends Reactor:
    val a = child(Emit(1))
    val s = child(Sink())
    connectDynamic(Vector(s.in), Vector(a.out), iterated = false, None, physical = false)

  final class OutputAsDestination extends Reactor:
    val a = child(Emit(1))
    val b = child(Emit(2))
    connectDynamic(Vector(a.out), Vector(b.out), iterated = false, None, physical = false)

  final class TwoSources extends Reactor:
    val a = child(Emit(1))
    val b = child(Emit(2))
    val s = child(Sink())
    connect(a.out, s.in)
    connect(b.out, s.in)

  final class WriterAndConnection extends Reactor:
    val a = child(Emit(1))
    val out = output[Int]
    connect(a.out, out)
    reaction(startup).effects(out)(out.set(2))

  final class FanOut extends Reactor:
    val e = child(Emit(9))
    val r1 = child(Recv())
    val r2 = child(Recv())
    connect(e.out, r1.in)
    connect(e.out, r2.in)

  final class Gather3 extends Reactor:
    val in = multiInput[Int](3)
    val got = output[String]
    reaction(in).effects(got)(got.set(in.values.map(_.fold("-")(_.toString)).mkString(",")))

  final class Broadcast extends Reactor:
    val e = child(Emit(9))
    val g = child(Gather3())
    broadcast(e.out, g.in)

  /** Reads its input as a source, every 10 ms. */
  final class Looker extends Reactor:
    val in = input[Int]
    val t = timer(Duration.Zero, 10.ms)
    val got = output[String]
    reaction(t).uses(in).effects(got)(got.set(in.getOption.fold("absent")(_.toString)))

  final class LateRead extends Reactor:
    val e = child(Emit(9))
    val r = child(Looker())
    connect(e.out, r.in)

  def assemblyError(main: => Reactor): String =
    try
      Assembly.of(main)
      throw AssertionError("the assembly did not fail")
    catch case e: AssemblyError => e.getMessage

/** Steps of `features/003-connections`. */
trait ConnectionSteps extends World:
  import ConnectionSteps.*

  private def received: Vector[(Tag, Any)] = run.valuesOf("main.r.got")

  Given("""a counter connected to a doubler connected to a sink, with a direct connection""") {
    () => program = Some(() => Pipeline(None))
  }

  Given(
    """a counter connected to a doubler connected to a sink, with a connection after {duration}"""
  ) { (d: Duration) =>
    program = Some(() => Pipeline(Some(d)))
  }

  Then("""the program assembles with the connections {string}""") { (s: String) =>
    val asm = Assembly.of(program.get())
    val got = asm.edges.map(e => s"${asm.ports(e.src)} -> ${asm.ports(e.dst)}")
    Steps.equal(got, s.split(", ").toVector, "connections")
  }

  Given("""a connection from the input of one child to the input of another child""") { () =>
    program = Some(() => InputAsSource())
  }

  Given("""a connection from the output of one child to the output of another child""") { () =>
    program = Some(() => OutputAsDestination())
  }

  Given("""two children connected to the input of one sink""") { () =>
    program = Some(() => TwoSources())
  }

  Given("""a value that passes down into a composite and up out of it""") { () =>
    program = Some(() => PassThrough())
  }

  Given("""a connection from a child output to the input of a grandchild""") { () =>
    program = Some(() => ToGrandchild())
  }

  Then("""a connection from the output of a grandchild also fails with {string}""") { (s: String) =>
    val msg = assemblyError(FromGrandchild())
    Steps.check(msg.contains(s), s"error '$msg' lacks '$s'")
  }

  Given(
    """two reactions that write 1 and then 2 to one output at startup, connected after 1 ms"""
  ) { () =>
    program = Some(() => TwoWritesAfter())
  }

  Then("""assembly rejects the program with an error that contains {string}""") { (s: String) =>
    val msg = assemblyError(program.get())
    Steps.check(msg.contains(s), s"error '$msg' lacks '$s'")
  }

  Then("""a connection from a child input to a child output also fails with {string}""") {
    (s: String) =>
      val msg = assemblyError(Backwards())
      Steps.check(msg.contains(s), s"error '$msg' lacks '$s'")
  }

  Then("""an output written by a reaction and by a connection also has 2 sources""") { () =>
    val msg = assemblyError(WriterAndConnection())
    Steps.check(msg.contains("main.out has 2 sources"), msg)
  }

  Then("""the first value of port {string} is {int} at the tag {tagList}""") {
    (p: String, v: Int, ts: Vector[Tag]) =>
      Steps.equal(run.valuesOf(p).headOption, ts.headOption.map(_ -> v), s"first value of $p")
  }

  Given(
    """a source that is busy for {duration} at startup, then sends 42 over a physical connection"""
  ) { (b: Duration) =>
    program = Some(() => BusyLink(b, None, physical = true))
  }

  Given(
    """a source that is busy for {duration} at startup, then sends 42 over a physical connection after {duration}"""
  ) { (b: Duration, d: Duration) =>
    program = Some(() => BusyLink(b, Some(d), physical = true))
  }

  Given(
    """a source that is busy for {duration} at startup, then sends 42 over a direct connection"""
  ) { (b: Duration) =>
    program = Some(() => BusyLink(b, None, physical = false))
  }

  Given("""a timer at {duration} that sends 42 over a physical connection after {duration}""") {
    (at: Duration, d: Duration) => program = Some(() => TimedLink(at, d))
  }

  private def sentAt: Long =
    run
      .valuesOf("main.e.sentAt")
      .headOption
      .fold(sys.error("no send recorded"))(_._2.asInstanceOf[Long])

  Then("""the source sent at a physical time of at least {duration} after the start""") {
    (d: Duration) => Steps.check(sentAt >= d.toNanos, s"sent at $sentAt ns, before ${d.show}")
  }

  Then(
    """the linked receiver gets {int} at a tag no earlier than the physical time of sending plus {duration}"""
  ) { (v: Int, d: Duration) =>
    Steps.equal(received.map(_._2), Vector(v), "received values")
    val at = received.head._1
    Steps.check(
      at.time >= sentAt + d.toNanos,
      s"arrived at $at, before the physical send time $sentAt ns + ${d.show}"
    )
  }

  Then("""the linked receiver gets {int} at the tag {tagList}""") { (v: Int, ts: Vector[Tag]) =>
    Steps.equal(received, ts.map(_ -> v), "received")
  }

  Then(
    """for every delay from {duration} to {duration}, a connection after the delay delivers at the delayed tag"""
  ) { (from: Duration, to: Duration) =>
    val step = 1.ms.toNanos
    (from.toNanos to to.toNanos by step).map(Duration.nanos).foreach { d =>
      val r = family.runSync(Link(Some(d), physical = false), RunConfig(fast = true))
      val got = r.valuesOf("main.r.got")
      Steps.equal(got, Vector(Tag(0, 0).delay(d) -> 42), s"after ${d.show}")
      Steps.check(Ordering[Tag].gt(got.head._1, Tag(0, 0)), s"after ${d.show}: not later")
    }
  }

  Given("""an output that sends 9 at startup to two receivers""") { () =>
    program = Some(() => FanOut())
  }

  Then("""both receivers get {int} at the tag {tagList}""") { (v: Int, ts: Vector[Tag]) =>
    Steps.equal(run.valuesOf("main.r1.got"), ts.map(_ -> v), "r1")
    Steps.equal(run.valuesOf("main.r2.got"), ts.map(_ -> v), "r2")
  }

  Given("""an output that sends 9 at startup, broadcast to a multiport of width 3""") { () =>
    program = Some(() => Broadcast())
  }

  Then("""the multiport receives {string} at the tag {tagList}""") { (s: String, ts: Vector[Tag]) =>
    Steps.equal(run.valuesOf("main.g.got"), ts.map(_ -> s), "multiport")
  }

  Given("""an output that sends 9 at startup to a reader that looks every 10 ms""") { () =>
    program = Some(() => LateRead())
  }

  Then("""the reader sees {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.r.got").map(_._2), s.split(", ").toVector, "reader")
  }
