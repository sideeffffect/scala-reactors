package literature.bank

import literature.Run
import reactors.*

/* Menard et al., "High-Performance Deterministic Concurrency Using Lingua Franca", TACO 2023,
 * Fig. 1 (actors) and Fig. 2 (reactors). */

/** Sends `value` once, `offset` after startup. */
final class User(offset: Duration, value: Double) extends Stateless:
  val out = Output[Double]
  val t = Timer(offset)

  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction(on = Vector(t), effects = Vector(out))((s, _) => (s, out := value))
  )

/** Keeps a balance; grants a change only if the balance stays non-negative. `log` reports each
  * request as (amount, granted, balance after).
  */
final class Account extends Reactor:
  type S <: Rec { val balance: Double; def withBalance(b: Double): S }
  def initial: S = Rec.of[S](balance = 0.0)

  val fromA = Input[Double]
  val fromB = Input[Double]
  val log = Output[(Double, Boolean, Double)]

  private def request(s: S, amount: Double): (S, Effects) =
    val next = s.balance + amount
    if next >= 0 then (s.withBalance(next), log := ((amount, true, next)))
    else (s, log := ((amount, false, s.balance)))

  override def inputs = Vector(fromA, fromB)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction(on = Vector(fromA), effects = Vector(log))((s, v) => request(s, v.get(fromA))),
    Reaction(on = Vector(fromB), effects = Vector(log))((s, v) => request(s, v.get(fromB)))
  )

/** Delays each value by `delay` of logical time with a logical action. */
final class ProxyDelay(delay: Duration) extends Stateless:
  val in = Input[Double]
  val out = Output[Double]
  val a = LogicalAction[Double](minDelay = delay)

  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def actions = Vector(a)
  override def reactions = Vector(
    Reaction(on = Vector(a), effects = Vector(out))((s, v) => (s, out := v.get(a))),
    Reaction(on = Vector(in), effects = Vector(a))((s, v) => (s, a.scheduled(v.get(in))))
  )

/** Fig. 2a: user A deposits 20 at 1 s, user B withdraws 10 at 2 s. */
final class Simple extends Stateless:
  val userA = Child(User(1.sec, 20.0))
  val userB = Child(User(2.sec, -10.0))
  val account = Child(Account())

  override def children = Vector(userA, userB, account)
  override def connections = Vector(
    userA(_.out) ~> account(_.fromA),
    userB(_.out) ~> account(_.fromB)
  )

/** Fig. 2c: the deposit goes through a 2 s proxy, so it arrives after the withdrawal. */
final class WithProxy extends Stateless:
  val userA = Child(User(1.sec, 20.0))
  val userB = Child(User(2.sec, -10.0))
  val proxy = Child(ProxyDelay(2.sec))
  val account = Child(Account())

  override def children = Vector(userA, userB, proxy, account)
  override def connections = Vector(
    userA(_.out) ~> proxy(_.in),
    proxy(_.out) ~> account(_.fromA),
    userB(_.out) ~> account(_.fromB)
  )

@main def bankMain(): Unit =
  Run.print(Run.fast(Simple(), 10.sec))
  Run.print(Run.fast(WithProxy(), 10.sec))
