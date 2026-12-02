// Generated from BankMultiportIsPresentSetup.lf by reactors-lf. Do not edit.
package examples.conformance.bankmultiportispresentsetup

import reactors.*

class R1() extends Reactor, R1.Body

object R1:
  trait Body extends Reactor:
    val a1 = actionNamed[Unit]("a1", false, Duration.Zero, None, Policy.Defer, "")
    val a2 = actionNamed[Unit]("a2", false, Duration.Zero, None, Policy.Defer, "")
    val out = multiportNamed[Int]("out", "Int", false, 2, "2")
    reaction(startup).effects(out) {
      out(0).set(42)
    }
    reaction(startup).effects(out) {
      out(1).set(43)
    }

class R4() extends Reactor, R4.Body

object R4:
  trait Body extends Reactor:
    val a1 = actionNamed[Unit]("a1", false, Duration.Zero, None, Policy.Defer, "")
    val a2 = actionNamed[Unit]("a2", false, Duration.Zero, None, Policy.Defer, "")
    val in = multiportNamed[Int]("in", "Int", true, 3, "3")
    val in2 = multiportNamed[Int]("in2", "Int", true, 3, "3")
    val in3 = multiportNamed[Int]("in3", "Int", true, 2, "2")
    val received = stateNamed[Int]("received", () => 0, false, "Int", "0")
    reaction(in) {
      if in.values.flatten.size != 3 then throw AssertionError(s"in = ${in.values}")
      received.set(received.get + 1)
    }
    reaction(in2) {
      if in2.values.flatten.size != 3 then throw AssertionError(s"in2 = ${in2.values}")
      received.set(received.get + 1)
    }
    reaction(in3) {
      if in3.values.flatten.size != 2 then throw AssertionError(s"in3 = ${in3.values}")
      received.set(received.get + 1)
    }
    reaction(shutdown) {
      if received.get != 3 then throw AssertionError(s"Expected 3 reactions, got ${received.get}.")
    }

class R2() extends Reactor, R2.Body

object R2:
  trait Body extends Reactor:
    val a1 = actionNamed[Unit]("a1", false, Duration.Zero, None, Policy.Defer, "")
    val a2 = actionNamed[Unit]("a2", false, Duration.Zero, None, Policy.Defer, "")
    val r1 = bankNamed("r1", 3)(_ => R1())
    val r4 = bankNamed("r4", 2)(_ => R4())
    connect(r1.ports(_.out), r4.ports(_.in))
    reaction(startup).effects(r4.ports(_.in2), r4.ports(_.in3)) {
      r4(0).in2(0).set(44)
      r4(1).in2(0).set(45)
      r4(0).in2(1).set(46)
      r4(1).in2(1).set(47)
      r4(0).in2(2).set(48)
      r4(1).in2(2).set(49)
      r4(0).in3(0).set(50)
      r4(1).in3(0).set(51)
      r4(0).in3(1).set(52)
      r4(1).in3(1).set(53)
    }

class R3() extends Reactor, R3.Body

object R3:
  trait Body extends Reactor:
    val a1 = actionNamed[Unit]("a1", false, Duration.Zero, None, Policy.Defer, "")
    val a2 = actionNamed[Unit]("a2", false, Duration.Zero, None, Policy.Defer, "")
    val r2 = bankNamed("r2", 4)(_ => R2())

class BankMultiportIsPresentSetup() extends Reactor, BankMultiportIsPresentSetup.Body

object BankMultiportIsPresentSetup:
  trait Body extends Reactor:
    val a1 = actionNamed[Unit]("a1", false, Duration.Zero, None, Policy.Defer, "")
    val a2 = actionNamed[Unit]("a2", false, Duration.Zero, None, Policy.Defer, "")
    val r = bankNamed("r", 2)(_ => R3())

object BankMultiportIsPresentSetupMain:
  val config: RunConfig = RunConfig()
  def program(): BankMultiportIsPresentSetup = BankMultiportIsPresentSetup()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
