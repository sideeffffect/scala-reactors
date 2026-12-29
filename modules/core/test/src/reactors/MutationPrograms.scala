package reactors

/* Programs with mutations: used by the scenarios of features/012-mutations and by the interplay
 * and supervision tests. */

/** Writes `id * 10` at startup and `in + id` on each input. */
final class Worker(id: Int) extends Stateless:
  val in = Input[Int]
  val out = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := id * 10)),
    Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in) + id)),
    Reaction[S](on = Vector(shutdown))((s, _) => (s, Effects.none))
  )

/** Counts up on a timer. */
final class Ticker(period: Duration) extends Reactor:
  type S <: Shapes.N[S]
  def initial: S = Rec.of[S](n = 0)
  val out = Output[Int]
  val t = Timer(Duration.Zero, period)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s.withN(s.n + 1), out := s.n + 1))
  )

/** Creates worker `w<i>` at each tick and deletes `w<i-k>` when `keep = Some(k)`. */
final class Spawner(keep: Option[Int]) extends Reactor:
  type S <: Spawner.Shape[S]
  def initial: S = Rec.of[S](n = 0, live = Vector.empty[Worker])
  val t = Timer(Duration.Zero, 10.ms)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(t)) { (s, _) =>
      val i = s.n
      val old = keep.fold(Vector.empty[Worker])(k => s.live.dropRight(k - 1))
      val m = for
        w <- Mutation.create(s"w$i", Worker(i))
        _ <- Mutation.traverse(old)(Mutation.delete)
      yield w
      (s.withN(i + 1).withLive(s.live.drop(old.size) :+ m.value), m)
    }
  )

object Spawner:
  type Shape[S] = Rec {
    val n: Int; def withN(v: Int): S
    val live: Vector[Worker]; def withLive(v: Vector[Worker]): S
  }

/** On its first input, creates a worker and connects its own input to it (the value is already
  * present: the connection must carry it at the same tag).
  */
final class Lazy extends Reactor:
  type S <: Shapes.Made[S]
  def initial: S = Rec.of[S](made = false)
  val in = Input[Int]
  override def inputs = Vector(in)
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(in)) { (s, _) =>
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
  val g = Child(Ticker(10.ms))
  val l = Child(Lazy())
  override def children = Vector(g, l)
  override def connections = Vector(g(_.out) ~> l(_.in))

/** Connects a generator to a new worker at startup, disconnects it at the third tick. */
final class Rewire extends Reactor:
  type S <: Rec { val w: Option[Worker]; def withW(v: Option[Worker]): S }
  def initial: S = Rec.of[S](w = Option.empty[Worker])
  val g = Child(Ticker(10.ms))
  val t = Timer(20.ms)
  override def children = Vector(g)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction
      .mutation[S](on = Vector(startup)) { (s, _) =>
        s.w match
          case Some(_) => (s, Mutation.unit)
          case None    =>
            val m = Mutation.create("w", Worker(1)).flatMap { x =>
              Mutation.connect(g(_.out), x.in).map(_ => x)
            }
            (s.withW(Some(m.value)), m)
      }
      .named("wire"),
    Reaction
      .mutation[S](on = Vector(t)) { (s, _) =>
        (s, s.w.fold(Mutation.unit)(x => Mutation.disconnect(g(_.out), x.in)))
      }
      .named("unwire")
  )

/** Connects a new worker's output back to its input: a causality loop. */
final class Loop extends Stateless:
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(startup)) { (s, _) =>
      (s, Mutation.create("w", Worker(1)).flatMap(w => Mutation.connect(w.out, w.in)))
    }
  )

/** Connects a new worker to an own output without declaring it. */
final class Undeclared extends Stateless:
  val out = Output[Int]
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(startup)) { (s, _) =>
      (s, Mutation.create("w", Worker(1)).flatMap(w => Mutation.connect(w.out, out)))
    }
  )

/** Emits `from`, `from + 1`, ... one per millisecond. */
final class Numbers(from: Int) extends Reactor:
  type S <: Shapes.N[S]
  def initial: S = Rec.of[S](n = from)
  val out = Output[Int]
  val t = Timer(Duration.Zero, 1.ms)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s.withN(s.n + 1), out := s.n))
  )

final class Filter(val prime: Int) extends Stateless:
  val in = Input[Int]
  val out = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(in), effects = Vector(out)) { (s, v) =>
      (s, Effects.when(v.get(in) % prime != 0)(out := v.get(in)))
    }
  )

final class Found extends Stateless:
  val in = Input[Int]
  val out = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in)))
  )

/** Sieve of Eratosthenes with a chain of filters that grows at run time (Savina `Sieve`). A number
  * that passes every filter is prime; a mutation one microstep later appends a filter for it.
  */
final class Sieve extends Reactor:
  type S <: Rec { val last: Option[Filter]; def withLast(v: Option[Filter]): S }
  def initial: S = Rec.of[S](last = Option.empty[Filter])
  val numbers = Child(Numbers(2))
  val found = Child(Found())
  val prime = LogicalAction[Int]()
  override def children = Vector(numbers, found)
  override def actions = Vector(prime)
  override def connections = Vector(numbers(_.out) ~> found(_.in))
  override def reactions = Vector(
    Reaction[S](on = Vector(found(_.out)), effects = Vector(prime)) { (s, v) =>
      (s, prime.scheduled(v.get(found(_.out))))
    },
    Reaction.mutation[S](on = Vector(prime)) { (s, v) =>
      val p = v(prime).getOrElse(0)
      val tail: PortSet[Int] = s.last.fold[PortSet[Int]](numbers(_.out))(_.out)
      val m = for
        f <- Mutation.create(s"f$p", Filter(p))
        _ <- Mutation.disconnect(tail, found(_.in))
        _ <- Mutation.connect(tail, f.in)
        _ <- Mutation.connect(f.out, found(_.in))
      yield f
      (s.withLast(Some(m.value)), m)
    }
  )

/** Answers `2 * req` after `req` milliseconds (at startup when `req` is 0). */
final class Doubling(req: Int) extends Responder[Int] with Stateless:
  val response = Output[Int]
  val later = LogicalAction[Unit](req.ms)
  override def outputs = Vector(response)
  override def actions = Vector(later)
  override def reactions = Vector(
    Reaction[S](on = Vector(startup), effects = Vector(response, later)) { (s, _) =>
      (s, if req == 0 then response := 0 else later.scheduled(()))
    },
    Reaction[S](on = Vector(later), effects = Vector(response))((s, _) => (s, response := 2 * req))
  )

/** Sends one request per millisecond. */
final class Requests(reqs: Vector[Int]) extends Reactor:
  type S <: Rec { val i: Int; def withI(v: Int): S }
  def initial: S = Rec.of[S](i = 0)
  val t = Timer(Duration.Zero, 1.ms)
  val out = Output[Int]
  override def timers = Vector(t)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(t), effects = Vector(out)) { (s, _) =>
      (s.withI(s.i + 1), Effects.when(s.i < reqs.size)(out := reqs(s.i)))
    }
  )

/** Sends 3, 0, 2, 1, 0, 4, 0 to a dynamic bank of capacity 2. */
final class BankTop extends Stateless:
  val reqs = Child(Requests(Vector(3, 0, 2, 1, 0, 4, 0)))
  val bank = Child(DynamicBank[Int, Int](2, Doubling(_)))
  override def children = Vector(reqs, bank)
  override def connections = Vector(reqs(_.out) ~> bank(_.in))
