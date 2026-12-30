package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/* Reactors of `features/012-mutations` that `MutationPrograms` does not have (capture-checked,
 * safe mode). A mutation names the child ports it connects with `connects` (no dependency, spec
 * 012, rule ConnectionAdded); a deleted child is a pure view (`c.reactor`). */

/** Sends `requests`, one per ms, to a dynamic bank of `capacity` doubling responders. */
final class BankOf(capacity: Int, requests: Vector[Int]) extends Stateless:
  val reqsR: Requests = Requests(requests)
  val bankR: DynamicBank[Int, Int] = DynamicBank[Int, Int](capacity, Doubling(_))
  val reqs: Child.One[Requests] = Child(reqsR)
  val bank: Child.One[DynamicBank[Int, Int]] = Child(bankR)
  override def children = Vector(reqs, bank)
  override def connections = Vector(reqsR.out ~> bankR.in)

/** At startup, creates two children with the same name. */
final class MutTwiceNamed extends Stateless:
  override def reactions = Vector(
    Reaction[S].on(startup).mutation { (s, _) =>
      (s, Mutation.create("w", Worker(1)) *> Mutation.create("w", Worker(2)).map(_ => ()))
    }
  )

/** A static child that contains a worker; at startup, the mutation deletes that grandchild. */
final class MutHolder extends Stateless:
  val w: Child.One[Worker] = Child(Worker(1))
  override def children = Vector(w)

final class MutDeleteGrandchild extends Stateless:
  val h: Child.One[MutHolder] = Child(MutHolder())
  override def children = Vector(h)
  override def reactions = Vector(
    Reaction[S].on(startup).deletes(h).mutation((s, _) => (s, Mutation.delete(h.reactor.w.reactor)))
  )

/** A child with a child of its own (a [[Worker]]) and a shutdown reaction. */
final class MutDeepHolder extends Stateless:
  val w: Child.One[Worker] = Child(Worker(7))
  override def children = Vector(w)
  override def reactions = Vector(
    Reaction[S].on(shutdown).named("on_shutdown")((s, _) => (s, Effects.none))
  )

/** At 10 ms, the mutation deletes `h`, which contains `h.w`; a timer keeps the program to 30 ms. */
final class MutDeleteSubtree extends Stateless:
  val h: Child.One[MutDeepHolder] = Child(MutDeepHolder())
  private val t: Timer = Timer(10.ms)
  private val k: Timer = Timer(30.ms)
  override def children = Vector(h)
  override def timers = Vector(t, k)
  override def reactions = Vector(
    Reaction[S].on(t).deletes(h).mutation((s, _) => (s, Mutation.delete(h.reactor))),
    Reaction[S].on(k)((s, _) => (s, Effects.none))
  )

/** A ticker feeds worker `s`; at startup a new worker is connected to `s.in` too. */
final class MutSecondSource extends Stateless:
  val gR: Ticker = Ticker(10.ms)
  val sR: Worker = Worker(1)
  val g: Child.One[Ticker] = Child(gR)
  val s: Child.One[Worker] = Child(sR)
  override def children = Vector(g, s)
  override def connections = Vector(gR.out ~> sR.in)
  override def reactions = Vector(
    Reaction[S].on(startup).connects(sR.in).mutation { (st, _) =>
      (st, Mutation.create("w", Worker(2)).flatMap(w => Mutation.connect(w.out, sR.in)))
    }
  )

/** At startup, disconnects a connection that does not exist. */
final class MutDisconnectMissing extends Stateless:
  val gR: Ticker = Ticker(10.ms)
  val sR: Worker = Worker(1)
  val g: Child.One[Ticker] = Child(gR)
  val s: Child.One[Worker] = Child(sR)
  override def children = Vector(g, s)
  override def reactions = Vector(
    Reaction[S].on(startup).connects(gR.out, sR.in).mutation { (st, _) =>
      (st, Mutation.disconnect(gR.out, sR.in))
    }
  )

/** A mutation triggered by an output of its child `g` (rejected at assembly). */
final class MutOnChildOutput extends Stateless:
  val gR: Ticker = Ticker(10.ms)
  val g: Child.One[Ticker] = Child.named("g", gR)
  override def children = Vector(g)
  override def reactions = Vector(
    Reaction[S].on(gR.out).mutation((s, _) => (s, Mutation.unit))
  )

