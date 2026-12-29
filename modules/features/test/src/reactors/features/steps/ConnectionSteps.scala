package reactors.features.steps

import reactors.*
import reactors.features.Steps

/** Reactors of `features/003-connections`. */
object ConnectionSteps:

  /** Sends `v` at startup. */
  final class Emit(v: Int) extends Stateless:
    val out = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := v))
    )

  /** Copies its input to `got`, in a reaction named `recv`. */
  final class Recv extends Stateless:
    val in = Input[Int]
    val got = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) => (s, got := v.get(in)))
        .named("recv")
    )

  /** `from ~> to`: direct, after `delay`, or physical (with an optional delay). */
  private def link(
      from: PortSet[?],
      to: PortSet[?],
      delay: Option[Duration],
      physical: Boolean
  ): Connection =
    val c = delay.fold(from ~> to)((from ~> to).after)
    if physical then c.asPhysical else c

  /** `e.out` to `r.in`: direct, after `delay`, or physical (with an optional delay). */
  final class Link(delay: Option[Duration], physical: Boolean) extends Stateless:
    val e = Child(Emit(42))
    val r = Child(Recv())
    override def children = Vector(e, r)
    override def connections = Vector(link(e(_.out), r(_.in), delay, physical))

  /** `busy` at startup takes the time [[BusyEmit.cost]] gives it under a virtual clock; then a
    * second reaction records the physical time of sending (since the start) in `sentAt` and sends 42.
    */
  final class BusyEmit extends Stateless:
    val out = Output[Int]
    val sentAt = Output[Long]
    override def outputs = Vector(out, sentAt)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup))((s, _) => (s, Effects.none)).named("busy"),
      Reaction[S](on = Vector(startup), effects = Vector(out, sentAt)) { (s, v) =>
        (s, (sentAt := v.physicalTime - v.startTime) ++ (out := 42))
      }.named("send")
    )

  object BusyEmit:
    /** `busy` of the sender `main.e` takes `d`. */
    def cost(d: Duration): (String, Tag) => Duration =
      (f, _) => if f == "main.e.busy" then d else Duration.Zero

  /** A busy sender linked to `r.in`: direct, after `delay`, or physical. */
  final class BusyLink(delay: Option[Duration], physical: Boolean) extends Stateless:
    val e = Child(BusyEmit())
    val r = Child(Recv())
    override def children = Vector(e, r)
    override def connections = Vector(link(e(_.out), r(_.in), delay, physical))

  /** Sends 42 at `at` (a timer) over a physical connection after `delay`. */
  final class TimedEmit(at: Duration) extends Stateless:
    val out = Output[Int]
    val t = Timer(at)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s, out := 42))
    )

  final class TimedLink(at: Duration, delay: Duration) extends Stateless:
    val e = Child(TimedEmit(at))
    val r = Child(Recv())
    override def children = Vector(e, r)
    override def connections = Vector(link(e(_.out), r(_.in), Some(delay), physical = true))

  /** A composite: `in -> d.in` (down), `d.out -> out` (up). LF `Hierarchy.lf`, `SendingInside`. */
  final class Middle extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    val d = Child(Doubler())
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def children = Vector(d)
    override def connections = Vector(in ~> d(_.in), d(_.out) ~> out)

  /** `e.out -> m.in`, `m.out -> r.in`: a value passes down and up through `m`. */
  final class PassThrough extends Stateless:
    val e = Child(Emit(21))
    val m = Child(Middle())
    val r = Child(Recv())
    override def children = Vector(e, m, r)
    override def connections = Vector(e(_.out) ~> m(_.in), m(_.out) ~> r(_.in))

  /** Connects to the input of a grandchild: skips a level of hierarchy. */
  final class ToGrandchild extends Stateless:
    val e = Child(Emit(1))
    val m = Child(Middle())
    override def children = Vector(e, m)
    override def connections = Vector(e(_.out) ~> m(_.d)(_.in))

  /** Connects from the output of a grandchild: skips a level of hierarchy. */
  final class FromGrandchild extends Stateless:
    val m = Child(Middle())
    val s = Child(Sink())
    override def children = Vector(m, s)
    override def connections = Vector(m(_.d)(_.out) ~> s(_.in))

  /** Two reactions write `out` at one tag (1, then 2); `out -> r.in after 1 ms`. */
  final class TwoWrites extends Stateless:
    val out = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 1)),
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 2))
    )

  final class TwoWritesAfter extends Stateless:
    val w = Child(TwoWrites())
    val r = Child(Recv())
    override def children = Vector(w, r)
    override def connections = Vector((w(_.out) ~> r(_.in)).after(1.ms))

  final class InputAsSource extends Stateless:
    val s = Child(Sink())
    val t = Child(Sink())
    override def children = Vector(s, t)
    override def connections = Vector(s(_.in) ~> t(_.in))

  final class Backwards extends Stateless:
    val a = Child(Emit(1))
    val s = Child(Sink())
    override def children = Vector(a, s)
    override def connections = Vector(s(_.in) ~> a(_.out))

  final class OutputAsDestination extends Stateless:
    val a = Child(Emit(1))
    val b = Child(Emit(2))
    override def children = Vector(a, b)
    override def connections = Vector(a(_.out) ~> b(_.out))

  final class TwoSources extends Stateless:
    val a = Child(Emit(1))
    val b = Child(Emit(2))
    val s = Child(Sink())
    override def children = Vector(a, b, s)
    override def connections = Vector(a(_.out) ~> s(_.in), b(_.out) ~> s(_.in))

  final class WriterAndConnection extends Stateless:
    val a = Child(Emit(1))
    val out = Output[Int]
    override def outputs = Vector(out)
    override def children = Vector(a)
    override def connections = Vector(a(_.out) ~> out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 2))
    )

  final class FanOut extends Stateless:
    val e = Child(Emit(9))
    val r1 = Child(Recv())
    val r2 = Child(Recv())
    override def children = Vector(e, r1, r2)
    override def connections = Vector(e(_.out) ~> r1(_.in), e(_.out) ~> r2(_.in))

  final class Gather3 extends Stateless:
    val in = MultiPort.input[Int](3)
    val got = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(in), effects = Vector(got))((s, v) =>
        (s, got := v.values(in).map(_.fold("-")(_.toString)).mkString(","))
      )
    )

  final class Broadcast extends Stateless:
    val e = Child(Emit(9))
    val g = Child(Gather3())
    override def children = Vector(e, g)
    override def connections = Vector((e(_.out) ~> g(_.in)).asBroadcast)

  /** Reads its input as a source, every 10 ms. */
  final class Looker extends Stateless:
    val in = Input[Int]
    val t = Timer(Duration.Zero, 10.ms)
    val got = Output[String]
    override def inputs = Vector(in)
    override def timers = Vector(t)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), uses = Vector(in), effects = Vector(got))((s, v) =>
        (s, got := v(in).fold("absent")(_.toString))
      )
    )

  final class LateRead extends Stateless:
    val e = Child(Emit(9))
    val r = Child(Looker())
    override def children = Vector(e, r)
    override def connections = Vector(e(_.out) ~> r(_.in))

  def assemblyError(main: => Reactor): String =
    try
      val _ = Assembly.of(main)
      throw AssertionError("the assembly did not fail")
    catch case e: AssemblyError => e.getMessage

/** Steps of `features/003-connections`. */
trait ConnectionSteps extends VirtualClockSteps:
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
    val got = asm.edges.map(e => s"${asm.portFqn(e.src)} -> ${asm.portFqn(e.dst)}")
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
    bodyCost = BusyEmit.cost(b)
    program = Some(() => BusyLink(None, physical = true))
  }

  Given(
    """a source that is busy for {duration} at startup, then sends 42 over a physical connection after {duration}"""
  ) { (b: Duration, d: Duration) =>
    bodyCost = BusyEmit.cost(b)
    program = Some(() => BusyLink(Some(d), physical = true))
  }

  Given(
    """a source that is busy for {duration} at startup, then sends 42 over a direct connection"""
  ) { (b: Duration) =>
    bodyCost = BusyEmit.cost(b)
    program = Some(() => BusyLink(None, physical = false))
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
