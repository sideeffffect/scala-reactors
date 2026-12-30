package literature

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Small programs of the test suites (capture-checked, safe mode). */
object SuiteReactors:

  /** The bank example of Fig. 2c in milliseconds: deposit at 10 ms through a 20 ms proxy,
    * withdrawal at 20 ms.
    */
  final class SmallBank extends Stateless:
    val userAR: bank.User = bank.User(10.ms, 20.0)
    val userA: Child.One[bank.User] = Child(userAR)
    val userBR: bank.User = bank.User(20.ms, -10.0)
    val userB: Child.One[bank.User] = Child(userBR)
    val proxyR: bank.ProxyDelay = bank.ProxyDelay(20.ms)
    val proxy: Child.One[bank.ProxyDelay] = Child(proxyR)
    val accountR: bank.Account = bank.Account()
    val account: Child.One[bank.Account] = Child(accountR)
    override def children = Vector(userA, userB, proxy, account)
    override def connections = Vector(
      userAR.out ~> proxyR.in,
      proxyR.out ~> accountR.fromA,
      userBR.out ~> accountR.fromB
    )

  final class Pair extends Stateless:
    val out: MultiPort[Int] = MultiPort.output[Int](2)
    override def outputs = Vector(out)

  final class Triple extends Stateless:
    val in: MultiPort[Int] = MultiPort.input[Int](3)
    override def inputs = Vector(in)

  /** A width-2 output to a width-3 input: a width warning. */
  final class WidthMismatch extends Stateless:
    val pR: Pair = Pair()
    val p: Child.One[Pair] = Child(pR)
    val tR: Triple = Triple()
    val t: Child.One[Triple] = Child(tR)
    override def children = Vector(p, t)
    override def connections = Vector(pR.out ~> tR.in)
