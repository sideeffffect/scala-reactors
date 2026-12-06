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
