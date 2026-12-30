package reactors

import language.experimental.captureChecking
import language.experimental.safe

/* Programs with mutations: used by the scenarios of features/012-mutations and by the interplay
 * and supervision tests. Capture-checked, safe mode. A mutation that connects an undeclared own output does not
 * compile (scenario of rule ConnectionAdded in features/012-mutations). */

/** Writes `id * 10` at startup and `in + id` on each input. */
final class Worker(id: Int) extends Stateless:
  val in: Input[Int] = Input[Int]
  val out: Output[Int] = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(out)((s, _) => (s, out := id * 10)),
    Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in) + id)),
    Reaction[S].on(shutdown)((s, _) => (s, Effects.none))
  )

/** Counts up on a timer. */
final class Ticker(period: Duration) extends Reactor:
  type S <: Shapes.N[S]
  def initial: S = Rec.of[S](n = 0)
  val out: Output[Int] = Output[Int]
  val t: Timer = Timer(Duration.Zero, period)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).effects(out)((s, _) => (s.withN(s.n + 1), out := s.n + 1))
  )

/** Creates worker `w<i>` at each tick and deletes `w<i-k>` when `keep = Some(k)`. */
final class Spawner(keep: Option[Int]) extends Reactor:
  type S <: Spawner.Shape[S]
  def initial: S = Rec.of[S](n = 0, live = Vector.empty[Worker ^ {}])
  val t: Timer = Timer(Duration.Zero, 10.ms)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).mutation { (s, _) =>
      val i = s.n
      val old: Vector[Worker ^ {}] = keep.fold(s.live.take(0))(k => s.live.dropRight(k - 1))
      val m = for
        w <- Mutation.create(s"w$i", Worker(i))
        _ <- Mutation.traverse(old)(w => Mutation.delete(w))
      yield w
      (s.withN(i + 1).withLive(s.live.drop(old.size) :+ m.value), m)
    }
  )

object Spawner:
  type Shape[S] = Rec {
    val n: Int; def withN(v: Int): S
    val live: Vector[Worker ^ {}]; def withLive(v: Vector[Worker ^ {}]): S
  }

/** On its first input, creates a worker and connects its own input to it (the value is already
  * present: the connection must carry it at the same tag).
  */
final class Lazy extends Reactor:
  type S <: Shapes.Made[S]
  def initial: S = Rec.of[S](made = false)
  val in: Input[Int] = Input[Int]
  override def inputs = Vector(in)
  override def reactions = Vector(
    Reaction[S].on(in).mutation { (s, _) =>
      if s.made then (s, Mutation.unit)
      else
        val m = for
          w <- Mutation.create("w", Worker(100))
          _ <- Mutation.connect(in, w.in)
        yield ()
        (s.withMade(true), m)
    }
  )

final class LazyTop extends Stateless:
  val ticker: Ticker = Ticker(10.ms)
  val lz: Lazy = Lazy()
  val g: Child.One[Ticker] = Child.named("g", ticker)
  val l: Child.One[Lazy] = Child.named("l", lz)
  override def children = Vector[Child[?]](g, l)
  override def connections = Vector(ticker.out ~> lz.in)

/** Connects a new worker's output back to its input: a causality loop. */
final class Loop extends Stateless:
  override def reactions = Vector(
    Reaction[S].on(startup).mutation { (s, _) =>
      (s, Mutation.create("w", Worker(1)).flatMap(w => Mutation.connect(w.out, w.in)))
    }
  )

/** Emits `from`, `from + 1`, ... one per millisecond. */
final class Numbers(from: Int) extends Reactor:
  type S <: Shapes.N[S]
  def initial: S = Rec.of[S](n = from)
  val out: Output[Int] = Output[Int]
  val t: Timer = Timer(Duration.Zero, 1.ms)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).effects(out)((s, _) => (s.withN(s.n + 1), out := s.n))
  )

final class Filter(val prime: Int) extends Stateless:
  val in: Input[Int] = Input[Int]
  val out: Output[Int] = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(in).effects(out) { (s, v) =>
      (s, Effects.when(v.get(in) % prime != 0)(out := v.get(in)))
    }
  )

final class Found extends Stateless:
  val in: Input[Int] = Input[Int]
  val out: Output[Int] = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in)))
  )

