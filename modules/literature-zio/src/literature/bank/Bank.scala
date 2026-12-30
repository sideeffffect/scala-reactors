package literature.bank

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/* Menard et al., "High-Performance Deterministic Concurrency Using Lingua Franca", TACO 2023,
 * Fig. 1 (actors) and Fig. 2 (reactors). */

/** Sends `value` once, `offset` after startup. */
final class User(offset: Duration, value: Double) extends Stateless:
  val out: Output[Double] = Output[Double]
  val t: Timer = Timer(offset)

  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).effects(out)((s, _) => (s, out := value))
  )

/** Keeps a balance; grants a change only if the balance stays non-negative. `log` reports each
  * request as (amount, granted, balance after).
  */
final class Account extends Reactor:
  type S <: Account.Shape[S]
  def initial: S = Rec.of[S](balance = 0.0)

  val fromA: Input[Double] = Input[Double]
  val fromB: Input[Double] = Input[Double]
  val log: Output[(Double, Boolean, Double)] = Output[(Double, Boolean, Double)]

  override def inputs = Vector(fromA, fromB)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(fromA).effects(log)((s, v) => Account.request(s, v.get(fromA), log)),
    Reaction[S].on(fromB).effects(log)((s, v) => Account.request(s, v.get(fromB), log))
  )

object Account:
  type Shape[S] = Rec { val balance: Double; def withBalance(b: Double): S }

  /** Grants `amount` if the balance stays non-negative; reports the request on `log`. */
  def request[S <: Shape[S]](
      s: S,
      amount: Double,
      log: Output[(Double, Boolean, Double)]^
  ): (S, Effects^{log}) =
    val next = s.balance + amount
    if next >= 0 then (s.withBalance(next), log := ((amount, true, next)))
    else (s, log := ((amount, false, s.balance)))

/** Delays each value by `delay` of logical time with a logical action. */
final class ProxyDelay(delay: Duration) extends Stateless:
  val in: Input[Double] = Input[Double]
  val out: Output[Double] = Output[Double]
  val a: Action[Double] = LogicalAction[Double](minDelay = delay)

  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def actions = Vector(a)
  override def reactions = Vector(
    Reaction[S].on(a).effects(out)((s, v) => (s, out := v.get(a))),
    Reaction[S].on(in).effects(a)((s, v) => (s, a.scheduled(v.get(in))))
  )

/** Fig. 2a: user A deposits 20 at 1 s, user B withdraws 10 at 2 s. */
final class Simple extends Stateless:
  val userAR: User = User(1.sec, 20.0)
  val userA: Child.One[User] = Child(userAR)
  val userBR: User = User(2.sec, -10.0)
  val userB: Child.One[User] = Child(userBR)
  val accountR: Account = Account()
  val account: Child.One[Account] = Child(accountR)

  override def children = Vector(userA, userB, account)
  override def connections = Vector(
    userAR.out ~> accountR.fromA,
    userBR.out ~> accountR.fromB
  )

/** Fig. 2c: the deposit goes through a 2 s proxy, so it arrives after the withdrawal. */
final class WithProxy extends Stateless:
  val userAR: User = User(1.sec, 20.0)
  val userA: Child.One[User] = Child(userAR)
  val userBR: User = User(2.sec, -10.0)
  val userB: Child.One[User] = Child(userBR)
  val proxyR: ProxyDelay = ProxyDelay(2.sec)
  val proxy: Child.One[ProxyDelay] = Child(proxyR)
  val accountR: Account = Account()
  val account: Child.One[Account] = Child(accountR)

  override def children = Vector(userA, userB, proxy, account)
  override def connections = Vector(
    userAR.out ~> proxyR.in,
    proxyR.out ~> accountR.fromA,
    userBR.out ~> accountR.fromB
  )
