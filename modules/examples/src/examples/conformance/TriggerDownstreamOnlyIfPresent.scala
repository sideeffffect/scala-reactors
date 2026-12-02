// Generated from TriggerDownstreamOnlyIfPresent.lf by reactors-lf. Do not edit.
package examples.conformance.triggerdownstreamonlyifpresent

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val a = outputNamed[Int]("a", "Int")
    val b = outputNamed[Int]("b", "Int")
    val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    val t = timerNamed("t", Duration.Zero, Some(200.ms))
    reaction(t).effects(a, b) {
      val c = count.get
      count.set(c + 1)
      if c % 2 == 0 then a.set(c + 1) else b.set(c + 1)
    }

class Destination() extends Reactor, Destination.Body

object Destination:
  trait Body extends Reactor:
    val a = inputNamed[Int]("a", "Int")
    val b = inputNamed[Int]("b", "Int")
    val seen = stateNamed[Int]("seen", () => 0, false, "Int", "0")
    reaction(a) {
      if !a.isPresent then throw AssertionError("a triggered but absent.")
      seen.set(seen.get + 1)
    }
    reaction(b) {
      if !b.isPresent then throw AssertionError("b triggered but absent.")
      seen.set(seen.get + 1)
    }
    reaction(shutdown) {
      if seen.get != 6 then throw AssertionError(s"Expected 6 inputs, got ${seen.get}.")
    }

class TriggerDownstreamOnlyIfPresent() extends Reactor, TriggerDownstreamOnlyIfPresent.Body

object TriggerDownstreamOnlyIfPresent:
  trait Body extends Reactor:
    val s = bankNamed("s", 2)(_ => Source())
    val d = bankNamed("d", 2)(_ => Destination())
    connect(s.ports(_.a), d.ports(_.a))
    connect(s.ports(_.b), d.ports(_.b))

object TriggerDownstreamOnlyIfPresentMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec), fast = true)
  def program(): TriggerDownstreamOnlyIfPresent = TriggerDownstreamOnlyIfPresent()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
