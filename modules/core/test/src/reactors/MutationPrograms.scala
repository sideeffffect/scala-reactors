package reactors

import language.experimental.captureChecking

import reactors.cap.*

/* Programs with mutations: used by the scenarios of features/012-mutations and by the interplay
 * and supervision tests. Programs that keep created reactors in state are in
 * `MutationProgramsDynamic.scala` (dynamic mutations). */

/** Writes `id * 10` at startup and `in + id` on each input. */
final class Worker(id: Int) extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  reaction(startup).effects(out)(out.set(id * 10))
  reaction(in).effects(out)(out.set(in.get + id))
  // Declares `out`, so it keeps its LF priority after the other two (a reaction that declares
  // nothing may share their level; the reference traces of feature 028 have the LF order).
  reaction(shutdown).effects(out)(())

/** Counts up on a timer. */
final class Ticker(period: Duration) extends Reactor:
  val out: Output[Int]^ = output[Int]
  val t: Timer^ = timer(Duration.Zero, period)
  val n: State.Of[Int, this.type]^ = state(0)
  reaction(t).effects(out).writes(n) {
    n.update(_ + 1)
    out.set(n.get)
  }

/** On its first input, creates a worker and connects its own input to it (the value is already
  * present: the connection must carry it at the same tag).
  */
final class Lazy extends Reactor:
  val in: Input[Int]^ = input[Int]
  val made: State.Of[Boolean, this.type]^ = state(false)
  mutation(in).writes(made) {
    if !made.get then
      val w = Mut.create("w", Worker(100))
      Mut.connect(in, w.in)
      made.set(true)
  }

final class LazyTop extends Reactor:
  val g: Ticker^ = child(Ticker(10.ms))
  val l: Lazy^ = child(Lazy())
  connect(g.out, l.in)

/** Connects a new worker's output back to its input: a causality loop. */
final class Loop extends Reactor:
  mutation(startup) {
    val w = Mut.create("w", Worker(1))
    Mut.connect(w.out, w.in)
  }

/** Emits `from`, `from + 1`, ... one per millisecond. */
final class Numbers(from: Int) extends Reactor:
  val out: Output[Int]^ = output[Int]
  val t: Timer^ = timer(Duration.Zero, 1.ms)
  val n: State.Of[Int, this.type]^ = state(from)
  reaction(t).effects(out).writes(n) {
    out.set(n.get)
    n.update(_ + 1)
  }

final class Filter(val prime: Int) extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  reaction(in).effects(out)(if in.get % prime != 0 then out.set(in.get))

final class Found extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  reaction(in).effects(out)(out.set(in.get))

/** Answers `2 * req` after `req` milliseconds (at startup when `req` is 0). */
final class Doubling(req: Int) extends Responder[Int]:
  val response: Output[Int]^ = output[Int]
  val later: LogicalAction[Unit]^ = logicalAction[Unit](req.ms)
  reaction(startup).effects(response, later) {
    if req == 0 then response.set(0) else later.schedule(())
  }
  reaction(later).effects(response)(response.set(2 * req))

/** Sends one request per millisecond. */
final class Requests(reqs: Vector[Int]) extends Reactor:
  val t: Timer^ = timer(Duration.Zero, 1.ms)
  val i: State.Of[Int, this.type]^ = state(0)
  val out: Output[Int]^ = output[Int]
  reaction(t).effects(out).writes(i) {
    if i.get < reqs.size then out.set(reqs(i.get))
    i.update(_ + 1)
  }

/** Sends 3, 0, 2, 1, 0, 4, 0 to a dynamic bank of capacity 2. */
final class BankTop extends Reactor:
  val reqs: Requests^ = child(Requests(Vector(3, 0, 2, 1, 0, 4, 0)))
  val bank: DynamicBank[Int, Int]^ = child(DynamicBank[Int, Int](2, Doubling(_)))
  connect(reqs.out, bank.in)

/** Static form of [[Undeclared]]: a mutation that connects into an own output it does not
  * declare does not compile (phase 3 compile-time proof; the old DSL failed at run time).
  */
val undeclaredStatic: String =
  """class Undeclared extends Reactor:
    |  val out: Output[Int]^ = output[Int]
    |  mutation(startup) {
    |    val w = Mut.create("w", reactors.Worker(1))
    |    Mut.connect(w.out, out)
    |  }
    |""".stripMargin
