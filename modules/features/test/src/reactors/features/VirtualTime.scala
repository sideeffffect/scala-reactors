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
  * `workers > 1`. Bodies take no virtual time except their `cost` (`BodyTime.Virtual`); an enclave
  * in a body with a cost does not hold up the other enclaves, as each has its own thread. Maxwait
  * wakes ([[Platform.wakeAfter]]) follow the virtual clock. Not supported: federates (links) and
  * real-time watchdogs (scheduled on `Engine.watchdogTimer`, which follows the real clock).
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
    // Maxwait wakes, by virtual due time; a sequence number keeps equal times in call order.
    val timed = mutable.TreeMap.empty[(Long, Long), () => Unit]
    var timedSeq = 0L
    val platform = new Platform:
      def submit(f: Long => Unit): Unit = { val _ = tasks.add(f) }
      def submitBlocking(f: Long => Unit): Unit = submit(f)
      override def bodyTime: BodyTime = BodyTime.Virtual(cost)
      override def wakeAfter(ns: Long)(f: () => Unit): Unit = timed.synchronized {
        timedSeq += 1
        timed((now + math.max(0L, ns), timedSeq)) = f
      }

    /** Moves the timed wakes that are due to `tasks`. */
    def dueTimed(): Unit =
      val due = timed.synchronized {
        val d = timed.rangeTo((now, Long.MaxValue)).values.toVector
        timed.filterInPlace((k, _) => k._1 > now)
        d
      }
      due.foreach(f => tasks.add(_ => f()))

    def nextTimed(): Option[Long] = timed.synchronized(timed.headOption.map(_._1._1))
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

    /** A tag that `s` is processing: the reactions of `batch` not yet run, the results `done` so
      * far, and the virtual time `busyUntil` at which the body that runs now ends. An enclave in a
      * body does not hold up the others: each enclave has its own thread in the runtimes.
      */
    final case class InTag(
        g: Tag,
        last: Boolean,
        batch: Vector[Int],
        done: Vector[(Int, Engine.Buffer)],
        busyUntil: Long
    )
    val inTag = mutable.Map.empty[Engine.Scheduler, InTag]

    /** Runs bodies of `t.batch` from `now`: one with one worker, else all of them in parallel (the
      * batch then takes the longest cost). Commits a finished batch and takes the next one; ends
      * the tag when no batch is left.
      */
    def advance(s: Engine.Scheduler, t: InTag): Unit =
      if t.batch.nonEmpty then
        val (run, rest) =
          if s.workers > 1 then (rnd.shuffle(t.batch), Vector.empty) else t.batch.splitAt(1)
        val bs = run.map(s.runOne(_, now))
        val cost = bs.map(_._2.cost).maxOption.getOrElse(0L)
        inTag(s) = InTag(t.g, t.last, rest, t.done ++ bs, now + cost)
      else
        if t.done.nonEmpty then
          s.commit(t.done, now)
          ready(s)
        val batch = s.nextBatch()
        if batch.nonEmpty then advance(s, t.copy(batch = batch, done = Vector.empty))
        else
          inTag -= s
          s.endOfTag(t.g, now)
          if t.last then finish(s, t.g)

    def processTag(s: Engine.Scheduler, g: Tag, last: Boolean): Unit =
      s.beginTag(g, now, last)
      ready(s)
      advance(s, InTag(g, last, Vector.empty, Vector.empty, now))

    def finish(s: Engine.Scheduler, t: Tag): Unit =
      results(s.enclave) = s.finishRun(t)
      active -= s

    // Set when an enclave that waits for a signal is woken (another enclave published a tag):
    // the next turn may make progress although this one made none.
    val woken = java.util.concurrent.atomic.AtomicBoolean(false)

    /** One turn of the driver loop of `s`: `Right(progress)`, or `Left(time it waits for)`. */
    def step(s: Engine.Scheduler): Either[Option[Long], Boolean] =
      val r = turn(s)
      if r == Left(None) then s.onWake(() => woken.set(true))
      r

    def turn(s: Engine.Scheduler): Either[Option[Long], Boolean] =
      inTag.get(s) match
        case Some(t) if t.busyUntil > now => Left(Some(t.busyUntil))
        case Some(t)                      =>
          advance(s, t)
          Right(true)
        case None =>
          s.resetSignal()
          s.next(now) match
            case Next.Await     => Left(None)
            case Next.Finish(t) =>
              processTag(s, t, last = true)
              Right(true)
            case Next.Step(t, last) =>
              if !s.canProcess(t, now) then Left(None)
              else if !s.fast && t.time > now then Left(Some(t.time))
              else if s.begin(t, now) then
                processTag(s, t, last)
                Right(true)
              else Right(true)

    var turnsAtThisTime = 0
    try
      while active.nonEmpty do
        dueTimed()
        var progress = runTasks()
        progress = runScript() || progress
        val waits = rnd.shuffle(active.toVector).map(step)
        progress = waits.contains(Right(true)) || woken.getAndSet(false) || progress
        if progress then
          turnsAtThisTime += 1
          if turnsAtThisTime > 1_000_000 then
            throw ReactorError("virtual clock: no time advance in 10^6 turns")
        else
          turnsAtThisTime = 0
          val due = waits.collect { case Left(Some(t)) => t } ++
            Option.when(script.nonEmpty)(scriptWake) ++ nextTimed()
          if due.isEmpty then
            throw ReactorError(
              s"virtual clock: the program waits forever at ${Duration.nanos(now).show}"
            )
          now = math.max(now, due.min)
    finally prog.release()
    val merged = prog.merge(results.toVector.sortBy(_._1).map(_._2))
    VirtualRun(merged, Duration.nanos(now))
