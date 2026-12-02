package reactors

import cats.effect.{IO, Resource}
import cats.effect.std.Dispatcher
import cats.syntax.all.*

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.{AtomicLongArray, AtomicReference}
import scala.collection.mutable
import scala.concurrent.duration.FiniteDuration
import java.util.concurrent.TimeUnit

/** Run options. Names follow LF target properties. */
final case class RunConfig(
    fast: Boolean = false,
    timeout: Option[Duration] = None,
    keepalive: Boolean = false,
    workers: Int = 1,
    trace: Boolean = true
)

/** One executed reaction: relative tag, reaction name and the port values it set. */
final case class TraceEntry(tag: Tag, reaction: String, writes: Vector[(String, Any)]):
  override def toString: String =
    val w = writes.map((p, v) => s"$p=$v").mkString(", ")
    s"$tag $reaction${if w.isEmpty then "" else s" [$w]"}"

/** Result of a run. Tags are relative to the start time. */
final case class RunResult(startTime: Long, finalTag: Tag, trace: Vector[TraceEntry]):

  /** Values written to one port, by relative tag. */
  def valuesOf(portFqn: String): Vector[(Tag, Any)] =
    trace.flatMap(e => e.writes.collect { case (`portFqn`, v) => e.tag -> v })

/** A program that is running. */
trait Running:

  /** Schedules a physical action from outside the program. */
  def schedule[T](a: Action[T], v: T, extra: Duration = Duration.Zero): IO[Unit]

  /** Feeds a stream of values into a physical action. */
  def feed[T](a: Action[T], values: fs2.Stream[IO, T]): IO[Unit] =
    values.evalMap(schedule(a, _)).compile.drain

  /** Asks the program to stop at the next microstep. */
  def stop: IO[Unit]
  def join: IO[RunResult]

