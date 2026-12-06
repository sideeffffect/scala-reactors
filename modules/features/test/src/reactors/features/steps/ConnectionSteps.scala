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

  final class InputAsSource extends Reactor:
    val s = child(Sink())
    val t = child(Sink())
    connect(s.in, t.in)

  final class Backwards extends Reactor:
    val a = child(Emit(1))
    val s = child(Sink())
    connect(s.in, a.out)

  final class OutputAsDestination extends Reactor:
    val a = child(Emit(1))
    val b = child(Emit(2))
    connect(a.out, b.out)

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

  Then("""the run ends at the tag {tagList}""") { (ts: Vector[Tag]) =>
    Steps.equal(Vector(run.finalTag), ts, "final tag")
  }

  Then("""the first value of port {string} is {int} at the tag {tagList}""") {
    (p: String, v: Int, ts: Vector[Tag]) =>
      Steps.equal(run.valuesOf(p).headOption, ts.headOption.map(_ -> v), s"first value of $p")
  }

  Given("""a source that sends 42 at startup over a physical connection""") { () =>
    program = Some(() => Link(None, physical = true))
  }

  Given("""a source that sends 42 at startup over a physical connection after {duration}""") {
    (d: Duration) => program = Some(() => Link(Some(d), physical = true))
  }

  Given("""a source that sends 42 at startup over a direct connection""") { () =>
    program = Some(() => Link(None, physical = false))
  }

  Then("""the linked receiver gets {int} at a tag after {tagList}""") { (v: Int, ts: Vector[Tag]) =>
    Steps.equal(received.map(_._2), Vector(v), "received values")
    Steps.check(Ordering[Tag].gt(received.head._1, ts.head), s"$received is not after ${ts.head}")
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
