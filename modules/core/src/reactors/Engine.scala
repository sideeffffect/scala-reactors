package reactors

import java.util.concurrent.{ConcurrentLinkedQueue, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLongArray, AtomicReference}
import scala.collection.mutable
import scala.util.control.NonFatal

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

/** What the engine needs from an effect system. Both methods may be called from any thread. */
trait Platform:

  /** Runs `f` soon, on another thread, with the physical time (ns since the epoch) of that moment.
    * Must not block.
    */
  def submit(f: Long => Unit): Unit

  /** As `submit`, for `f` that may block (a watchdog handler waits for its reactor's lock). */
  def submitBlocking(f: Long => Unit): Unit

/** The effect-free reactor engine: event queue, levels, modes, watchdogs, enclave coordination.
  * Effect-system modules (`runtime-typelevel`, `runtime-zio`) drive it: they read the clock, wait,
  * run a level's reactions (maybe in parallel) and expose start, stop and schedule.
  *
  * Driver loop of one enclave `s` (see both runtime modules):
  * {{{
  * s.resetSignal(); s.next(now) match
  *   case Next.Await         => wait for s.onWake, loop
  *   case Next.Finish(t)     => processTag(t, last = true); s.finishRun(t)
  *   case Next.Step(t, last) =>
  *     if !s.canProcess(t, now) then wait for s.onWake, loop
  *     else if waitUntil(t.time) woke early || !s.begin(t) then loop
  *     else processTag(t, last); if last then s.finishRun(t) else loop
  * processTag(t, last) = s.beginTag(t, now, last); while s.nextBatch() is non-empty do
  *   run each `s.runOne(rid, now)` (in parallel if s.workers > 1), s.commit(results, now)
  *   end; s.endOfTag(t)
  * }}}
  */
