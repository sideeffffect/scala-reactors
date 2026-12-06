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

/** Emits `from`, `from + 1`, ... one per millisecond. */
final class Numbers(from: Int) extends Reactor:
  val out = output[Int]
  val t = timer(Duration.Zero, 1.ms)
  val n = state(from)
  reaction(t).effects(out) {
    out.set(n.get)
    n.update(_ + 1)
  }

final class Filter(val prime: Int) extends Reactor:
  val in = input[Int]
  val out = output[Int]
  reaction(in).effects(out)(if in.get % prime != 0 then out.set(in.get))

final class Found extends Reactor:
  val in = input[Int]
  val out = output[Int]
  reaction(in).effects(out)(out.set(in.get))

/** Sieve of Eratosthenes with a chain of filters that grows at run time (Savina `Sieve`). A number
  * that passes every filter is prime; a mutation one microstep later appends a filter for it.
  */
final class Sieve extends Reactor:
  val numbers = child(Numbers(2))
  val found = child(Found())
  val prime = logicalAction[Int]()
  val last = state(Option.empty[Filter])
  connect(numbers.out, found.in)
  reaction(found.out).effects(prime)(prime.schedule(found.out.get))
  mutation(prime) { v =>
    val p = v(prime).getOrElse(0)
    val tail: PortSet[Int] = v(last).fold(numbers.out)(_.out)
    for
      f <- Mutation.create(s"f$p", Filter(p))
      _ <- Mutation.disconnect(tail, found.in)
      _ <- Mutation.connect(tail, f.in)
      _ <- Mutation.connect(f.out, found.in)
      _ <- Mutation.effects(last := Some(f))
    yield ()
  }

/** Answers `2 * req` after `req` milliseconds (at startup when `req` is 0). */
final class Doubling(req: Int) extends Responder[Int]:
  val response = output[Int]
  val later = logicalAction[Unit](req.ms)
  reaction(startup).effects(response, later) {
    if req == 0 then response.set(0) else later.schedule(())
  }
  reaction(later).effects(response)(response.set(2 * req))

/** Sends one request per millisecond. */
final class Requests(reqs: Vector[Int]) extends Reactor:
  val t = timer(Duration.Zero, 1.ms)
  val i = state(0)
  val out = output[Int]
  reaction(t).effects(out) {
    if i.get < reqs.size then out.set(reqs(i.get))
    i.update(_ + 1)
  }

/** Sends 3, 0, 2, 1, 0, 4, 0 to a dynamic bank of capacity 2. */
final class BankTop extends Reactor:
  val reqs = child(Requests(Vector(3, 0, 2, 1, 0, 4, 0)))
  val bank = child(DynamicBank[Int, Int](2, Doubling(_)))
  connect(reqs.out, bank.in)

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

  test("mutation: the sieve grows a filter per prime"):
    val r = runSync(Sieve(), fast(60))
    val primes = r.valuesOf("main.found.out").map(_._2)
    assertEquals(primes, Vector(2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53, 59, 61))
    assertEquals(runSync(Sieve(), fast(60).copy(workers = 4)).trace, r.trace)

  test("mutation: a dynamic bank spawns per request within its capacity, in FIFO order"):
    val r = runSync(BankTop(), fast(30))
    // t0: 3 -> slot 0 (answers at 3). t1: 0 -> slot 1, answers at once. t2: 2 -> slot 1 (freed
    // at (1, 1)), answers at 4. t3: 1 waits; slot 0 answers 6 and is freed, 1 starts there at
    // (3, 1), answers at 4. t4: 0 waits; slots 0 and 1 answer 2 and 4; 0 starts at (4, 1) and
    // answers at once. t5: 4 -> slot 0 (answers at 9). t6: 0 -> slot 1, answers at once.
    assertEquals(
      r.valuesOf("main.bank.out").map((t, v) => (t.time / 1_000_000, t.microstep, v)),
      Vector(
        (1L, 0L, Vector(0)),
        (3L, 0L, Vector(6)),
        (4L, 0L, Vector(2, 4)),
        (4L, 1L, Vector(0)),
        (6L, 0L, Vector(0)),
        (9L, 0L, Vector(8))
      )
    )
    assertEquals(runSync(BankTop(), fast(30).copy(workers = 4)).trace, r.trace)

  test("mutation: workers > 1 give the trace of one worker"):
    forAll(Gen.choose(1, 4), Gen.oneOf(2, 4, 8)) { (k, w) =>
      val seq = runSync(Spawner(Some(k)), fast(95))
      val par = runSync(Spawner(Some(k)), fast(95).copy(workers = w))
      assertEquals(par.trace, seq.trace)
    }
