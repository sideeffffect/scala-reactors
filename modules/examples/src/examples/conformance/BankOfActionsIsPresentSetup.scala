// Generated from BankOfActionsIsPresentSetup.lf by reactors-lf. Do not edit.
package examples.conformance.bankofactionsispresentsetup

import reactors.*

class R1() extends Reactor, R1.Body

object R1:
  trait Body extends Reactor:
    val a1 = actionNamed[Unit]("a1", false, Duration.Zero, None, Policy.Defer, "")
    val a2 = actionNamed[Unit]("a2", false, Duration.Zero, None, Policy.Defer, "")
    val seen = stateNamed[Int]("seen", () => 0, false, "Int", "0")
    reaction(startup).effects(a1, a2) {
      a1.schedule((), 10.ms)
      a2.schedule((), 10.ms)
    }
    reaction(a1) {
      seen.set(seen.get + 1)
    }
    reaction(a2) {
      seen.set(seen.get + 1)
    }
    reaction(shutdown) {
      if seen.get != 2 then throw AssertionError(s"Expected 2 actions, got ${seen.get}.")
    }

class R2() extends Reactor, R2.Body

object R2:
  trait Body extends Reactor:
    val a1 = actionNamed[Unit]("a1", false, Duration.Zero, None, Policy.Defer, "")
    val a2 = actionNamed[Unit]("a2", false, Duration.Zero, None, Policy.Defer, "")
    val r1 = bankNamed("r1", 3)(_ => R1())

class R3() extends Reactor, R3.Body

object R3:
  trait Body extends Reactor:
    val a1 = actionNamed[Unit]("a1", false, Duration.Zero, None, Policy.Defer, "")
    val a2 = actionNamed[Unit]("a2", false, Duration.Zero, None, Policy.Defer, "")
    val r2 = bankNamed("r2", 4)(_ => R2())

class BankOfActionsIsPresentSetup() extends Reactor, BankOfActionsIsPresentSetup.Body

object BankOfActionsIsPresentSetup:
  trait Body extends Reactor:
    val a1 = actionNamed[Unit]("a1", false, Duration.Zero, None, Policy.Defer, "")
    val a2 = actionNamed[Unit]("a2", false, Duration.Zero, None, Policy.Defer, "")
    val r = bankNamed("r", 2)(_ => R3())

object BankOfActionsIsPresentSetupMain:
  val config: RunConfig = RunConfig()
  def program(): BankOfActionsIsPresentSetup = BankOfActionsIsPresentSetup()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