object Runtime:

  /** Watchdog timer thread, outside the cats-effect compute pool, as reactor-c has a thread per
    * watchdog. `IO.sleep` uses the compute workers' timers; a reaction body that blocks a worker
    * (the slow reaction a watchdog must detect) can hold such a timer and delay the expiry.
    * Consequence: real-time watchdogs follow the real clock, also under `TestControl`.
    */
  private[reactors] lazy val watchdogTimer: java.util.concurrent.ScheduledExecutorService =
    java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r =>
      val t = Thread(r, "reactors-watchdog")
      t.setDaemon(true)
      t
    }
  private[reactors] lazy val watchdogEc: scala.concurrent.ExecutionContext =
    scala.concurrent.ExecutionContext.fromExecutor(watchdogTimer)

  /** Assembles and runs `main` until it stops. */
  def run(main: Reactor, cfg: RunConfig = RunConfig()): IO[RunResult] =
    IO(Assembly.of(main)).flatMap(run(_, cfg))

  def run(asm: Assembly, cfg: RunConfig): IO[RunResult] = start(asm, cfg).use(_.join)

  /** Starts a program in the background. The resource cancels it on release. */
  def start(main: Reactor, cfg: RunConfig): Resource[IO, Running] =
    Resource.eval(IO(Assembly.of(main))).flatMap(start(_, cfg))

  def start(asm: Assembly, cfg: RunConfig): Resource[IO, Running] =
    for
      dispatcher <- Dispatcher.parallel[IO](await = false)
      startTime <- Resource.eval(IO.realTime.map(_.toNanos))
      coord = Coordinator(asm, cfg, startTime)
      runs = (0 until asm.enclaveCount).toVector.map { i =>
        Scheduler(asm, cfg, startTime, dispatcher, i, coord)
      }
      _ = coord.attach(runs)
      fiber <- runs.parTraverse(_.loop).map(merge(startTime, _)).background
    yield new Running:
      def schedule[T](a: Action[T], v: T, extra: Duration): IO[Unit] =
        runs(asm.enclaveOf(a.owner)).schedulePhysical(a, v, extra)
      def stop: IO[Unit] = IO(coord.requestStop(Tag(0, 0)))
      def join: IO[RunResult] = fiber.flatMap(_.embed(IO.raiseError(ReactorError("run cancelled"))))

  /** One trace for all enclaves: by tag, then enclave, then execution order. */
  private def merge(startTime: Long, rs: Vector[RunResult]): RunResult =
    if rs.size == 1 then rs.head
    else
      RunResult(
        startTime,
        rs.map(_.finalTag).max,
        rs.flatMap(_.trace).sortBy(_.tag)
      )

  /** A message on a connection between enclaves. `tag` is None on a physical connection. */
  private final case class Remote(edge: Int, value: Any, tag: Option[Tag])

  /** Local coordinator of enclaves (a local RTI). An enclave may process tag `t` only when every
    * upstream enclave has completed `t` minus the connection delay, or cannot send anything before
    * `t`. All methods are synchronized; tags `None` mean "none".
    */
  private final class Coordinator(asm: Assembly, cfg: RunConfig, startTime: Long):
    private val n = asm.enclaveCount

    /** Logical upstream links of each enclave: (source enclave, delay; None = same tag). */
    private val upstream: Vector[Vector[(Int, Option[Duration])]] =
      val b = Vector.fill(n)(Vector.newBuilder[(Int, Option[Duration])])
      asm.crossEdges.foreach((s, d, e) => if !e.physical then b(d) += ((s, e.delay)))
      b.map(_.result().distinct)

    /** Enclaves that can receive events from outside logical time. */
    private val physicalSources: Vector[Boolean] =
      val owners = asm.actions.filter(_.physical).map(_.owner) ++ asm.watchdogs.map(_.owner)
      val ids = owners.map(asm.enclaveOf).toSet ++
        asm.crossEdges.collect { case (_, d, e) if e.physical => d }
      Vector.tabulate(n)(ids.contains)

    // Every enclave starts at the start tag (startup) until it publishes its own next tag.
    private val net = Array.fill[Option[Tag]](n)(Some(Tag(startTime, 0)))
    private val ltc = Array.fill[Option[Tag]](n)(None)
    private val done = Array.fill(n)(false)
    private val granted = Array.fill[Option[Tag]](n)(None)
    private var stop: Option[Tag] = None
    private var runs: Vector[Scheduler] = Vector.empty

    def attach(rs: Vector[Scheduler]): Unit = runs = rs

    private def plus(t: Tag, d: Option[Duration]): Tag = d.fold(t)(t.delay)
    private def minT(a: Option[Tag], b: Option[Tag]): Option[Tag] = (a ++ b).minOption
    private def wakeAll(): Unit = runs.foreach(_.wakeUnsafe())

    /** Earliest tag at which each enclave may still send: a fixed point over upstream links. */
    private def eot(now: Long): Array[Option[Tag]] =
      val floor = Option.when(!cfg.fast)(Tag(now, 0))
      val e = Array.tabulate(n) { i =>
        if done(i) then None
        else if physicalSources(i) then minT(net(i), floor)
        else net(i)
      }
      var changed = true
      var rounds = 0
      while changed && rounds <= n do
        changed = false
        rounds += 1
        for
          i <- 0 until n
          if !done(i)
          (u, d) <- upstream(i)
        do
          val c = minT(e(i), e(u).map(plus(_, d)))
          if c != e(i) then
            e(i) = c
            changed = true
      e

    /** Publishes `t` as the next tag of `me`; true if `me` may process it now. */
    def canProcess(me: Int, t: Tag, now: Long): Boolean = synchronized {
      // An undrained message may be earlier than `t`: publishing `t` would overstate `net(me)`.
      runs(me).remote.isEmpty && {
        if net(me) != Some(t) then
          net(me) = Some(t)
          if n > 1 then wakeAll()
        upstream(me).isEmpty || {
          val e = eot(now)
          upstream(me).forall { (u, d) =>
            done(u) || ltc(u).exists(l => Ordering[Tag].lteq(t, plus(l, d))) ||
            e(u).forall(x => Ordering[Tag].lt(t, plus(x, d)))
          }
        }
      }
    }

    /** Called after the physical wait: `me` starts `t` unless a message or a stop came first. */
    def begin(me: Int, t: Tag): Boolean = synchronized {
      val ok = runs(me).remote.isEmpty && net(me).contains(t) &&
        stop.forall(Ordering[Tag].lteq(t, _))
      if ok then granted(me) = Some(t)
      ok
    }

    /** True if no upstream enclave can send to `me` any more. */
    def noMoreInput(me: Int, now: Long): Boolean = synchronized {
      // An undrained message is input; `send` holds this lock, so the check is atomic.
      runs(me).remote.isEmpty && {
        net(me) = None
        upstream(me).isEmpty || {
          val e = eot(now)
          upstream(me).forall((u, _) => done(u) || e(u).isEmpty)
        }
      }
    }

    def completed(me: Int, t: Tag): Unit = synchronized {
      ltc(me) = Some(t)
      if n > 1 then wakeAll()
    }

    def finished(me: Int): Unit = synchronized {
      done(me) = true
      net(me) = None
      if n > 1 then wakeAll()
    }

    /** Delivers a message and lowers the receiver's next tag before the sender completes. */
    def send(to: Int, m: Remote): Unit = synchronized {
      runs(to).remote.add(m)
      m.tag.foreach(t => net(to) = minT(net(to), Some(t)))
      runs(to).wakeUnsafe()
    }

    /** Stop at `t`, but not before a tag that an enclave has already started. */
    def requestStop(t: Tag): Unit = synchronized {
      val floor = (0 until n).filterNot(done).map(i => granted(i).getOrElse(Tag(startTime, 0)))
      val cand = (t +: floor.map(_.nextMicrostep)).max
      stop = Some(stop.fold(cand)(Ordering[Tag].min(_, cand)))
      wakeAll()
    }

    def stopTag: Option[Tag] = synchronized(stop)

  /** Mode-entry kinds. */
  private enum Entry:
    case Reset, History, Initial

  private enum Key:
    case Startup
    case TimerK(id: Int)
    case ActionK(id: Int)
    case EdgeK(id: Int)
    case WatchdogK(id: Int)
    case ModeEntry(mode: Mode, entry: Entry)

  private final case class Stashed(key: Key, value: Any, remaining: Long, microstep: Long)

  private final case class Phys(action: Int, value: Any, time: Long)

  private final class Buffer:
    val ports = mutable.LinkedHashMap.empty[Int, Any]
    val schedules = mutable.ArrayBuffer.empty[(Int, Any, Duration)]
    var mode: Option[ModeTransition] = None
    var stop = false

    /** Fast mode only: `Some(extra)` starts a watchdog, `None` stops it. */
    val watchdogs = mutable.ArrayBuffer.empty[(Int, Option[Duration])]

  /** Mutable state of one run. Only the scheduler fiber changes it, except port buffers. */
  private final class Scheduler(
      asm: Assembly,
      cfg: RunConfig,
      startTime: Long,
      dispatcher: Dispatcher[IO],
      me: Int,
      coord: Coordinator
  ):
    private def mine(r: Reactor): Boolean = asm.enclaveOf(r) == me

    /** Messages from other enclaves. */
    val remote = ConcurrentLinkedQueue[Remote]()
    private val startTag = Tag(startTime, 0)
    private var current = startTag
    private var begun = false // `current` has been processed
    private var epoch = 0L
    private val portVal = Array.fill[Any](asm.ports.size)(null)
    private val portEpoch = Array.fill(asm.ports.size)(-1L)
    private val actVal = Array.fill[Any](asm.actions.size)(null)
    private val actEpoch = Array.fill(asm.actions.size)(-1L)
    private val timerEpoch = Array.fill(asm.timers.size)(-1L)
    private val lastTag = Array.fill[Option[Tag]](asm.actions.size)(None)
    private val stateVal: Array[Any] = asm.states.map(_.init()).toArray
    private val builtins = mutable.Set.empty[(Reactor, BuiltinKind)]
    private val queue = mutable.TreeMap.empty[Tag, mutable.LinkedHashMap[Key, Any]]
    private val activeMode = mutable.Map.empty[Reactor, Mode]
    private val everActive = mutable.Set.empty[Mode]
    private val stash = mutable.Map.empty[Mode, mutable.ArrayBuffer[Stashed]]
    private val startupDone = Array.fill(asm.reactions.size)(false)
    private val triggered = java.util.BitSet(asm.reactions.size)
    private val modeRequests = mutable.LinkedHashMap.empty[Reactor, ModeTransition]
    private val inbox = ConcurrentLinkedQueue[Phys]()

    // Watchdogs. A start or stop bumps the generation; an expiry of an older generation is void.
    private val wdGen = AtomicLongArray(asm.watchdogs.size)
    private val wdEpoch = Array.fill(asm.watchdogs.size)(-1L)
    private val wdInbox = ConcurrentLinkedQueue[(Int, Long)]()
    private val asyncError = AtomicReference[Option[Throwable]](None)

    /** Locks of reactors with watchdogs: handlers and reactions of the owner exclude each other. */
    private val locks: Map[Reactor, AnyRef] =
      asm.watchdogs.map(_.owner).distinct.map(r => r -> new Object).toMap
    private val trace = Vector.newBuilder[TraceEntry]
    private def stopTag: Option[Tag] = coord.stopTag
    private val timeoutTag = cfg.timeout.map(d => Tag(startTime + d.toNanos, 0))
    private val levelEnd: Array[Int] =
      val ends = Array.fill(asm.levels)(0)
      asm.reactions.foreach(ri => ends(ri.level) = ri.rid + 1)
      ends

    // Initial modes and timers.
    asm.modes.filter(_.initial).foreach(m => activeMode(m.owner) = m)
    markEverActive()
    insert(startTag, Key.Startup, ())
    asm.timers.indices.foreach { i =>
      if active(asm.timerChains(i)) && mine(asm.timers(i).owner) then
        insert(Tag(startTime + asm.timers(i).offset.toNanos, 0), Key.TimerK(i), ())
    }

    private def active(chain: List[Mode]): Boolean =
      chain.forall(m => activeMode.get(m.owner).exists(_ eq m))

    private def markEverActive(): Unit =
      asm.modes.foreach(m => if active(m :: Assembly.reactorChain(m.owner)) then everActive += m)

    private def insert(t: Tag, k: Key, v: Any): Unit =
      queue.getOrElseUpdate(t, mutable.LinkedHashMap.empty).update(k, v)

    private def has(t: Tag, k: Key): Boolean = queue.get(t).exists(_.contains(k))

    private def remove(t: Tag, k: Key): Unit =
      queue.get(t).foreach { m =>
        m.remove(k)
        if m.isEmpty then queue.remove(t)
      }

    private def pileUp(t0: Tag, k: Key): Tag =
      var t = t0
      while has(t, k) do t = t.nextMicrostep
      t

    private def afterStop(t: Tag): Boolean =
      stopTag.exists(Ordering[Tag].gt(t, _)) || timeoutTag.exists(Ordering[Tag].gt(t, _))

    private def keyChain(k: Key): List[Mode] = k match
      case Key.TimerK(i)       => asm.timerChains(i)
      case Key.ActionK(i)      => asm.actionChains(i)
      case Key.EdgeK(i)        => asm.edges(i).chain
      case Key.WatchdogK(i)    => asm.watchdogChains(i)
      case Key.ModeEntry(_, _) => Nil
      case Key.Startup         => Nil

    // Scheduling

    /** LF `lf_schedule_trigger` rules. `physicalNow` is set for physical actions. */
    private def scheduleAction(aid: Int, value: Any, extra: Duration, physicalNow: Option[Long]) =
      val a = asm.actions(aid)
      val delay = extra.max(Duration.Zero) + a.minDelay
      val key = Key.ActionK(aid)
      var t = physicalNow match
        case Some(now) => Tag(math.max(now + delay.toNanos, startTime), 0)
        case None      => current.delay(delay)
      var drop = false
      a.minSpacing match
        case None     => t = pileUp(t, key)
        case Some(ms) =>
          lastTag(aid).foreach { last =>
            val earliest = last.time + ms.toNanos
            if earliest > t.time || (earliest == t.time && ms.isZero) then
              a.policy match
                case Policy.Drop    => drop = true
                case Policy.Replace =>
                  if has(last, key) then
                    insert(last, key, value)
                    drop = true
                  else t = Tag(earliest, 0)
                case Policy.Update => remove(last, key)
                case Policy.Defer  => t = Tag(earliest, 0)
          }
      if !drop then
        if Ordering[Tag].lteq(t, current) then t = current.nextMicrostep
        t = pileUp(t, key)
        if !afterStop(t) then
          lastTag(aid) = Some(t)
          insert(t, key, value)

    def schedulePhysical[T](a: Action[T], v: T, extra: Duration): IO[Unit] =
      if !a.physical then IO.raiseError(ReactorError(s"$a is not a physical action"))
      else
        IO.realTime.flatMap { now =>
          IO(inbox.add(Phys(asm.actionId(a), v, now.toNanos + extra.max(Duration.Zero).toNanos)))
        } *> wake

    // Wake signal: a flag plus the callback of a waiting `awaitSignal`. Any thread may wake the
    // loop directly; going through a `Dispatcher` raced with its release at the end of a run.
    private val woken = java.util.concurrent.atomic.AtomicBoolean(false)
    private val waiter = AtomicReference[Either[Throwable, Unit] => Unit](null)

    def wakeUnsafe(): Unit =
      woken.set(true)
      Option(waiter.getAndSet(null)).foreach(_(Right(())))

    def wake: IO[Unit] = IO(wakeUnsafe())

    private def drainInbox(now: Long): Unit =
      var m = remote.poll()
      while m != null do
        val e = asm.edges(m.edge)
        val key = Key.EdgeK(m.edge)
        // A logical message is never late unless physical events raced with coordination.
        val t0 = m.tag.getOrElse(Tag(now + e.delay.getOrElse(Duration.Zero).toNanos, 0))
        val late = Ordering[Tag].lt(t0, current) || (begun && t0 == current)
        val t = pileUp(if late then current.nextMicrostep else t0, key)
        if !afterStop(t) then insert(t, key, m.value)
        m = remote.poll()
      var p = inbox.poll()
      while p != null do
        scheduleAction(p.action, p.value, Duration.Zero, Some(p.time))
        p = inbox.poll()
      var w = wdInbox.poll()
      while w != null do
        insertWatchdog(w._1, w._2, -1L)
        w = wdInbox.poll()

    // Watchdogs

    /** Expiry event at `(expiration, 0)`, or the next microstep if that tag has passed. */
    private def insertWatchdog(i: Int, expiration: Long, gen: Long): Unit =
      val key = Key.WatchdogK(i)
      val t0 = Tag(expiration, 0)
      val t = pileUp(if Ordering[Tag].lteq(t0, current) then current.nextMicrostep else t0, key)
      if !afterStop(t) then insert(t, key, gen)

    private def dequeueWatchdog(i: Int): Unit =
      val key = Key.WatchdogK(i)
      queue.collectFirst { case (t, m) if m.contains(key) => t }.foreach(remove(_, key))

    private def expiration(i: Int, extra: Duration): Long =
      current.time + asm.watchdogs(i).timeout.toNanos + extra.max(Duration.Zero).toNanos

    /** Fast mode: expiry is a logical event; a restart or stop replaces it. */
    private def startWatchdogLogical(i: Int, extra: Duration): Unit =
      val gen = wdGen.incrementAndGet(i)
      dequeueWatchdog(i)
      insertWatchdog(i, expiration(i, extra), gen)

    private def stopWatchdogLogical(i: Int): Unit =
      val _ = wdGen.incrementAndGet(i)
      dequeueWatchdog(i)

    /** Real-time mode: a fiber waits for physical time to pass the expiration. */
    private def startWatchdogPhysical(i: Int, extra: Duration): Unit =
      val exp = expiration(i, extra)
      val gen = wdGen.incrementAndGet(i)
      dispatcher.unsafeRunAndForget(watch(i, gen, exp).evalOn(Runtime.watchdogEc))

    private def watch(i: Int, gen: Long, exp: Long): IO[Unit] =
      val w = asm.watchdogs(i)
      val sleep = IO.realTime.flatMap { now =>
        val d = exp - now.toNanos
        if d <= 0 then IO.unit
        else
          IO.async_[Unit] { cb =>
            val _ = Runtime.watchdogTimer.schedule(
              (() => cb(Right(()))): Runnable,
              d,
              TimeUnit.NANOSECONDS
            )
          }
      }
      val fire = IO.realTime.flatMap { now =>
        IO.blocking {
          locks(w.owner).synchronized {
            if wdGen.get(i) != gen then false
            else
              runHandler(i, Tag(exp, 0), now.toNanos)
              wdInbox.add(i -> exp)
              true
          }
        }
      }
      (sleep *> fire)
        .handleError { e =>
          asyncError.compareAndSet(None, Some(e))
          true
        }
        .flatMap(woke => if woke then wake else IO.unit)

    private def runHandler(i: Int, t: Tag, physNow: Long): Unit =
      val w = asm.watchdogs(i)
      try
        w.handler match
          case Body.Imperative(f, _) => f(HandlerCtx(w, t, physNow))
          case Body.Pure(_, _)       =>
            throw ReactorError(s"watchdog $w: pure handlers are not supported")
          case Body.Empty => ()
      catch
        case e: ReactorError => throw e
        case e: Exception    => throw ReactorError(s"watchdog $w handler failed at $t: $e")

    /** What a watchdog handler can do: state of its reactor, its physical actions, stop. */
    private final class HandlerCtx(w: Watchdog, val tag: Tag, val physicalTime: Long)
        extends ReactionContext:
      def startTime: Long = Scheduler.this.startTime
      private def no(what: String): Nothing =
        throw ReactorError(s"watchdog $w handler cannot $what")
      def read[T](p: Port[T]): Option[T] = no(s"read $p")
      def write[T](p: Port[T], v: T): Unit = no(s"write $p")
      def readAction[T](a: Action[T]): Option[T] = no(s"read $a")
      // Logical actions: relative to the expiry tag (fast mode runs the handler in the loop).
      def schedule[T](a: Action[T], v: T, extra: Duration): Unit =
        if !w.effects.contains(a) then no(s"schedule $a, which is not among its effects")
        if a.physical then dispatcher.unsafeRunAndForget(schedulePhysical(a, v, extra))
        else if cfg.fast then scheduleAction(asm.actionId(a), v, extra, None)
        else
          val _ = inbox.add(Phys(asm.actionId(a), v, tag.time + extra.max(Duration.Zero).toNanos))
      def stateGet[T](s: State[T]): T =
        if s.owner ne w.owner then no(s"read state $s of another reactor")
        stateVal(asm.stateId(s)).asInstanceOf[T]
      def stateSet[T](s: State[T], v: T): Unit =
        if s.owner ne w.owner then no(s"write state $s of another reactor")
        stateVal(asm.stateId(s)) = v
      def timerPresent(t: Timer): Boolean = false
      def builtinPresent(b: Builtin): Boolean = false
      def setMode(m: Mode): Unit = no(s"set mode $m")
      def requestStop(): Unit = coord.requestStop(Tag(0, 0))
      def physicalHandle[T](a: Action[T]): PhysicalHandle[T] =
        if !a.physical then no(s"use $a, which is not a physical action")
        new PhysicalHandle[T]:
          def schedule(v: T, extra: Duration): IO[Unit] = schedulePhysical(a, v, extra)
          def unsafeSchedule(v: T, extra: Duration): Unit =
            dispatcher.unsafeRunAndForget(schedulePhysical(a, v, extra))
      def watchdogStart(x: Watchdog, extra: Duration): Unit = no(s"start $x")
      def watchdogStop(x: Watchdog): Unit = no(s"stop $x")
      def watchdogPresent(x: Watchdog): Boolean = false

    // Ports

    private def trigger(rid: Int): Unit =
      val ri = asm.reactions(rid)
      if active(ri.chain) then triggered.set(rid)

    private def setPort(pid: Int, v: Any, physNow: Long): Unit =
      portVal(pid) = v
      portEpoch(pid) = epoch
      asm.portReaders(pid).foreach(trigger)
      asm.outEdges(pid).foreach { e =>
        if active(e.chain) then
          if !mine(asm.ports(e.dst).owner) then remoteOut += e.id
          else if !e.isDelayed then setPort(e.dst, v, physNow)
          else delayedOut(e.id) = physNow
      }

    /** Delayed connections carry the final value of the source port at the end of the tag. */
    private val delayedOut = mutable.LinkedHashMap.empty[Int, Long]

    /** Connections to other enclaves carry the final value of the source port at the tag. */
    private val remoteOut = mutable.LinkedHashSet.empty[Int]

    private def flushRemote(): Unit =
      remoteOut.foreach { id =>
        val e = asm.edges(id)
        val tag = Option.unless(e.physical)(e.delay.fold(current)(current.delay))
        coord.send(asm.enclaveOf(asm.ports(e.dst).owner), Remote(id, portVal(e.src), tag))
      }
      remoteOut.clear()

    private def flushDelayed(): Unit =
      delayedOut.foreach { (id, physNow) =>
        val e = asm.edges(id)
        val key = Key.EdgeK(id)
        val d = e.delay.getOrElse(Duration.Zero)
        val t0 = if e.physical then Tag(physNow + d.toNanos, 0) else current.delay(d)
        val t1 = if Ordering[Tag].lteq(t0, current) then current.nextMicrostep else t0
        val t = pileUp(t1, key)
        if !afterStop(t) then insert(t, key, portVal(e.src))
      }
      delayedOut.clear()

    // Reaction execution

    private final class Ctx(ri: ReactionInfo, buf: Buffer, val physicalTime: Long)
        extends ReactionContext
        with View:
      private def r = ri.reaction
      def tag: Tag = current
      def startTime: Long = Scheduler.this.startTime

      def read[T](p: Port[T]): Option[T] =
        val pid = asm.portId(p)
        if !ri.readPorts.contains(pid) then
          throw ReactorError(s"$r reads $p, which it does not declare")
        buf.ports.get(pid) match
          case Some(v) => Some(v.asInstanceOf[T])
          case None    =>
            if portEpoch(pid) == epoch then Some(portVal(pid).asInstanceOf[T]) else None

      def write[T](p: Port[T], v: T): Unit =
        val pid = asm.portId(p)
        if !ri.writePorts.contains(pid) then
          throw ReactorError(s"$r writes $p, which is not among its effects")
        buf.ports(pid) = v

      def readAction[T](a: Action[T]): Option[T] =
        val aid = asm.actionId(a)
        if !ri.triggerActions.contains(aid) then
          throw ReactorError(s"$r reads $a, which is not among its triggers")
        if actEpoch(aid) == epoch then Some(actVal(aid).asInstanceOf[T]) else None

      def schedule[T](a: Action[T], v: T, extra: Duration): Unit =
        val aid = asm.actionId(a)
        if !ri.effectActions.contains(aid) then
          throw ReactorError(s"$r schedules $a, which is not among its effects")
        if a.physical then dispatcher.unsafeRunAndForget(schedulePhysical(a, v, extra))
        else buf.schedules += ((aid, v, extra))

      def stateGet[T](s: State[T]): T =
        if s.owner ne r.owner then throw ReactorError(s"$r reads state $s of another reactor")
        stateVal(asm.stateId(s)).asInstanceOf[T]

      def stateSet[T](s: State[T], v: T): Unit =
        if s.owner ne r.owner then throw ReactorError(s"$r writes state $s of another reactor")
        stateVal(asm.stateId(s)) = v

      def timerPresent(t: Timer): Boolean = timerEpoch(asm.timerId(t)) == epoch

      def builtinPresent(b: Builtin): Boolean = builtins.contains(b.owner -> b.kind)

      def setMode(m: Mode): Unit =
        val tr = r.effects.collectFirst { case t @ ModeTransition(`m`, _) => t }
        buf.mode = Some(tr.getOrElse(throw ReactorError(s"$r sets mode $m without declaring it")))

      def requestStop(): Unit = buf.stop = true

      private def ownWatchdog(w: Watchdog, what: String): Int =
        val i = asm.watchdogId(w)
        if !ri.effectWatchdogs.contains(i) then
          throw ReactorError(s"$r ${what}s $w, which is not among its effects")
        i

      // Real time: at once, under the owner's lock, so a running fiber sees the new generation.
      def watchdogStart(w: Watchdog, extra: Duration): Unit =
        val i = ownWatchdog(w, "start")
        if cfg.fast then buf.watchdogs += ((i, Some(extra))) else startWatchdogPhysical(i, extra)

      def watchdogStop(w: Watchdog): Unit =
        val i = ownWatchdog(w, "stop")
        if cfg.fast then buf.watchdogs += ((i, None))
        else
          val _ = wdGen.incrementAndGet(i)

      def watchdogPresent(w: Watchdog): Boolean = wdEpoch(asm.watchdogId(w)) == epoch

      def physicalHandle[T](a: Action[T]): PhysicalHandle[T] =
        if !a.physical then throw ReactorError(s"$a is not a physical action")
        new PhysicalHandle[T]:
          def schedule(v: T, extra: Duration): IO[Unit] = schedulePhysical(a, v, extra)
          def unsafeSchedule(v: T, extra: Duration): Unit =
            dispatcher.unsafeRunAndForget(schedulePhysical(a, v, extra))

      // View
      def apply[T](p: Port[T]): Option[T] = read(p)
      def apply[T](s: State[T]): T = stateGet(s)
      def apply[T](a: Action[T]): Option[T] = readAction(a)
      def values[T](m: MultiPort[T]): Vector[Option[T]] = m.channels.map(read)
      def present(t: Timer): Boolean = timerPresent(t)
      def present(b: Builtin): Boolean = builtinPresent(b)
      def present(w: Watchdog): Boolean = watchdogPresent(w)

      def applyEffects(es: Effects): Unit = es.items.foreach {
        case Effect.SetPort(p, v)       => write(p, v)
        case Effect.Schedule(a, v, d)   => schedule(a, v, d)
        case Effect.SetState(s, v)      => stateSet(s, v)
        case Effect.SetMode(m)          => setMode(m)
        case Effect.RequestStop         => requestStop()
        case Effect.WatchdogStart(w, d) => watchdogStart(w, d)
        case Effect.WatchdogStop(w)     => watchdogStop(w)
      }

    private def runBody(b: Body, ctx: Ctx): Unit = b match
      case Body.Imperative(f, _) => f(ctx)
      case Body.Pure(f, _)       => ctx.applyEffects(f(ctx))
      case Body.Empty            => ()

    private def runOne(rid: Int): IO[(Int, Buffer)] =
      IO.realTime.flatMap { now =>
        IO {
          val ri = asm.reactions(rid)
          val buf = Buffer()
          val ctx = Ctx(ri, buf, now.toNanos)
          val body = ri.reaction.deadline match
            case Some(Deadline(d, Some(h))) if now.toNanos - current.time > d.toNanos => h
            case _ => ri.reaction.body
          try
            locks.get(ri.reaction.owner) match
              case Some(l) => l.synchronized(runBody(body, ctx))
              case None    => runBody(body, ctx)
          catch
            case e: ReactorError => throw e
            case e: Exception    =>
              throw ReactorError(
                s"reaction ${ri.reaction} failed at ${current.relativeTo(startTime)}: $e"
              )
          rid -> buf
        }
      }

    private def runLevels: IO[Unit] = IO.defer {
      val i = triggered.nextSetBit(0)
      if i < 0 then IO.unit
      else
        val end = levelEnd(asm.reactions(i).level)
        val batch = Iterator
          .iterate(i)(j => triggered.nextSetBit(j + 1))
          .takeWhile(j => j >= 0 && j < end)
          .toVector
        batch.foreach(triggered.clear)
        val exec =
          if cfg.workers > 1 && batch.size > 1 then IO.parTraverseN(cfg.workers)(batch)(runOne)
          else batch.traverse(runOne)
        exec.flatMap(bufs => IO.realTime.map(t => commit(bufs, t.toNanos))) *> runLevels
    }

    private def commit(bufs: Vector[(Int, Buffer)], physNow: Long): Unit =
      bufs.sortBy(_._1).foreach { (rid, buf) =>
        val ri = asm.reactions(rid)
        if cfg.trace then
          trace += TraceEntry(
            current.relativeTo(startTime),
            ri.reaction.fqn,
            buf.ports.toVector.map((p, v) => asm.ports(p).fqn -> v)
          )
        buf.ports.foreach((p, v) => setPort(p, v, physNow))
        buf.schedules.foreach((a, v, d) => scheduleAction(a, v, d, None))
        buf.mode.foreach(t => modeRequests(ri.reaction.owner) = t)
        if buf.stop then coord.requestStop(current.nextMicrostep)
        buf.watchdogs.foreach {
          case (i, Some(extra)) => startWatchdogLogical(i, extra)
          case (i, None)        => stopWatchdogLogical(i)
        }
      }

    // Tags

    private def stashEvent(k: Key, v: Any, t: Tag): Unit =
      keyChain(k).reverse.find(m => !activeMode.get(m.owner).exists(_ eq m)) match
        case Some(m) =>
          stash.getOrElseUpdate(m, mutable.ArrayBuffer.empty) +=
            Stashed(k, v, t.time - current.time, t.microstep)
        case None => ()

    private def processTag(g: Tag, last: Boolean): IO[Unit] = IO.defer {
      current = g
      begun = true
      epoch += 1
      builtins.clear()
      val events = queue.remove(g).getOrElse(mutable.LinkedHashMap.empty)
      IO.realTime.flatMap { now =>
        IO {
          events.foreach { (k, v) =>
            if !active(keyChain(k)) then stashEvent(k, v, g)
            else
              k match
                case Key.Startup =>
                  triggerBuiltin(BuiltinKind.Startup, _ => true)
                case Key.TimerK(i) =>
                  timerEpoch(i) = epoch
                  asm.timerReaders(i).foreach(trigger)
                  asm.timers(i).period.filter(_.isPositive).foreach { p =>
                    val next = Tag(g.time + p.toNanos, 0)
                    if !afterStop(next) then insert(next, k, ())
                  }
                case Key.ActionK(i) =>
                  actVal(i) = v
                  actEpoch(i) = epoch
                  asm.actionReaders(i).foreach(trigger)
                case Key.EdgeK(i)     => setPort(asm.edges(i).dst, v, now.toNanos)
                case Key.WatchdogK(i) =>
                  // Fast mode: fire unless restarted or stopped; real time: the fiber fired.
                  val fire = !cfg.fast || wdGen.get(i) == v.asInstanceOf[Long]
                  if fire then
                    if cfg.fast then runHandler(i, g, now.toNanos)
                    wdEpoch(i) = epoch
                    asm.watchdogReaders(i).foreach(trigger)
                case Key.ModeEntry(m, entry) =>
                  if entry == Entry.Reset then
                    triggerBuiltin(BuiltinKind.Reset, ri => ri.chain.exists(_ eq m))
                  triggerBuiltin(BuiltinKind.Startup, _ => true)
          }
          if last then
            triggerBuiltin(BuiltinKind.Shutdown, ri => ri.chain.forall(everActive.contains))
        }
      } *> runLevels *> IO(endOfTag(g))
    }

    private def triggerBuiltin(kind: BuiltinKind, extra: ReactionInfo => Boolean): Unit =
      asm.reactions.foreach { ri =>
        val once = kind != BuiltinKind.Startup || !startupDone(ri.rid)
        if ri.triggerBuiltins.contains(kind) && once && active(ri.chain) && extra(ri) &&
          mine(ri.reaction.owner)
        then
          if kind == BuiltinKind.Startup then startupDone(ri.rid) = true
          builtins += ri.reaction.owner -> kind
          triggered.set(ri.rid)
      }

    private def endOfTag(g: Tag): Unit =
      flushDelayed()
      flushRemote()
      val requests = modeRequests.toVector
      modeRequests.clear()
      requests.foreach((r, tr) => transition(r, tr, g))
      coord.completed(me, g)

    private def inRegion(chain: List[Mode], m: Mode): Boolean = chain.exists(_ eq m)

    private def transition(r: Reactor, tr: ModeTransition, g: Tag): Unit =
      val old = activeMode(r)
      val next = tr.mode
      // Suspend all events of the old mode.
      val moved = for
        (t, evs) <- queue.toVector
        (k, v) <- evs.toVector
        if inRegion(keyChain(k), old)
      yield (t, k, v)
      moved.foreach { (t, k, v) =>
        remove(t, k)
        stash.getOrElseUpdate(old, mutable.ArrayBuffer.empty) +=
          Stashed(k, v, t.time - g.time, t.microstep)
      }
      activeMode(r) = next
      val entryTag = g.nextMicrostep
      val first = !everActive.contains(next)
      if tr.history && !first then
        stash.remove(next).getOrElse(mutable.ArrayBuffer.empty).foreach { s =>
          val t0 = if s.remaining <= 0 then entryTag else Tag(g.time + s.remaining, s.microstep)
          val t = pileUp(t0, s.key)
          if !afterStop(t) then insert(t, s.key, s.value)
        }
        insert(entryTag, Key.ModeEntry(next, Entry.History), ())
      else
        // Reset: forget the past of the region and start it again.
        stash.keys.toVector.foreach { m =>
          if (m eq next) || inRegion(Assembly.reactorChain(m.owner), next) then stash.remove(m)
        }
        asm.modes.foreach { m =>
          if m.initial && inRegion(Assembly.reactorChain(m.owner), next) then
            activeMode(m.owner) = m
        }
        asm.states.indices.foreach { i =>
          if asm.states(i).reset && inRegion(asm.stateChains(i), next) then
            stateVal(i) = asm.states(i).init()
        }
        asm.timers.indices.foreach { i =>
          val chain = asm.timerChains(i)
          if inRegion(chain, next) && active(chain) then
            val off = asm.timers(i).offset.toNanos
            val t = if off == 0 then entryTag else Tag(g.time + off, 0)
            if !afterStop(t) then insert(pileUp(t, Key.TimerK(i)), Key.TimerK(i), ())
        }
        insert(entryTag, Key.ModeEntry(next, if first then Entry.Initial else Entry.Reset), ())
      markEverActive()

    // Main loop

    private def finalTag: Option[Tag] =
      (stopTag.toList ++ timeoutTag.toList).minOption

    /** Waits until physical time reaches `t`. True if woken early by an external event. */
    private def waitUntil(t: Long): IO[Boolean] =
      if cfg.fast then IO.pure(false)
      else
        IO.realTime.flatMap { now =>
          val d = t - now.toNanos
          if d <= 0 then IO.pure(false)
          else
            IO.race(IO.sleep(FiniteDuration(d, TimeUnit.NANOSECONDS)), awaitSignal).map(_.isRight)
        }

    private def resetSignal: IO[Unit] = IO(woken.set(false))

    /** Completes after a wake since the last `resetSignal`. */
    private def awaitSignal: IO[Unit] = IO.async[Unit] { cb =>
      IO {
        waiter.set(cb)
        if woken.get then Option(waiter.getAndSet(null)).foreach(_(Right(())))
        Some(IO(waiter.compareAndSet(cb, null)).void)
      }
    }

    private def finish(t: Tag): IO[RunResult] =
      processTag(t, last = true) *>
        IO(asm.watchdogs.indices.foreach(i => wdGen.incrementAndGet(i))) *>
        IO(coord.finished(me)) *>
        IO(RunResult(startTime, t.relativeTo(startTime), trace.result()))

    /** Events already produced but not drained: watchdog expiries, enclave messages. */
    private def pending: Boolean = !wdInbox.isEmpty || !remote.isEmpty

    /** Processes `t` when the coordinator allows it and physical time has reached it. */
    private def step(t: Tag, now: Long, last: Boolean): IO[RunResult] =
      if !coord.canProcess(me, t, now) then awaitSignal *> loop
      else
        waitUntil(t.time).flatMap { early =>
          if early || !coord.begin(me, t) then loop
          else if last then finish(t)
          else processTag(t, last = false) *> loop
        }

    def loop: IO[RunResult] =
      resetSignal *> IO(asyncError.get).flatMap(_.fold(IO.unit)(IO.raiseError)) *>
        IO.realTime
          .flatMap { now =>
            IO {
              drainInbox(now.toNanos)
              (queue.headOption.map(_._1), finalTag, now.toNanos)
            }
          }
          .flatMap {
            case (Some(t), fin, now) if fin.forall(Ordering[Tag].lteq(t, _)) =>
              step(t, now, last = fin.contains(t))
            case (_, Some(fin), now)
                if cfg.keepalive || queue.nonEmpty || pending || !coord.noMoreInput(me, now) =>
              step(fin, now, last = true)
            case (_, _, now) if cfg.keepalive || pending || !coord.noMoreInput(me, now) =>
              awaitSignal *> loop
            case (_, _, _) => finish(current.nextMicrostep)
          }