/** A container whose structure the "for any" property changes from outside. */
final class MutContainer extends Stateless:
  override def reactions = Vector(
    Reaction[S].on(startup).mutation((s, _) => (s, Mutation.unit))
  )

/** A random structural change of [[MutScript]]. */
enum MutOp:
  case Create
  case Connect(from: Int, to: Int, delayed: Boolean)
  case Disconnect(k: Int)
  case Delete(k: Int)

/** Runs one random structural change per tick (every 5 ms): [[MutOp]]s on workers that a ticker
  * feeds. Undelayed connections go only from older to newer workers (no causality loop); a worker
  * input takes one source.
  */
final class MutScript(ops: Vector[MutOp]) extends Reactor:
  import MutOp as Op
  type S <: Rec {
    val step: Int; def withStep(v: Int): S
    val live: Vector[Worker ^ {}]; def withLive(v: Vector[Worker ^ {}]): S
    val fed: Vector[(Feed, Worker ^ {})]; def withFed(v: Vector[(Feed, Worker ^ {})]): S
  }

  /** The source of a feed: the ticker, or the output of a worker. */
  type Feed = Option[Worker ^ {}]
  def initial: S = Rec.of[S](
    step = 0,
    live = Vector.empty[Worker ^ {}],
    fed = Vector.empty[(Feed, Worker ^ {})]
  )
  val gR: Ticker = Ticker(5.ms)
  val g: Child.One[Ticker] = Child(gR)
  private val t: Timer = Timer(Duration.Zero, 5.ms)
  override def children = Vector(g)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).connects(gR.out).mutation { (s, _) =>
      val k = s.step
      val ws = s.live
      val cs = s.fed
      def free(w: Worker ^ {}) = !cs.exists(_._2 eq w)
      def sameFeed(a: Feed, b: Feed) = (a, b) match
        case (None, None)       => true
        case (Some(x), Some(y)) => x eq y
        case _                  => false
      def disconnect(f: Feed, to: Worker ^ {}): Mutation[Unit] = f match
        case None    => Mutation.disconnect(gR.out, to.in)
        case Some(w) => Mutation.disconnect(w.out, to.in)
      val next = s.withStep(k + 1)
      if k >= ops.size then (s, Mutation.unit)
      else
        ops(k) match
          case Op.Create =>
            val feed = k % 3 == 0
            val c = Mutation.create(s"w$k", Worker(k))
            val w = c.value
            val m = c *> (if feed then Mutation.connect(gR.out, w.in) else Mutation.unit)
            (next.withLive(ws :+ w).withFed(if feed then cs :+ (None -> w) else cs), m)
          case Op.Connect(i, j, delayed) if ws.nonEmpty =>
            val (a, b) = (ws(i % ws.size), ws(j % ws.size))
            val forward = ws.indexWhere(_ eq a) < ws.indexWhere(_ eq b)
            if !free(b) then (next, Mutation.unit)
            else if delayed || !forward then
              (next.withFed(cs :+ (Some(a) -> b)), Mutation.connect(a.out, b.in, 1.ms))
            else (next.withFed(cs :+ (Some(a) -> b)), Mutation.connect(a.out, b.in))
          case Op.Disconnect(c) if cs.nonEmpty =>
            val (from, to) = cs(c % cs.size)
            (
              next.withFed(cs.filterNot((f, w) => sameFeed(f, from) && (w eq to))),
              disconnect(from, to)
            )
          case Op.Delete(c) if ws.nonEmpty =>
            val w = ws(c % ws.size)
            (
              next
                .withLive(ws.filterNot(_ eq w))
                .withFed(cs.filterNot((f, x) => (x eq w) || sameFeed(f, Some(w)))),
              Mutation.delete(w)
            )
          case _ => (next, Mutation.unit)
    }
  )

/** At startup, the mutation deletes a member of a static bank. */
final class MutDeleteBankMember extends Stateless:
  val b: Bank[Worker] = Bank(2)(Worker(_))
  override def children = Vector(b)
  override def reactions = Vector(
    Reaction[S].on(startup).deletes(b).mutation((s, _) => (s, Mutation.delete(b(0))))
  )
