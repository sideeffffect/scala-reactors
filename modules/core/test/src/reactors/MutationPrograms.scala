package reactors

/* Programs with mutations: used by the scenarios of features/012-mutations and by the interplay
 * and supervision tests. */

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
  mutation(t) {
    val i = n.get
    val w = Mutation.create(s"w$i", Worker(i))
    val old = keep.fold(Vector.empty[Worker])(k => live.get.dropRight(k - 1))
    old.foreach(Mutation.delete(_))
    n.set(i + 1)
    live.set(live.get.drop(old.size) :+ w)
  }

/** On its first input, creates a worker and connects its own input to it (the value is already
  * present: the connection must carry it at the same tag).
  */
final class Lazy extends Reactor:
  val in = input[Int]
  val made = state(false)
  mutation(in) {
    if !made.get then
      val w = Mutation.create("w", Worker(100))
      Mutation.connect(in, w.in)
      made.set(true)
  }

final class LazyTop extends Reactor:
  val g = child(Ticker(10.ms))
  val l = child(Lazy())
  connect(g.out, l.in)

/** Connects a generator to a new worker at startup, disconnects it at the third tick. */
final class Rewire extends Reactor:
  val g = child(Ticker(10.ms))
  val w = state(Option.empty[Worker])
  mutation(startup).named("wire") {
    if w.get.isEmpty then
      val x = Mutation.create("w", Worker(1))
      Mutation.connect(g.out, x.in)
      w.set(Some(x))
  }
  val t = timer(20.ms)
  mutation(t).named("unwire") {
    w.get.foreach(x => Mutation.disconnect(g.out, x.in))
  }

/** Connects a new worker's output back to its input: a causality loop. */
final class Loop extends Reactor:
  mutation(startup) {
    val w = Mutation.create("w", Worker(1))
    Mutation.connect(w.out, w.in)
  }

/** Connects a new worker to an own output without declaring it. */
final class Undeclared extends Reactor:
  val out = output[Int]
  mutation(startup) {
    val w = Mutation.create("w", Worker(1))
    Mutation.connect(w.out, out)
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
  mutation(prime) {
    val p = prime.getOption.getOrElse(0)
    val tail: PortSet[Int] = last.get.fold(numbers.out)(_.out)
    val f = Mutation.create(s"f$p", Filter(p))
    Mutation.disconnect(tail, found.in)
    Mutation.connect(tail, f.in)
    Mutation.connect(f.out, found.in)
    last.set(Some(f))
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