/** Answers `2 * req` after `req` milliseconds (at startup when `req` is 0). */
final class Doubling(req: Int) extends Responder[Int] with Stateless:
  val response: Output[Int] = Output[Int]
  val later: Action[Unit] = LogicalAction[Unit](req.ms)
  override def outputs = Vector(response)
  override def actions = Vector(later)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(response, later) { (s, _) =>
      (s, if req == 0 then response := 0 else later.scheduled(()))
    },
    Reaction[S].on(later).effects(response)((s, _) => (s, response := 2 * req))
  )

/** Sends one request per millisecond. */
final class Requests(reqs: Vector[Int]) extends Reactor:
  type S <: Rec { val i: Int; def withI(v: Int): S }
  def initial: S = Rec.of[S](i = 0)
  val t: Timer = Timer(Duration.Zero, 1.ms)
  val out: Output[Int] = Output[Int]
  override def timers = Vector(t)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(t).effects(out) { (s, _) =>
      (s.withI(s.i + 1), Effects.when(s.i < reqs.size)(out := reqs(s.i)))
    }
  )

/** Connects a generator to a new worker at startup, disconnects it at the third tick. The mutation
  * names the child port it connects with `connects` (no dependency, features/012).
  */
final class Rewire extends Reactor:
  type S <: Rec { val w: Option[Worker ^ {}]; def withW(v: Option[Worker ^ {}]): S }
  def initial: S = Rec.of[S](w = Option.empty[Worker ^ {}])
  val gR: Ticker = Ticker(10.ms)
  val g: Child.One[Ticker] = Child(gR)
  val t: Timer = Timer(20.ms)
  override def children = Vector(g)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S]
      .on(startup)
      .named("wire")
      .connects(gR.out)
      .mutation { (s, _) =>
        s.w match
          case Some(_) => (s, Mutation.unit)
          case None    =>
            val m = Mutation.create("w", Worker(1)).flatMap { x =>
              Mutation.connect(gR.out, x.in).map(_ => x)
            }
            (s.withW(Some(m.value)), m)
      },
    Reaction[S]
      .on(t)
      .named("unwire")
      .connects(gR.out)
      .mutation { (s, _) =>
        (s, s.w.fold(Mutation.unit)(x => Mutation.disconnect(gR.out, x.in)))
      }
  )

/** Sieve of Eratosthenes with a chain of filters that grows at run time (Savina `Sieve`). A number
  * that passes every filter is prime; a mutation one microstep later appends a filter for it.
  */
final class Sieve extends Reactor:
  type S <: Rec { val last: Option[Filter ^ {}]; def withLast(v: Option[Filter ^ {}]): S }
  def initial: S = Rec.of[S](last = Option.empty[Filter ^ {}])
  val numbersR: Numbers = Numbers(2)
  val foundR: Found = Found()
  val numbers: Child.One[Numbers] = Child(numbersR)
  val found: Child.One[Found] = Child(foundR)
  val prime: Action[Int] = LogicalAction[Int]()
  override def children = Vector(numbers, found)
  override def actions = Vector(prime)
  override def connections = Vector(numbersR.out ~> foundR.in)
  override def reactions = Vector(
    Reaction[S].on(foundR.out).effects(prime) { (s, v) =>
      (s, prime.scheduled(v.get(foundR.out)))
    },
    Reaction[S].on(prime).connects(numbersR.out, foundR.in).mutation { (s, v) =>
      val p = v(prime).getOrElse(0)
      // One branch per tail (the last filter or the numbers): a value of either port type would
      // mix their capture sets.
      val m = for
        f <- Mutation.create(s"f$p", Filter(p))
        _ <- s.last match
          case Some(l) => Mutation.disconnect(l.out, foundR.in) *> Mutation.connect(l.out, f.in)
          case None    =>
            Mutation.disconnect(numbersR.out, foundR.in) *> Mutation.connect(numbersR.out, f.in)
        _ <- Mutation.connect(f.out, foundR.in)
      yield f
      (s.withLast(Some(m.value)), m)
    }
  )

/** Sends 3, 0, 2, 1, 0, 4, 0 to a dynamic bank of capacity 2. */
final class BankTop extends Stateless:
  val reqsR: Requests = Requests(Vector(3, 0, 2, 1, 0, 4, 0))
  val bankR: DynamicBank[Int, Int] = DynamicBank[Int, Int](2, Doubling(_))
  val reqs: Child.One[Requests] = Child(reqsR)
  val bank: Child.One[DynamicBank[Int, Int]] = Child(bankR)
  override def children = Vector(reqs, bank)
  override def connections = Vector(reqsR.out ~> bankR.in)
