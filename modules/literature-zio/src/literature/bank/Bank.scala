package literature.bank

import literature.Run
import reactors.*

/* Menard et al., "High-Performance Deterministic Concurrency Using Lingua Franca", TACO 2023,
 * Fig. 1 (actors) and Fig. 2 (reactors). */

/** Sends `value` once, `offset` after startup. */
final class User(offset: Duration, value: Double) extends Reactor:
  val out = output[Double]
  val t = timer(offset)
  reaction(t).effects(out)(out.set(value))

/** Keeps a balance; grants a change only if the balance stays non-negative. `log` reports each
  * request as (amount, granted, balance after).
  */
final class Account extends Reactor:
  val fromA = input[Double]
  val fromB = input[Double]
  val log = output[(Double, Boolean, Double)]
  val balance = state(0.0)

  private def apply(amount: Double)(using ReactionContext): Unit =
    val next = balance.get + amount
    val granted = next >= 0
    if granted then balance.set(next)
    log.set((amount, granted, if granted then next else balance.get))

  reaction(fromA).effects(log)(apply(fromA.get))
  reaction(fromB).effects(log)(apply(fromB.get))

/** Delays each value by `delay` of logical time with a logical action. */
final class ProxyDelay(delay: Duration) extends Reactor:
  val in = input[Double]
  val out = output[Double]
  val a = logicalAction[Double](minDelay = delay)
  reaction(a).effects(out)(out.set(a.get))
  reaction(in).effects(a)(a.schedule(in.get))

/** Fig. 2a: user A deposits 20 at 1 s, user B withdraws 10 at 2 s. */
final class Simple extends Reactor:
  val userA = child(User(1.sec, 20.0))
  val userB = child(User(2.sec, -10.0))
  val account = child(Account())
  connect(userA.out, account.fromA)
  connect(userB.out, account.fromB)

/** Fig. 2c: the deposit goes through a 2 s proxy, so it arrives after the withdrawal. */
final class WithProxy extends Reactor:
  val userA = child(User(1.sec, 20.0))
  val userB = child(User(2.sec, -10.0))
  val proxy = child(ProxyDelay(2.sec))
  val account = child(Account())
  connect(userA.out, proxy.in)
  connect(proxy.out, account.fromA)
  connect(userB.out, account.fromB)

@main def bankMain(): Unit =
  Run.print(Run.fast(Simple(), 10.sec))
  Run.print(Run.fast(WithProxy(), 10.sec))
