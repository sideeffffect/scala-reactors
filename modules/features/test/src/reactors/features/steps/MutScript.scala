package reactors.features.steps

import reactors.{Duration, Ticker, Worker, ms}
import reactors.cap.{Mut, Output, Reactor}

/** Runs one random structural change per tick (every 5 ms): [[MutationSteps.Op]]s on workers that a
  * ticker feeds. Undelayed connections go only from older to newer workers (no causality loop); a
  * worker input takes one source. Built from data: a dynamic mutation (checked at run time).
  */
final class MutScript(ops: Vector[MutationSteps.Op]) extends Reactor:
  import MutationSteps.Op
  val g: Ticker = childNamed("g", Ticker(5.ms))
  private val t = timerNamed("t", Duration.Zero, Some(5.ms))
  private val step = stateNamed[Int]("step", () => 0, false, "Int", "0")
  private val live = stateNamed[Vector[Worker]]("live", () => Vector.empty, false, "Vector", "")
  private val fed =
    stateNamed[Vector[(Output[Int], Worker)]]("fed", () => Vector.empty, false, "Vector", "")
  dynamicReaction(Vector(t)).write(step).write(live).write(fed).mutation {
    val k = step.get
    val ws = live.get
    val cs = fed.get
    def free(w: Worker) = !cs.exists(_._2 eq w)
    if k < ops.size then
      step.set(k + 1)
      ops(k) match
        case Op.Create =>
          val w = Mut.create(s"w$k", Worker(k))
          val feed = k % 3 == 0
          if feed then Mut.connect(g.out, w.in)
          live.set(ws :+ w)
          fed.set(if feed then cs :+ (g.out -> w) else cs)
        case Op.Connect(i, j, delayed) if ws.nonEmpty =>
          val (a, b) = (ws(i % ws.size), ws(j % ws.size))
          val forward = ws.indexWhere(_ eq a) < ws.indexWhere(_ eq b)
          if free(b) then
            if delayed || !forward then Mut.connect(a.out, b.in, 1.ms)
            else Mut.connect(a.out, b.in)
            fed.set(cs :+ (a.out -> b))
        case Op.Disconnect(c) if cs.nonEmpty =>
          val (from, to) = cs(c % cs.size)
          Mut.disconnect(from, to.in)
          fed.set(cs.filterNot((f, w) => (f eq from) && (w eq to)))
        case Op.Delete(c) if ws.nonEmpty =>
          val w = ws(c % ws.size)
          Mut.delete(w)
          live.set(ws.filterNot(_ eq w))
          // A source is the ticker or a worker's output.
          fed.set(cs.filterNot((f, x) => (x eq w) || (f eq w.out)))
        case _ => ()
  }
