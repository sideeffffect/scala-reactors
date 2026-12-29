package reactors.features

import reactors.*
import reactors.Engine.Next

import java.util.concurrent.ConcurrentLinkedQueue
import scala.collection.mutable

/** One step of a script that runs beside a program under a virtual clock (the "outside world"). */
enum Outside:
  /** Waits; the virtual clock moves on while the program runs. */
  case Sleep(d: Duration)

  /** Schedules a physical action at the physical (virtual) time of the call. */
  case Schedule(action: Action[?], value: Any)

  /** Asks the program to stop at the next microstep. */
  case Stop

/** A run under a virtual clock that starts at 0: the result and the virtual time at the end. */
final case class VirtualRun(result: RunResult, end: Duration)

/** Drives the shared [[Engine]] on one thread under a virtual clock, as `TestControl` drives the
  * cats-effect runtime. Physical time moves only when no task can make progress: then it jumps to
  * the earliest tag a driver waits for or the next step of the `outside` script. `seed` permutes
  * what is ready at one instant: submitted tasks, enclaves, and the reactions of a batch when
  * `workers > 1`. Bodies take no virtual time except their `cost` (`BodyTime.Virtual`). Not
  * supported: federates (links) and real-time watchdogs (their timer thread follows the real
  * clock).
  */
object VirtualClock:

  def run(
      main: Reactor,
      cfg: RunConfig,
      seed: Long,
      outside: Vector[Outside],
      cost: (String, Tag) => Duration = Family.noCost
  ): VirtualRun =
    val asm = Assembly.of(main)
    val rnd = scala.util.Random(seed)
    var now = 0L
    val tasks = ConcurrentLinkedQueue[Long => Unit]()
    val platform = new Platform:
      def submit(f: Long => Unit): Unit = { val _ = tasks.add(f) }
      def submitBlocking(f: Long => Unit): Unit = submit(f)
      override def bodyTime: BodyTime = BodyTime.Virtual(cost)
    val prog = Engine.program(asm, cfg, 0L, platform)
    val active = mutable.ArrayBuffer.from(prog.schedulers)
    val results = mutable.Map.empty[Int, RunResult]
    var script = outside.toList
    var scriptWake = 0L

    def runTasks(): Boolean =
      var any = false
      var batch = Vector.empty[Long => Unit]
      while {
        batch = Iterator.continually(tasks.poll()).takeWhile(_ != null).toVector; batch.nonEmpty
      }
      do
        any = true
        rnd.shuffle(batch).foreach(_(now))
      any

    def runScript(): Boolean =
      var any = false
      while script.nonEmpty && scriptWake <= now do
        any = true
        script.head match
          case Outside.Sleep(d)       => scriptWake = now + d.toNanos
          case Outside.Schedule(a, v) =>
            prog.schedule(a.asInstanceOf[Action[Any]], v, Duration.Zero, now)
          case Outside.Stop => prog.stop()
        script = script.tail
      any

    def ready(s: Engine.Scheduler): Unit =
      if !s.ready(now) then throw ReactorError("virtual clock: federates are not supported")

    def processTag(s: Engine.Scheduler, g: Tag, last: Boolean): Unit =
      s.beginTag(g, now, last)
      ready(s)
      var batch = s.nextBatch()
      while batch.nonEmpty do
        // A body's cost takes virtual time: one after the other with one worker; with more,
        // the batch runs in parallel and takes the longest cost.
        val bufs =
          if s.workers > 1 then
            val bs = rnd.shuffle(batch).map(s.runOne(_, now))
            now += bs.map(_._2.cost).maxOption.getOrElse(0L)
            bs
          else
            batch.map { rid =>
              val b = s.runOne(rid, now)
              now += b._2.cost
              b
            }
        s.commit(bufs, now)
        ready(s)
        batch = s.nextBatch()
      s.endOfTag(g, now)

    def finish(s: Engine.Scheduler, t: Tag): Unit =
      results(s.enclave) = s.finishRun(t)
      active -= s

    /** One turn of the driver loop of `s`: `Right(progress)`, or `Left(time it waits for)`. */
    def step(s: Engine.Scheduler): Either[Option[Long], Boolean] =
      s.resetSignal()
      s.next(now) match
        case Next.Await     => Left(None)
        case Next.Finish(t) =>
          processTag(s, t, last = true)
          finish(s, t)
          Right(true)
        case Next.Step(t, last) =>
          if !s.canProcess(t, now) then Left(None)
          else if !s.fast && t.time > now then Left(Some(t.time))
          else if s.begin(t, now) then
            processTag(s, t, last)
            if last then finish(s, t)
            Right(true)
          else Right(true)

    var turnsAtThisTime = 0
    try
      while active.nonEmpty do
        var progress = runTasks()
        progress = runScript() || progress
        val waits = rnd.shuffle(active.toVector).map(step)
        progress = waits.contains(Right(true)) || progress
        if progress then
          turnsAtThisTime += 1
          if turnsAtThisTime > 1_000_000 then
            throw ReactorError("virtual clock: no time advance in 10^6 turns")
        else
          turnsAtThisTime = 0
          val due = waits.collect { case Left(Some(t)) => t } ++
            Option.when(script.nonEmpty)(scriptWake)
          if due.isEmpty then
            throw ReactorError(
              s"virtual clock: the program waits forever at ${Duration.nanos(now).show}"
            )
          now = math.max(now, due.min)
    finally prog.release()
    val merged = prog.merge(results.toVector.sortBy(_._1).map(_._2))
    VirtualRun(merged, Duration.nanos(now))
