package reactors

import reactors.cap.{Mut, Reactor as CReactor}

/* Programs of features/012-mutations that keep created reactors in state: dynamic mutations
 * (checked at run time), without capture checking. */

/** Creates worker `w<i>` at each tick and deletes `w<i-k>` when `keep = Some(k)`. */
final class Spawner(keep: Option[Int]) extends CReactor:
  val t: cap.Timer = timer(Duration.Zero, 10.ms)
  val n = state(0)
  val live = state(Vector.empty[Worker])
  dynamicReaction(Vector(t)).write(n).write(live).mutation {
    val i = n.get
    val w = Mut.create(s"w$i", Worker(i))
    val old = keep.fold(Vector.empty[Worker])(k => live.get.dropRight(k - 1))
    old.foreach(Mut.delete(_))
    n.set(i + 1)
    live.set(live.get.drop(old.size) :+ w)
  }

/** Connects a generator to a new worker at startup, disconnects it at the third tick. */
final class Rewire extends CReactor:
  val g: Ticker = child(Ticker(10.ms))
  val w = state(Option.empty[Worker])
  dynamicReaction(Vector(startup)).named("wire").write(w).mutation {
    if w.get.isEmpty then
      val x = Mut.create("w", Worker(1))
      Mut.connect(g.out, x.in)
      w.set(Some(x))
  }
  val t: cap.Timer = timer(20.ms)
  dynamicReaction(Vector(t)).named("unwire").read(w).mutation {
    w.get.foreach(x => Mut.disconnect(g.out, x.in))
  }

/** Connects a new worker to an own output without declaring it: a dynamic mutation, which the
  * engine rejects at run time. The static form does not compile (012
  * StaticMutationChangesDeclared).
  */
final class Undeclared extends CReactor:
  val out: cap.Output[Int] = output[Int]
  dynamicReaction(Vector(startup)).mutation {
    val w = Mut.create("w", Worker(1))
    Mut.connect(w.out, out)
  }

/** Sieve of Eratosthenes with a chain of filters that grows at run time (Savina `Sieve`). A number
  * that passes every filter is prime; a mutation one microstep later appends a filter for it.
  */
final class Sieve extends CReactor:
  val numbers: Numbers = child(Numbers(2))
  val found: Found = child(Found())
  val prime: cap.LogicalAction[Int] = logicalAction[Int]()
  val last = state(Option.empty[Filter])
  connect(numbers.out, found.in)
  dynamicReaction(Vector(found.out)).effect(prime)(prime.schedule(found.out.get))
  dynamicReaction(Vector(prime)).write(last).mutation {
    val p = prime.getOption.getOrElse(0)
    val tail: cap.Output[Int] = last.get.fold(numbers.out)(_.out)
    val f = Mut.create(s"f$p", Filter(p))
    Mut.disconnect(tail, found.in)
    Mut.connect(tail, f.in)
    Mut.connect(f.out, found.in)
    last.set(Some(f))
  }
