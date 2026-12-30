package reactors

/* Mutation programs that stay on the old API, not capture-checked:
 * - `Rewire`, `Sieve`: a mutation that connects a port of a child would need that port declared
 *   (`uses`), which adds a dependency and can change the schedule;
 * - `Undeclared`: tests the run-time check of an undeclared port, which capture checking
 *   rejects at compile time;
 * - `BankTop`: `DynamicBank` is kernel code (not capture-checked). */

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

/** Sends 3, 0, 2, 1, 0, 4, 0 to a dynamic bank of capacity 2. */
final class BankTop extends Stateless:
  val reqs = Child(Requests(Vector(3, 0, 2, 1, 0, 4, 0)))
  val bank = Child(DynamicBank[Int, Int](2, Doubling(_)))
  override def children = Vector(reqs, bank)
  override def connections = Vector(reqs(_.out) ~> bank(_.in))

/** Connects a new worker to an own output without declaring it. */
final class Undeclared extends Stateless:
  val out = Output[Int]
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction.mutation[S](on = Vector(startup)) { (s, _) =>
      (s, Mutation.create("w", Worker(1)).flatMap(w => Mutation.connect(w.out, out)))
    }
  )
