package reactors.features.steps

import language.experimental.captureChecking

import reactors.{Doubling, Requests, Ticker, Worker}
import reactors.cap.*

/** Sends `requests`, one per ms, to a dynamic bank of `capacity` doubling responders. */
final class BankOf(capacity: Int, requests: Vector[Int]) extends Reactor:
  val reqs: Requests^ = child(Requests(requests))
  val bank: DynamicBank[Int, Int]^ = child(DynamicBank[Int, Int](capacity, Doubling(_)))
  connect(reqs.out, bank.in)

/** At startup, creates two children with the same name. */
final class MutTwiceNamed extends Reactor:
  mutation(startup) {
    val _ = Mut.create("w", Worker(1))
    val _ = Mut.create("w", Worker(2))
  }

/** A static child that contains a worker; at startup, the mutation deletes that grandchild. */
final class MutHolder extends Reactor:
  val w: Worker^ = childNamed("w", Worker(1))

final class MutDeleteGrandchild extends Reactor:
  val h: MutHolder^ = childNamed("h", MutHolder())
  mutation(startup).changes(h)(Mut.deleteChild(h.w))

/** A child with a child of its own (a [[Worker]]) and a shutdown reaction. */
final class MutDeepHolder extends Reactor:
  val w: Worker^ = childNamed("w", Worker(7))
  reaction(shutdown).named("on_shutdown")(())

/** At 10 ms, the mutation deletes `h`, which contains `h.w`; a timer keeps the program to 30 ms. */
final class MutDeleteSubtree extends Reactor:
  val h: MutDeepHolder^ = childNamed("h", MutDeepHolder())
  private val t: Timer^ = timerNamed("t", 10.ms, None)
  mutation(t).changes(h)(Mut.deleteChild(h))
  private val k: Timer^ = timerNamed("k", 30.ms, None)
  reaction(k)(())

/** At startup, the mutation deletes a member of a static bank. */
final class MutDeleteBankMember extends Reactor:
  val b: Bank^ = bankNamed("b", 2)(Worker(_))
  mutation(startup).changes(b)(Mut.deleteChild(b.members(0)))

/** A ticker feeds worker `s`; at startup a new worker is connected to `s.in` too. */
final class MutSecondSource extends Reactor:
  val g: Ticker^ = childNamed("g", Ticker(10.ms))
  val s: Worker^ = childNamed("s", Worker(1))
  connect(g.out, s.in)
  mutation(startup).changes(s) {
    val w = Mut.create("w", Worker(2))
    Mut.connect(w.out, s.in)
  }

/** At startup, disconnects a connection that does not exist. */
final class MutDisconnectMissing extends Reactor:
  val g: Ticker^ = childNamed("g", Ticker(10.ms))
  val s: Worker^ = childNamed("s", Worker(1))
  mutation(startup).changes(g, s)(Mut.disconnect(g.out, s.in))

/** A container whose structure the "for any" property changes from outside. */
final class MutContainer extends Reactor:
  mutation(startup)(())

/** A mutation triggered by an output of a contained reactor. */
final class MutOnChildOutput extends Reactor:
  val g: Ticker^ = childNamed("g", Ticker(10.ms))
  mutation(g.out)(())
