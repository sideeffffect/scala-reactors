package reactors.cap

import language.experimental.captureChecking

/** A reactor that a [[DynamicBank]] creates for one request. It writes [[response]] once (at
  * startup or later); the bank then deletes it.
  */
@caps.assumeSafe
trait Responder[O] extends Reactor:
  val response: Output[O]^

/** Spawn per request, actor style, with deterministic order: each value on [[in]] creates a reactor
  * `make(request)` in a free slot (at most `capacity` at once; later requests wait in FIFO order).
  * Responses of one tag leave on [[out]] in slot order; a responder is deleted one microstep after
  * its response. Built from one mutation, one reaction and a logical action.
  *
  * The mutation is a dynamic reaction (the engine checks it): what it creates is known at run time
  * only. It uses loops and `match`, not lambdas, over the responders (compiler issue P3-F8).
  */
@caps.assumeSafe
final class DynamicBank[I, O] private (capacity: Int, mk: I -> Responder[O]^) extends Reactor:
  require(capacity > 0, "capacity must be positive")
  val in: Input[I]^ = input[I]
  val out: Output[Vector[O]]^ = output[Vector[O]]
  val gather: Gather[O]^ = child(Gather[O](capacity))
  private val release: LogicalAction[Vector[Int]]^ = logicalAction[Vector[Int]]()
  private val slots: State.Of[Vector[Option[Responder[O]]], this.type]^ =
    state(Vector.fill[Option[Responder[O]]](capacity)(None))
  private val pending: State.Of[Vector[I], this.type]^ = state(Vector.empty[I])
  private val spawned: State.Of[Long, this.type]^ = state(0L)

  dynamicReaction()
    .trigger(in)
    .trigger(release)
    .write(slots)
    .write(pending)
    .write(spawned)
    .named("spawn")
    .mutation {
      val freed = release.getOption.getOrElse(Vector.empty)
      var next = slots.get
      var f = 0
      while f < freed.size do
        val i = freed(f)
        next(i) match
          case Some(r) =>
            Mut.disconnect(r.response, gather.in(i))
            Mut.deleteChild(r)
          case None => ()
        next = next.updated(i, None)
        f += 1
      val queue = pending.get ++ in.getOption.toVector
      val free = next.indices.filter(next(_).isEmpty).toVector
      val (now, later) = queue.splitAt(free.size)
      val n0 = spawned.get
      var k = 0
      while k < now.size do
        val r = Mut.create(s"r${n0 + k}", mk(now(k)))
        Mut.connect(r.response, gather.in(free(k)))
        next = next.updated(free(k), Some(r))
        k += 1
      slots.set(next)
      pending.set(later)
      spawned.set(n0 + k)
    }

  reaction(gather.out).effects(out, release) {
    val rs = gather.out.get
    out.set(rs.map(_._2))
    release.schedule(rs.map(_._1))
  }

@caps.assumeSafe
object DynamicBank:
  /** A bank that makes `make(request)` per request. `make` builds fresh reactors only; the mutation
    * that calls it is checked at run time.
    */
  def apply[I, O](capacity: Int, make: I => Responder[O]^): DynamicBank[I, O]^ =
    new DynamicBank[I, O](capacity, make.asInstanceOf[I -> Responder[O]^])

/** Collects the responses of the slots of a [[DynamicBank]], in slot order. */
@caps.assumeSafe
final class Gather[O](capacity: Int) extends Reactor:
  val in: MultiInput[O]^ = multiInput[O](capacity)
  val out: Output[Vector[(Int, O)]]^ = output[Vector[(Int, O)]]
  reaction(in).effects(out) {
    out.set(in.presentChannels.map(i => i -> in.get(i)))
  }
