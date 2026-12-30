package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking
import language.experimental.safe

// In the module `library`, not `core`: the builder used from the compilation run of
// `Builder.scala` fails (register P3-F13).

/** A reactor that a [[DynamicBank]] creates for one request. It writes [[response]] once (at
  * startup or later); the bank then deletes it.
  */
trait Responder[O] extends Reactor:
  val response: Output[O]

/** Spawn per request, actor style, with deterministic order: each value on [[in]] creates a reactor
  * `make(request)` in a free slot (at most `capacity` at once; later requests wait in FIFO order).
  * Responses of one tag leave on [[out]] in slot order; a responder is deleted one microstep after
  * its response. Built from one mutation, one reaction and a logical action.
  */
final class DynamicBank[I, O](capacity: Int, make: I -> Responder[O]^{caps.fresh}) extends Reactor:
  require(capacity > 0, "capacity must be positive")
  type S <: DynamicBank.Shape[I, O, S]
  def initial: S = Rec.of[S](
    slots = Vector.fill[Option[Responder[O] ^ {}]](capacity)(None),
    pending = Vector.empty[I],
    spawned = 0L
  )
  val in: Input[I] = Input[I]
  val out: Output[Vector[O]] = Output[Vector[O]]
  val gatherR: DynamicBank.Gather[O] = DynamicBank.Gather[O](capacity)
  val gather: Child.One[DynamicBank.Gather[O]] = Child(gatherR)
  private val release = LogicalAction[Vector[Int]]()

  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def actions = Vector(release)
  override def children = Vector(gather)
  override def reactions = Vector(
    Reaction[S].on(in, release).named("spawn").connects(gatherR.in).mutation { (s, v) =>
      val freed = v(release).getOrElse(Vector.empty)
      val afterRelease = s.slots.zipWithIndex.map((x, i) => if freed.contains(i) then None else x)
      val queue = s.pending ++ v(in).toVector
      val free = afterRelease.indices.filter(afterRelease(_).isEmpty).toVector
      val (now, later) = queue.splitAt(free.size)
      val n0 = s.spawned
      val m = for
        _ <- Mutation.traverse(freed)(i =>
          s.slots(i)
            .fold(Mutation.unit)(r =>
              Mutation.disconnect(r.response, gatherR.in(i)) *> Mutation.delete(r)
            )
        )
        made <- Mutation.traverse(now.zip(free).zipWithIndex) { case ((req, slot), k) =>
          for
            r <- Mutation.create(s"r${n0 + k}", make(req))
            _ <- Mutation.connect(r.response, gatherR.in(slot))
          yield slot -> r
        }
      yield made
      val next = m.value.foldLeft(afterRelease)((acc, sr) => acc.updated(sr._1, Some(sr._2)))
      (s.withSlots(next).withPending(later).withSpawned(n0 + m.value.size), m)
    },
    Reaction[S].on(gatherR.out).effects(out, release) { (s, v) =>
      val rs = v.get(gatherR.out)
      (s, (out := rs.map(_._2)) ++ release.scheduled(rs.map(_._1)))
    }
  )

object DynamicBank:
  type Shape[I, O, S] = Rec {
    val slots: Vector[Option[Responder[O] ^ {}]]
    def withSlots(v: Vector[Option[Responder[O] ^ {}]]): S
    val pending: Vector[I]
    def withPending(v: Vector[I]): S
    val spawned: Long
    def withSpawned(v: Long): S
  }

  /** Collects the responses of the slots of a [[DynamicBank]], in slot order. */
  final class Gather[O](capacity: Int) extends Stateless:
    val in: MultiPort[O] = MultiPort.input[O](capacity)
    val out: Output[Vector[(Int, O)]] = Output[Vector[(Int, O)]]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out) { (s, v) =>
        (s, out := v.presentChannels(in).map(i => i -> v.get(in(i))))
      }
    )
