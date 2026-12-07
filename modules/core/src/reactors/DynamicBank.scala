package reactors

/** A reactor that a [[DynamicBank]] creates for one request. It writes [[response]] once (at
  * startup or later); the bank then deletes it.
  */
@caps.assumeSafe
trait Responder[O] extends Reactor:
  def response: Output[O]

/** Spawn per request, actor style, with deterministic order: each value on [[in]] creates a reactor
  * `make(request)` in a free slot (at most `capacity` at once; later requests wait in FIFO order).
  * Responses of one tag leave on [[out]] in slot order; a responder is deleted one microstep after
  * its response. Built from one mutation, one reaction and a logical action.
  */
@caps.assumeSafe
final class DynamicBank[I, O](capacity: Int, make: I => Responder[O]) extends Reactor:
  require(capacity > 0, "capacity must be positive")
  val in: Input[I] = input[I]
  val out: Output[Vector[O]] = output[Vector[O]]
  val gather: DynamicBank.Gather[O] = child(DynamicBank.Gather[O](capacity))
  private val release = logicalAction[Vector[Int]]()
  private val slots = state(Vector.fill[Option[Responder[O]]](capacity)(None))
  private val pending = state(Vector.empty[I])
  private val spawned = state(0L)

  mutation(in, release).named("spawn") { v =>
    val freed = v(release).getOrElse(Vector.empty)
    val afterRelease = v(slots).zipWithIndex.map((s, i) => if freed.contains(i) then None else s)
    val queue = v(pending) ++ v(in).toVector
    val free = afterRelease.indices.filter(afterRelease(_).isEmpty).toVector
    val (now, later) = queue.splitAt(free.size)
    val n0 = v(spawned)
    for
      _ <- Mutation.traverse(freed)(i =>
        v(slots)(i).fold(Mutation.unit)(r =>
          Mutation.disconnect(r.response, gather.in(i)) *> Mutation.delete(r)
        )
      )
      made <- Mutation.traverse(now.zip(free).zipWithIndex) { case ((req, slot), k) =>
        for
          r <- Mutation.create(s"r${n0 + k}", make(req))
          _ <- Mutation.connect(r.response, gather.in(slot))
        yield slot -> r
      }
      next = made.foldLeft(afterRelease)((s, sr) => s.updated(sr._1, Some(sr._2)))
      _ <- Mutation.effects(
        (slots := next) ++ (pending := later) ++ (spawned := n0 + made.size)
      )
    yield ()
  }

  reaction(gather.out).effects(out, release) {
    val rs = gather.out.get
    out.set(rs.map(_._2))
    release.schedule(rs.map(_._1))
  }

@caps.assumeSafe
object DynamicBank:

  /** Collects the responses of the slots of a [[DynamicBank]], in slot order. */
  final class Gather[O](capacity: Int) extends Reactor:
    val in: MultiPort[O] = multiInput[O](capacity)
    val out: Output[Vector[(Int, O)]] = output[Vector[(Int, O)]]
    reaction(in).effects(out) {
      out.set(in.presentChannels.map(i => i -> in(i).get))
    }
