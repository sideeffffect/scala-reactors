package reactors

import munit.ScalaCheckSuite
import org.scalacheck.Gen
import org.scalacheck.Prop.forAll

// Reactors for the mutation tests.

/** Writes `id * 10` at startup and `in + id` on each input. */
final class Worker(id: Int) extends Reactor:
  val in = input[Int]
  val out = output[Int]
  reaction(startup).effects(out)(out.set(id * 10))
  reaction(in).effects(out)(out.set(in.get + id))
  reaction(shutdown)(())

/** Counts up on a timer. */
final class Ticker(period: Duration) extends Reactor:
  val out = output[Int]
  val t = timer(Duration.Zero, period)
  val n = state(0)
  reaction(t).effects(out) {
    n.update(_ + 1)
    out.set(n.get)
  }

/** Creates worker `w<i>` at each tick and deletes `w<i-k>` when `keep = Some(k)`. */
final class Spawner(keep: Option[Int]) extends Reactor:
  val t = timer(Duration.Zero, 10.ms)
  val n = state(0)
  val live = state(Vector.empty[Worker])
  mutation(t) { v =>
    val i = v(n)
    for
      w <- Mutation.create(s"w$i", Worker(i))
      old = keep.fold(Vector.empty[Worker])(k => v(live).dropRight(k - 1))
      _ <- Mutation.traverse(old)(Mutation.delete)
      _ <- Mutation.effects((n := i + 1) ++ (live := v(live).drop(old.size) :+ w))
    yield ()
  }

/** On its first input, creates a worker and connects its own input to it (the value is already
  * present: the connection must carry it at the same tag).
  */
final class Lazy extends Reactor:
  val in = input[Int]
  val made = state(false)
  mutation(in) { v =>
    if v(made) then Mutation.unit
    else
      for
        w <- Mutation.create("w", Worker(100))
        _ <- Mutation.connect(in, w.in)
        _ <- Mutation.effects(made := true)
      yield ()
  }

final class LazyTop extends Reactor:
  val g = child(Ticker(10.ms))
  val l = child(Lazy())
  connect(g.out, l.in)

/** Connects a generator to a new worker at startup, disconnects it at the third tick. */
final class Rewire extends Reactor:
  val g = child(Ticker(10.ms))
  val w = state(Option.empty[Worker])
  mutation(startup).named("wire") { v =>
    v(w) match
      case Some(_) => Mutation.unit
      case None    =>
        Mutation.create("w", Worker(1)).flatMap { x =>
          Mutation.connect(g.out, x.in) *> Mutation.effects(w := Some(x))
        }
  }
  val t = timer(20.ms)
  mutation(t).named("unwire") { v =>
    v(w).fold(Mutation.unit)(x => Mutation.disconnect(g.out, x.in))
  }

/** Connects a new worker's output back to its input: a causality loop. */
final class Loop extends Reactor:
  mutation(startup) { _ =>
    Mutation.create("w", Worker(1)).flatMap(w => Mutation.connect(w.out, w.in))
  }

/** Connects a new worker to an own output without declaring it. */
final class Undeclared extends Reactor:
  val out = output[Int]
  mutation(startup) { _ =>
    Mutation.create("w", Worker(1)).flatMap(w => Mutation.connect(w.out, out))
  }

/** Behaviour of mutations that every runtime must have. Each runtime's tests extend it. */
abstract class MutationContract extends ScalaCheckSuite:

  def runSync(main: Reactor, cfg: RunConfig): RunResult

  override def scalaCheckTestParameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(30).withMaxSize(8)

  private def fast(ms: Int) = RunConfig(fast = true, timeout = Some(ms.ms))
  private def rel(ms: Int) = Tag(ms.ms.toNanos, 0)

  /** (tag in ms, reaction) of each trace entry. */
  private def steps(r: RunResult): Vector[(Long, String)] =
    r.trace.map(e => (e.tag.time / 1_000_000) -> e.reaction)

  test("mutation: a created reactor runs startup at the creation tag, after the mutation"):
    val r = runSync(Spawner(None), fast(25))
    val got = steps(r).filterNot(_._2.endsWith("reaction_3"))
    assertEquals(
      got,
      Vector(
        0L -> "main.reaction_1",
        0L -> "main.w0.reaction_1",
        10L -> "main.reaction_1",
        10L -> "main.w1.reaction_1",
        20L -> "main.reaction_1",
        20L -> "main.w2.reaction_1"
      )
    )
    assertEquals(r.valuesOf("main.w2.out"), Vector(rel(20) -> 20))
    // Every live worker shuts down at the final tag (20 ms, microstep 1: the queue ran empty).
    assertEquals(r.finalTag, Tag(20.ms.toNanos, 1))
    val last = r.trace.filter(_.tag == r.finalTag).map(_.reaction).toSet
    assertEquals(last, Set("main.w0.reaction_3", "main.w1.reaction_3", "main.w2.reaction_3"))

  test("mutation: a deleted reactor runs shutdown at the deletion tag and is gone after it"):
    val r = runSync(Spawner(Some(1)), fast(25))
    val shut = steps(r).filter(_._2.endsWith("reaction_3"))
    assertEquals(
      shut,
      Vector(10L -> "main.w0.reaction_3", 20L -> "main.w1.reaction_3", 20L -> "main.w2.reaction_3")
    )
    assert(!steps(r).exists((t, n) => n.startsWith("main.w0.") && t > 10), steps(r).toString)

  test("mutation: a new connection carries a value already present at the tag"):
    val r = runSync(LazyTop(), fast(25))
    assertEquals(
      r.valuesOf("main.l.w.out"),
      Vector(rel(0) -> 1000, rel(0) -> 101, rel(10) -> 102, rel(20) -> 103)
    )

  test("mutation: connect at startup, disconnect later"):
    val r = runSync(Rewire(), fast(45))
    assertEquals(
      r.valuesOf("main.w.out"),
      Vector(rel(0) -> 10, rel(0) -> 2, rel(10) -> 3)
    )

  test("mutation: a connection that closes a causality loop is rejected"):
    val e = intercept[ReactorError](runSync(Loop(), fast(10)))
    assert(e.getMessage.contains("causality loop"), e.getMessage)

  test("mutation: an own output must be declared as an effect"):
    val e = intercept[ReactorError](runSync(Undeclared(), fast(10)))
    assert(e.getMessage.contains("not among its effects"), e.getMessage)

  test("mutation: a mutation that reads a contained reactor's output is a causality loop"):
    final class Bad extends Reactor:
      val g = child(Ticker(10.ms))
      mutation(g.out)(_ => Mutation.unit)
    val e = intercept[AssemblyError](runSync(Bad(), fast(10)))
    assert(e.getMessage.contains("causality loop"), e.getMessage)

  test("mutation: workers > 1 give the trace of one worker"):
    forAll(Gen.choose(1, 4), Gen.oneOf(2, 4, 8)) { (k, w) =>
      val seq = runSync(Spawner(Some(k)), fast(95))
      val par = runSync(Spawner(Some(k)), fast(95).copy(workers = w))
      assertEquals(par.trace, seq.trace)
    }