object Engine:

  /** Watchdog timer thread, outside any effect-system pool, as reactor-c has a thread per watchdog.
    * A reaction body that blocks a pool worker (the slow reaction a watchdog must detect) could
    * otherwise hold the timer and delay the expiry. Consequence: real-time watchdogs follow the
    * real clock, also under a virtual-time test kit.
    */
  private[reactors] lazy val watchdogTimer: java.util.concurrent.ScheduledExecutorService =
    java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r =>
      val t = Thread(r, "reactors-watchdog")
      t.setDaemon(true)
      t
    }

  /** The schedulers of one run (one per enclave) and their coordinator. */
  final class Program private[reactors] (
      val asm: Assembly,
      val cfg: RunConfig,
      val startTime: Long,
      platform: Platform
  ):
    private val coord = Coordinator(asm, cfg, startTime)
    val schedulers: Vector[Scheduler] = (0 until asm.enclaveCount).toVector.map { i =>
      Scheduler(asm, cfg, startTime, platform, i, coord)
    }
    coord.attach(schedulers)

    /** Schedules a physical action from outside the program, at physical time `now`. */
    def schedule[T](a: Action[T], v: T, extra: Duration, now: Long): Unit =
      // A single enclave also covers reactors created by mutations after assembly.
      val i = if asm.enclaveCount == 1 then 0 else asm.enclaveOf(a.owner)
      schedulers(i).enqueuePhysical(a, v, extra, now)

    /** Asks the program to stop at the next microstep. */
    def stop(): Unit = coord.requestStop(Tag(0, 0))

    /** One trace for all enclaves: by tag, then enclave, then execution order. */
    def merge(rs: Vector[RunResult]): RunResult = Engine.merge(startTime, rs)

  def program(asm: Assembly, cfg: RunConfig, startTime: Long, platform: Platform): Program =
    Program(asm, cfg, startTime, platform)

  /** What a driver does next. */
  enum Next:
    case Step(t: Tag, last: Boolean)
    case Await
    case Finish(t: Tag)

  /** One trace for all enclaves: by tag, then enclave, then execution order. */
  private[reactors] def merge(startTime: Long, rs: Vector[RunResult]): RunResult =
    if rs.size == 1 then rs.head
    else
      RunResult(
        startTime,
        rs.map(_.finalTag).max,
        rs.flatMap(_.trace).sortBy(_.tag)
      )

  /** A message on a connection between enclaves. `tag` is None on a physical connection. */
  private[reactors] final case class Remote(edge: Int, value: Any, tag: Option[Tag])

  /** Local coordinator of enclaves (a local RTI). An enclave may process tag `t` only when every
    * upstream enclave has completed `t` minus the connection delay, or cannot send anything before
    * `t`. All methods are synchronized; tags `None` mean "none". Wakes run after the lock is
    * released (a driver may resume inline in the waker) and never wake the caller: an enclave that
    * woke itself on each turn busy-waited for its upstream.
    */
  private[reactors] final class Coordinator(asm: Assembly, cfg: RunConfig, startTime: Long):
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

    /** Runs `body` under the lock, then wakes the enclaves it added to the set. */
    private def locked[A](body: mutable.BitSet => A): A =
      val wake = mutable.BitSet()
      val a = synchronized(body(wake))
      wake.foreach(runs(_).wakeUnsafe())
      a

    private def others(wake: mutable.BitSet, me: Int): Unit =
      for i <- 0 until n if i != me do wake += i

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
    def canProcess(me: Int, t: Tag, now: Long): Boolean = locked { wake =>
      // An undrained message may be earlier than `t`: publishing `t` would overstate `net(me)`.
      runs(me).remote.isEmpty && {
        if net(me) != Some(t) then
          net(me) = Some(t)
          others(wake, me)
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

    /** Publishes `next` as the next tag of `me`; true if no upstream enclave can send to `me` any
      * more. `next` is the final tag that `me` processes if input may still come, else None.
      */
    def noMoreInput(me: Int, next: Option[Tag], now: Long): Boolean = locked { wake =>
      // An undrained message is input; `send` holds this lock, so the check is atomic.
      runs(me).remote.isEmpty && {
        if net(me) != next then
          net(me) = next
          others(wake, me)
        upstream(me).isEmpty || {
          val e = eot(now)
          upstream(me).forall((u, _) => done(u) || e(u).isEmpty)
        }
      }
    }

    def completed(me: Int, t: Tag): Unit = locked { wake =>
      ltc(me) = Some(t)
      others(wake, me)
    }

    def finished(me: Int): Unit = locked { wake =>
      done(me) = true
      net(me) = None
      others(wake, me)
    }

    /** Delivers a message and lowers the receiver's next tag before the sender completes. */
    def send(to: Int, m: Remote): Unit = locked { wake =>
      runs(to).remote.add(m)
      m.tag.foreach(t => net(to) = minT(net(to), Some(t)))
      wake += to
    }

    /** Stop at `t`, but not before a tag that an enclave has already started. */
    def requestStop(t: Tag): Unit = locked { wake =>
      val floor = (0 until n).filterNot(done).map(i => granted(i).getOrElse(Tag(startTime, 0)))
      val cand = (t +: floor.map(_.nextMicrostep)).max
      stop = Some(stop.fold(cand)(Ordering[Tag].min(_, cand)))
      wake ++= 0 until n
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

  /** A physical event. It names the action, not its id: ids change when a mutation reassembles. */
  private final case class Phys(action: Action[?], value: Any, time: Long)

  /** Outputs of one reaction, committed after its level. */
  final class Buffer private[reactors] ():
    private[reactors] val ports = mutable.LinkedHashMap.empty[Int, Any]
    private[reactors] val schedules = mutable.ArrayBuffer.empty[(Int, Any, Duration)]
    private[reactors] var mode: Option[ModeTransition] = None
    private[reactors] var stop = false

    /** Structural changes of a mutation. */
    private[reactors] var changes: Vector[Change] = Vector.empty

    /** Fast mode only: `Some(extra)` starts a watchdog, `None` stops it. */
    private[reactors] val watchdogs = mutable.ArrayBuffer.empty[(Int, Option[Duration])]

  /** Mutable state of one enclave. Only its driver loop changes it, except port buffers. */
  final class Scheduler private[reactors] (
      asm0: Assembly,
      cfg: RunConfig,
      val startTime: Long,
      platform: Platform,
      me: Int,
      coord: Coordinator
  ):
    /** The current program; a mutation replaces it (see [[remap]]). */
    private var asm = asm0
    private def mine(r: Reactor): Boolean = asm.enclaveOf(r) == me

    /** Messages from other enclaves. */
    private[reactors] val remote = ConcurrentLinkedQueue[Remote]()
    private val startTag = Tag(startTime, 0)
    private var current = startTag
    private var begun = false // `current` has been processed
    private var epoch = 0L
    // Arrays indexed by element ids; a mutation remaps them (see `remap`).
    private var portVal = Array.fill[Any](asm.ports.size)(null)
    private var portEpoch = Array.fill(asm.ports.size)(-1L)
    private var actVal = Array.fill[Any](asm.actions.size)(null)
    private var actEpoch = Array.fill(asm.actions.size)(-1L)
    private var timerEpoch = Array.fill(asm.timers.size)(-1L)
    private var lastTag = Array.fill[Option[Tag]](asm.actions.size)(None)
    private var stateVal: Array[Any] = asm.states.map(_.init()).toArray
    private val builtins = mutable.Set.empty[(Reactor, BuiltinKind)]
    private var queue = mutable.TreeMap.empty[Tag, mutable.LinkedHashMap[Key, Any]]
    private val activeMode = mutable.Map.empty[Reactor, Mode]
    private val everActive = mutable.Set.empty[Mode]
    private val stash = mutable.Map.empty[Mode, mutable.ArrayBuffer[Stashed]]
    private var startupDone = Array.fill(asm.reactions.size)(false)
    private var triggered = java.util.BitSet(asm.reactions.size)

    /** Reactions run at the current tag (kept only in programs with mutations). */
    private var ran = java.util.BitSet(asm.reactions.size)

    /** Reactors deleted at the current tag, with their subtrees; removed at the end of the tag. */
    private val dying = mutable.LinkedHashSet.empty[Reactor]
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
    private def levelEnds(a: Assembly): Array[Int] =
      val ends = Array.fill(a.levels)(0)
      a.reactions.foreach(ri => ends(ri.level) = ri.rid + 1)
      ends
    private var levelEnd: Array[Int] = levelEnds(asm)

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

    /** Schedules a physical action at physical time `now` and wakes the loop. Any thread. */
    def enqueuePhysical[T](a: Action[T], v: T, extra: Duration, now: Long): Unit =
      if !a.physical then throw ReactorError(s"$a is not a physical action")
      inbox.add(Phys(a, v, now + extra.max(Duration.Zero).toNanos))
      wakeUnsafe()

    /** As `enqueuePhysical`, at the physical time of a later moment on another thread. */
    private def schedulePhysical[T](a: Action[T], v: T, extra: Duration): Unit =
      if !a.physical then throw ReactorError(s"$a is not a physical action")
      platform.submit(now => enqueuePhysical(a, v, extra, now))

    // Wake signal: a flag plus the callback of a waiting driver. Any thread may wake the loop
    // directly (in cats-effect, going through a `Dispatcher` raced with its release).
    private val woken = AtomicBoolean(false)
    private val waiter = AtomicReference[() => Unit](null)

    def wakeUnsafe(): Unit =
      woken.set(true)
      Option(waiter.getAndSet(null)).foreach(_())

    /** Clears the wake flag. A driver calls it at the start of each loop turn. */
    def resetSignal(): Unit = woken.set(false)

    /** Calls `cb` once after a wake since the last `resetSignal` (at once if one happened). */
    def onWake(cb: () => Unit): Unit =
      waiter.set(cb)
      if woken.get then Option(waiter.getAndSet(null)).foreach(_())

    /** Unregisters `cb` if it has not been called. */
    def cancelWake(cb: () => Unit): Unit =
      val _ = waiter.compareAndSet(cb, null)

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
        // The action is gone if a mutation deleted its reactor.
        asm.findAction(p.action).foreach(scheduleAction(_, p.value, Duration.Zero, Some(p.time)))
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

    /** Real-time mode: the watchdog timer waits for physical time to pass the expiration. */
    private def startWatchdogPhysical(i: Int, extra: Duration): Unit =
      val exp = expiration(i, extra)
      val gen = wdGen.incrementAndGet(i)
      platform.submit { now =>
        val d = exp - now
        if d <= 0 then platform.submitBlocking(fireWatchdog(i, gen, exp))
        else
          val _ = Engine.watchdogTimer.schedule(
            (() => platform.submitBlocking(fireWatchdog(i, gen, exp))): Runnable,
            d,
            TimeUnit.NANOSECONDS
          )
      }

    private def fireWatchdog(i: Int, gen: Long, exp: Long)(now: Long): Unit =
      val w = asm.watchdogs(i)
      val woke =
        try
          locks(w.owner).synchronized {
            if wdGen.get(i) != gen then false
            else
              runHandler(i, Tag(exp, 0), now)
              wdInbox.add(i -> exp)
              true
          }
        catch
          case NonFatal(e) =>
            asyncError.compareAndSet(None, Some(e))
            true
      if woke then wakeUnsafe()

    private def runHandler(i: Int, t: Tag, physNow: Long): Unit =
      val w = asm.watchdogs(i)
      try
        w.handler match
          case Body.Imperative(f, _)               => f(HandlerCtx(w, t, physNow))
          case Body.Pure(_, _) | Body.Mutate(_, _) =>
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
        if a.physical then schedulePhysical(a, v, extra)
        else if cfg.fast then scheduleAction(asm.actionId(a), v, extra, None)
        else
          val _ = inbox.add(Phys(a, v, tag.time + extra.max(Duration.Zero).toNanos))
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
          def schedule(v: T, extra: Duration): Unit = schedulePhysical(a, v, extra)
      def watchdogStart(x: Watchdog, extra: Duration): Unit = no(s"start $x")
      def watchdogStop(x: Watchdog): Unit = no(s"stop $x")
      def watchdogPresent(x: Watchdog): Boolean = false

    // Ports

    private def trigger(rid: Int): Unit =
      val ri = asm.reactions(rid)
      if active(ri.chain) then
        // Mutation priorities rule this out; the check guards the engine's own invariants.
        if ran.get(rid) then
          throw ReactorError(
            s"${ri.reaction} would run twice at ${current.relativeTo(startTime)} after a mutation"
          )
        triggered.set(rid)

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
        if a.physical then schedulePhysical(a, v, extra)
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

      def changes(cs: Vector[Change]): Unit = buf.changes = cs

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
          def schedule(v: T, extra: Duration): Unit = schedulePhysical(a, v, extra)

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
      case Body.Mutate(f, _)     =>
        val m = f(ctx)
        ctx.applyEffects(m.effects)
        ctx.changes(m.changes)

    /** Runs reaction `rid` at physical time `now`. Reactions of one batch may run in parallel. */
    def runOne(rid: Int, now: Long): (Int, Buffer) =
      val ri = asm.reactions(rid)
      val buf = Buffer()
      val ctx = Ctx(ri, buf, now)
      val body = ri.reaction.deadline match
        case Some(Deadline(d, Some(h))) if now - current.time > d.toNanos => h
        case _                                                            => ri.reaction.body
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

    /** Worker count for running a batch in parallel. */
    def workers: Int = cfg.workers

    /** The triggered reactions of the lowest triggered level, removed from the triggered set; empty
      * when no reaction is triggered. They do not depend on each other.
      */
    def nextBatch(): Vector[Int] =
      val i = triggered.nextSetBit(0)
      if i < 0 then Vector.empty
      else
        val end = levelEnd(asm.reactions(i).level)
        val batch = Iterator
          .iterate(i)(j => triggered.nextSetBit(j + 1))
          .takeWhile(j => j >= 0 && j < end)
          .toVector
        batch.foreach(triggered.clear)
        batch

    /** Applies the outputs of one batch, in reaction order. */
    def commit(bufs: Vector[(Int, Buffer)], physNow: Long): Unit =
      val sorted = bufs.sortBy(_._1)
      if asm.hasMutations then sorted.foreach((rid, _) => ran.set(rid))
      sorted.foreach { (rid, buf) =>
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
      val muts = sorted.collect {
        case (rid, buf) if buf.changes.nonEmpty => asm.reactions(rid).reaction -> buf.changes
      }
      if muts.nonEmpty then mutate(muts, physNow)

    // Mutations

    private def subtree(r: Reactor): Vector[Reactor] =
      r +: r.decls.flatMap {
        case Decl.ChildDecl(_, _, ms, _) => ms.flatMap(subtree)
        case _                           => Vector.empty
      }

    private def reject(m: Reaction, why: String): Nothing =
      throw ReactorError(s"mutation $m at ${current.relativeTo(startTime)}: $why")

    /** An own output of the mutation's reactor is a destination only if the mutation declares it as
      * an effect: its readers are outside, so only that declaration orders them after the mutation.
      * Ports of contained reactors need no declaration: every reaction they contain comes after the
      * mutation anyway.
      */
    private def checkDeclared(m: Reaction, pairs: Vector[(Port[?], Port[?])]): Unit =
      val effects = m.effects.flatMap {
        case ps: PortSet[?] => ps.channels
        case _              => Vector.empty
      }
      pairs.foreach { (_, d) =>
        if (d.owner eq m.owner) && !d.isInput && !effects.contains(d) then
          reject(m, s"$d is not among its effects")
      }

    /** Applies the changes of the mutations of one level, in reaction order, then reassembles. */
    private def mutate(muts: Vector[(Reaction, Vector[Change])], physNow: Long): Unit =
      val touched = mutable.LinkedHashSet.empty[Reactor]
      val created = mutable.ArrayBuffer.empty[Reactor]
      val connected = mutable.ArrayBuffer.empty[Connection]
      muts.foreach { (m, changes) =>
        val owner = m.owner
        changes.foreach {
          case Change.Create(name, r) =>
            if r.isSealed || r.parent.isDefined || (r eq asm.main) then
              reject(m, s"$r already belongs to a program")
            if r.isEnclave then reject(m, s"$r cannot be an enclave")
            val names = owner.decls.collect { case Decl.ChildDecl(n, _, _, _) => n }
            if names.contains(name) then reject(m, s"${owner.fqn} already has a child $name")
            owner.adoptDynamic(r, name, m.mode)
            touched += owner
            created += r
          case Change.Delete(r) =>
            val isChild = owner.decls.exists {
              case Decl.ChildDecl(_, _, Vector(c), false) => c eq r
              case _                                      => false
            }
            if !isChild then reject(m, s"$r is not a child of ${owner.fqn} outside a bank")
            dying ++= subtree(r)
          case Change.Connect(from, to, after, physical) =>
            val c = Connection(owner, m.mode, Vector(from), Vector(to), false, after, physical)
            checkDeclared(m, Assembly.pairs(c))
            owner.addConnectionDynamic(c)
            touched += owner
            connected += c
          case Change.Disconnect(from, to) =>
            val wanted = Assembly.pairs(
              Connection(owner, m.mode, Vector(from), Vector(to), false, None, false)
            )
            checkDeclared(m, wanted)
            val gone = owner.removeConnections { c =>
              val ps = Assembly.pairs(c)
              ps.nonEmpty && ps.forall(wanted.contains)
            }
            val missing = wanted.filterNot(w => gone.exists(Assembly.pairs(_).contains(w)))
            if missing.nonEmpty then reject(m, s"no connection ${missing.mkString(", ")} to remove")
            touched += owner
        }
      }
      if touched.nonEmpty then
        val n =
          try Assembly.reassemble(asm, touched.toSet)
          catch
            case e: AssemblyError =>
              throw ReactorError(
                s"mutation ${muts.map(_._1).mkString(", ")} at ${current.relativeTo(startTime)} " +
                  s"rejected: ${e.errors.mkString("; ")}"
              )
        remap(n)
        created.foreach(r => start(subtree(r)))
        connected.foreach(propagate(_, physNow))
      // Deleted reactors: shutdown reactions at this tag.
      asm.reactions.foreach { ri =>
        val r = ri.reaction.owner
        if dying.contains(r) && ri.triggerBuiltins.contains(BuiltinKind.Shutdown) &&
          active(ri.chain) && !builtins.contains(r -> BuiltinKind.Shutdown)
        then triggered.set(ri.rid)
      }
      dying.foreach(r => builtins += r -> BuiltinKind.Shutdown)

    /** A new connection carries a value its source already has at this tag (thesis Alg. 7). */
    private def propagate(c: Connection, physNow: Long): Unit =
      Assembly.pairs(c).foreach { (s, d) =>
        (asm.findPort(s), asm.findPort(d)) match
          case (Some(si), Some(_)) if portEpoch(si) == epoch =>
            asm.outEdges(si).find(_.connection eq c).foreach { e =>
              if e.isDelayed then delayedOut(e.id) = physNow
              else setPort(e.dst, portVal(si), physNow)
            }
          case _ => ()
      }

    /** Startup of created reactors at the current tag: initial modes, startup reactions, timers. */
    private def start(rs: Vector[Reactor]): Unit =
      val set = rs.toSet
      asm.modes.foreach(m => if m.initial && set.contains(m.owner) then activeMode(m.owner) = m)
      markEverActive()
      asm.reactions.foreach { ri =>
        if set.contains(ri.reaction.owner) && ri.triggerBuiltins.contains(BuiltinKind.Startup) &&
          active(ri.chain)
        then
          startupDone(ri.rid) = true
          builtins += ri.reaction.owner -> BuiltinKind.Startup
          triggered.set(ri.rid)
      }
      asm.timers.indices.foreach { i =>
        val t = asm.timers(i)
        if set.contains(t.owner) && active(asm.timerChains(i)) then
          if t.offset.isZero then
            timerEpoch(i) = epoch
            asm.timerReaders(i).foreach(trigger)
            t.period.filter(_.isPositive).foreach { p =>
              val next = Tag(current.time + p.toNanos, 0)
              if !afterStop(next) then insert(next, Key.TimerK(i), ())
            }
          else
            val next = Tag(current.time + t.offset.toNanos, 0)
            if !afterStop(next) then insert(pileUp(next, Key.TimerK(i)), Key.TimerK(i), ())
      }

    /** End of a tag with deletions: the deleted reactors and their connections disappear. */
    private def removeDying(): Unit =
      val roots = dying.filter(r => r.parent.forall(p => !dying.contains(p))).toVector
      val touched = roots.flatMap(_.parent).toSet
      roots.foreach { r =>
        r.parent.foreach { p =>
          p.removeChild(r)
          val _ = p.removeConnections(c =>
            Assembly.pairs(c).exists((a, b) => dying.contains(a.owner) || dying.contains(b.owner))
          )
        }
      }
      dying.foreach { r =>
        activeMode.remove(r)
        modeRequests.remove(r)
      }
      dying.clear()
      remap(Assembly.reassemble(asm, touched))

    /** Moves all state indexed by element ids from the current program to `n`. Events and values of
      * elements that no longer exist are dropped.
      */
    private def remap(n: Assembly): Unit =
      val o = asm
      def moved[A: scala.reflect.ClassTag, E](
          news: Vector[E],
          arr: Array[A],
          find: E => Option[Int],
          init: E => A
      ): Array[A] =
        Array.tabulate(news.size)(i => find(news(i)).fold(init(news(i)))(arr(_)))
      portVal = moved(n.ports, portVal, o.findPort, _ => null)
      portEpoch = moved(n.ports, portEpoch, o.findPort, _ => -1L)
      actVal = moved(n.actions, actVal, o.findAction, _ => null)
      actEpoch = moved(n.actions, actEpoch, o.findAction, _ => -1L)
      lastTag = moved(n.actions, lastTag, o.findAction, _ => None)
      timerEpoch = moved(n.timers, timerEpoch, o.findTimer, _ => -1L)
      stateVal = moved(n.states, stateVal, o.findState, _.init())
      val oldRid = o.reactions.map(ri => ri.reaction -> ri.rid).toMap
      def bits(b: java.util.BitSet): java.util.BitSet =
        val nb = java.util.BitSet(n.reactions.size)
        n.reactions.foreach(ri =>
          oldRid.get(ri.reaction).foreach(i => if b.get(i) then nb.set(ri.rid))
        )
        nb
      triggered = bits(triggered)
      ran = bits(ran)
      startupDone = n.reactions.map(ri => oldRid.get(ri.reaction).exists(startupDone(_))).toArray
      val edgeIds = n.edges.map(e => (n.ports(e.src), n.ports(e.dst)) -> e.id).toMap
      def edge(i: Int): Option[Int] =
        edgeIds.get((o.ports(o.edges(i).src), o.ports(o.edges(i).dst)))
      def key(k: Key): Option[Key] = k match
        case Key.Startup         => Some(k)
        case Key.TimerK(i)       => n.findTimer(o.timers(i)).map(Key.TimerK(_))
        case Key.ActionK(i)      => n.findAction(o.actions(i)).map(Key.ActionK(_))
        case Key.EdgeK(i)        => edge(i).map(Key.EdgeK(_))
        case Key.WatchdogK(_)    => None // programs with mutations have no watchdogs
        case Key.ModeEntry(m, _) => Option.when(n.modes.contains(m))(k)
      val q = mutable.TreeMap.empty[Tag, mutable.LinkedHashMap[Key, Any]]
      queue.foreach { (t, evs) =>
        val m = mutable.LinkedHashMap.empty[Key, Any]
        evs.foreach((k, v) => key(k).foreach(m.update(_, v)))
        if m.nonEmpty then q(t) = m
      }
      queue = q
      stash.keys.toVector.foreach { m =>
        if !n.modes.contains(m) then stash.remove(m)
        else stash(m) = stash(m).flatMap(st => key(st.key).map(k => st.copy(key = k)))
      }
      val d = delayedOut.toVector.flatMap((i, t) => edge(i).map(_ -> t))
      delayedOut.clear()
      delayedOut ++= d
      asm = n
      levelEnd = levelEnds(n)

    // Tags

    private def stashEvent(k: Key, v: Any, t: Tag): Unit =
      keyChain(k).reverse.find(m => !activeMode.get(m.owner).exists(_ eq m)) match
        case Some(m) =>
          stash.getOrElseUpdate(m, mutable.ArrayBuffer.empty) +=
            Stashed(k, v, t.time - current.time, t.microstep)
        case None => ()

    /** Starts tag `g` at physical time `now`: takes its events and triggers reactions. The driver
      * then runs batches and calls `endOfTag`.
      */
    def beginTag(g: Tag, now: Long, last: Boolean): Unit =
      current = g
      begun = true
      epoch += 1
      builtins.clear()
      ran.clear()
      val events = queue.remove(g).getOrElse(mutable.LinkedHashMap.empty)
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
            case Key.EdgeK(i)     => setPort(asm.edges(i).dst, v, now)
            case Key.WatchdogK(i) =>
              // Fast mode: fire unless restarted or stopped; real time: the fiber fired.
              val fire = !cfg.fast || wdGen.get(i) == v.asInstanceOf[Long]
              if fire then
                if cfg.fast then runHandler(i, g, now)
                wdEpoch(i) = epoch
                asm.watchdogReaders(i).foreach(trigger)
            case Key.ModeEntry(m, entry) =>
              if entry == Entry.Reset then
                triggerBuiltin(BuiltinKind.Reset, ri => ri.chain.exists(_ eq m))
              triggerBuiltin(BuiltinKind.Startup, _ => true)
      }
      if last then triggerBuiltin(BuiltinKind.Shutdown, ri => ri.chain.forall(everActive.contains))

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

    /** Ends tag `g`: delayed and remote outputs, mode transitions, coordinator. */
    def endOfTag(g: Tag): Unit =
      flushDelayed()
      flushRemote()
      if dying.nonEmpty then removeDying()
      val requests = modeRequests.toVector.filter((r, _) => asm.hasReactor(r))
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

    /** Fast mode: no waiting for physical time. */
    def fast: Boolean = cfg.fast

    /** Ends the run at `t` after its last tag was processed. */
    def finishRun(t: Tag): RunResult =
      asm.watchdogs.indices.foreach(i => wdGen.incrementAndGet(i))
      coord.finished(me)
      RunResult(startTime, t.relativeTo(startTime), trace.result())

    /** Events already produced but not drained: watchdog expiries, enclave messages. */
    private def pending: Boolean = !wdInbox.isEmpty || !remote.isEmpty

    /** True if the coordinator lets this enclave process `t` (it publishes `t` as next tag). */
    def canProcess(t: Tag, now: Long): Boolean = coord.canProcess(me, t, now)

    /** After the physical wait: true if `t` may start (no message or stop came first). */
    def begin(t: Tag): Boolean = coord.begin(me, t)

    /** Drains inboxes at physical time `now` and decides the next step. Throws an error raised on
      * another thread (a watchdog handler).
      */
    /** Fast mode: the queue holds only armed watchdogs. As in reactor-c, an armed watchdog is no
      * event, so the program may starve (real time never queues an unfired expiry).
      */
    private def armedOnly: Boolean =
      cfg.fast && queue.nonEmpty && queue.valuesIterator.forall(_.keysIterator.forall {
        case Key.WatchdogK(_) => true
        case _                => false
      })

    def next(now: Long): Next =
      asyncError.get.foreach(e => throw e)
      drainInbox(now)
      (queue.headOption.map(_._1), finalTag) match
        case (Some(t), fin)
            if fin.forall(Ordering[Tag].lteq(t, _)) &&
              (!armedOnly || cfg.keepalive || pending || !coord.noMoreInput(me, Some(t), now)) =>
          Next.Step(t, last = fin.contains(t))
        case (Some(_), None) => Next.Finish(current.nextMicrostep)
        case (_, Some(fin))
            if cfg.keepalive || (queue.nonEmpty && !armedOnly) || pending || !coord.noMoreInput(
              me,
              Some(fin),
              now
            ) =>
          Next.Step(fin, last = true)
        case _ if cfg.keepalive || pending || !coord.noMoreInput(me, None, now) => Next.Await
        case _ => Next.Finish(current.nextMicrostep)
