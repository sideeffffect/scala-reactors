package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import java.util.concurrent.{ConcurrentLinkedQueue, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLong, AtomicReference}
import scala.collection.mutable
import scala.util.control.NonFatal

import caps.unsafe.unsafeAssumePure

/** Run options. Names follow LF target properties, except `stopLookahead`: in fast mode a stop
  * requested at tag g takes effect at g delayed by it (0: one microstep), and no enclave runs a tag
  * at or after another live enclave's earliest tag delayed by it (feature 015). Feature 034: `seed`
  * (LF `seed`) seeds [[Rng]]; `verifyDeterminism` runs every pure reaction twice and fails the run
  * if the two runs differ ([[Replay]]); `io` is where [[Io]] goes.
  */
@caps.assumeSafe
final case class RunConfig(
    fast: Boolean = false,
    timeout: Option[Duration] = None,
    keepalive: Boolean = false,
    workers: Int = 1,
    trace: Boolean = true,
    stopLookahead: Duration = Duration.Zero,
    seed: Long = 0L,
    verifyDeterminism: Boolean = false,
    io: IoDriver = IoDriver.Default
)

/** One executed reaction: relative tag, reaction name and the port values it set. */
@caps.assumeSafe
final case class TraceEntry(tag: Tag, reaction: String, writes: Vector[(String, Any)]):
  override def toString: String =
    val w = writes.map((p, v) => s"$p=$v").mkString(", ")
    s"$tag $reaction${if w.isEmpty then "" else s" [$w]"}"

/** Result of a run. Tags are relative to the start time. */
/** `unhandled`: faults without a supervisor in a federate; they stop the whole federation. */
@caps.assumeSafe
final case class RunResult(
    startTime: Long,
    finalTag: Tag,
    trace: Vector[TraceEntry],
    unhandled: Vector[String] = Vector.empty
):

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

  /** How reaction bodies spend physical time (see [[BodyTime]]). */
  def bodyTime: BodyTime = BodyTime.Real

/** How a reaction body spends physical time: what `physicalNow` (LF `lf_time_physical`) reads and
  * what `sleep` (LF `lf_sleep`) does inside a body.
  */
enum BodyTime derives CanEqual:
  /** The system clock: the run time of the body counts; `sleep` blocks the thread. */
  case Real

  /** A virtual clock (a test kit): body code takes no time; `sleep(d)` adds d to the body's clock,
    * and the driver waits d of virtual time after the body ([[Engine.Buffer.slept]]).
    */
  case Virtual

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
  *     else if waitUntil(t.time) woke early || !s.begin(t, now) then loop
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

  /** Physical time from the system clock, in ns since the epoch. */
  private[reactors] def wallNanos(): Long =
    val i = java.time.Instant.now()
    i.getEpochSecond * 1_000_000_000L + i.getNano

  /** The schedulers of one run (one per enclave; in a federate, one per enclave of that federate)
    * and their coordinator. Built first, then [[start]]ed at the start time: a federate learns it
    * from the RTI only after the build (reactor-c initializes its reactors, connects to the RTI,
    * then `_lf_initialize_start_tag`).
    */
  final class Program private[reactors] (
      val asm: Assembly,
      val cfg: RunConfig,
      platform: Platform,
      link: Option[FederateLink] = None
  ) extends caps.Mutable:
    private val coord: Coordinator^ = Coordinator(asm, cfg, link)
    val schedulers: Vector[Scheduler^] = (0 until asm.enclaveCount).toVector
      .filter(i => link.forall(l => asm.federateOfEnclave(i) == l.me))
      .map(i => Scheduler(asm, cfg, platform, i, coord))
    coord.attach(schedulers)

    /** Read-only views: other threads only reach thread-safe methods of a scheduler. */
    private val views: Vector[Scheduler] = schedulers
    private var started: Option[Long] = None

    def startTime: Long = started.getOrElse(throw ReactorError("the program has not started"))

    /** Fixes the start time: startup and first timer events, then (federate) frames from the
      * network. Drivers run the schedulers after it.
      */
    private[reactors] update def start(t: Long): Unit =
      started = Some(t)
      coord.start(t)
      schedulers.foreach(_.start(t))
      // `FederateLink` is not capture-checked (Coordinator lambdas over a `Mutable` link fail, 3.10.1):
      // its `attach` takes a pure coordinator.
      link.foreach(_.attach(coord.unsafeAssumePure))

    /** Stops background work of this program (pending horizon republishes). Drivers call it when
      * the run ends.
      */
    update def release(): Unit = coord.release()

    /** Schedules a physical action from outside the program, at physical time `now`. */
    def schedule[T](a: Action[T], v: T, extra: Duration, now: Long): Unit =
      // Reactors created by mutations are in the enclave of their nearest static ancestor.
      val i =
        if asm.enclaveCount == 1 then 0
        else
          Iterator
            .iterate(Option(a.owner))(_.flatMap(_.parent))
            .takeWhile(_.isDefined)
            .flatten
            .find(asm.hasReactor)
            .fold(0)(asm.enclaveOf)
      // A loop: a lambda over a read-only `Mutable` view fails (3.10.1).
      var k = 0
      while k < views.size && views(k).enclave != i do k += 1
      if k < views.size then views(k).enqueuePhysical(a, v, extra, now)
      else throw ReactorError(s"$a is not in this program (another federate)")

    /** Asks the program to stop at the next microstep. */
    update def stop(): Unit = coord.requestStop(Tag(0, 0))

    /** One trace for all enclaves: by tag, then enclave, then execution order. */
    def merge(rs: Vector[RunResult]): RunResult = Engine.merge(startTime, rs)

  def program(asm: Assembly, cfg: RunConfig, startTime: Long, platform: Platform): Program =
    if asm.federation.isDefined then
      throw ReactorError(s"${asm.main} is a federation: run it with runFederation or runFederate")
    val p = Program(asm, cfg, platform)
    p.start(startTime)
    p

  /** The program of one federate, not started: build it, say hello through `link`, then
    * [[Program.start]] it at the start time from the RTI.
    */
  def federate(asm: Assembly, cfg: RunConfig, platform: Platform, link: FederateLink): Program =
    Program(asm, cfg, platform, Some(link))

  /** A driver's wake callback. Any thread calls it, so it may capture only shared (thread-safe)
    * capabilities.
    */
  type Wake = () ->{caps.any.only[caps.SharedCapability]} Unit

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
        rs.flatMap(_.trace).sortBy(_.tag),
        rs.flatMap(_.unhandled)
      )

  /** Fails if a federate had a fault without a supervisor (it stopped the federation). */
  def checkUnhandled(r: RunResult): RunResult =
    if r.unhandled.nonEmpty then throw ReactorError(r.unhandled.mkString("; "))
    r

  /** A message on a connection between enclaves. `tag` is None on a physical connection. */
  private[reactors] final case class Remote(
      src: Port[?],
      dst: Port[?],
      value: Any,
      tag: Option[Tag]
  )

  /** A link message queued after its intended tag had passed. */
  private final case class Tardy(intended: Tag, value: Any)

  /** Local coordinator of enclaves (a local RTI). An enclave may process tag `t` only when every
    * upstream enclave has completed `t` minus the connection delay, or cannot send anything before
    * `t`. All methods are synchronized; tags `None` mean "none". Wakes run after the lock is
    * released (a driver may resume inline in the waker) and never wake the caller: an enclave that
    * woke itself on each turn busy-waited for its upstream.
    *
    * In a federate (`link` set) it runs only the enclaves of that federate. Links from other
    * federates are inputs whose status comes in frames: `known(e)` is the tag below which no more
    * message can come on link `e` (from messages, `Known` frames and centralized grants). A local
    * enclave starts tag `t` provisionally once its links are known below `t` (decentralized; or on
    * a TAG/PTAG from the RTI, centralized); its scheduler then waits per level for the links it
    * reads (`maxwait`, `absentAfter`). The coordinator publishes `Known` horizons (null messages)
    * for outgoing links and, centralized, NET/LTC to the RTI.
    */
  private[reactors] final class Coordinator(
      asm: Assembly,
      cfg: RunConfig,
      val link: Option[FederateLink]
  ) extends caps.Mutable:
    private val n = asm.enclaveCount
    private def isLocal(i: Int): Boolean = link.forall(l => asm.federateOfEnclave(i) == l.me)
    private def enclaveOfPort(p: Int): Int = asm.enclaveOf(asm.ports(p).owner)
    private val centralized = link.exists(_.federation.coordination == Coordination.Centralized)

    /** The federate's `maxwait` for its link inputs. */
    private val linkMaxwait: Duration =
      link.flatMap(_.spec.maxwait).getOrElse(Duration.Forever)

    /** Logical upstream links of each enclave: (source enclave, delay; None = same tag). */
    private val upstream: Vector[Vector[(Int, Option[Duration])]] =
      val b = Vector.fill(n)(Vector.newBuilder[(Int, Option[Duration])])
      asm.crossEdges.foreach((s, d, e) =>
        if !e.physical && e.link.isEmpty then b(d) += ((s, e.delay))
      )
      b.map(_.result().distinct)

    /** Logical links from other federates into each local enclave, and out of it. */
    private val linkIn: Vector[Vector[ChannelEdge]] = Vector.tabulate(n) { i =>
      if link.isEmpty || !isLocal(i) then Vector.empty
      else asm.links.filter(e => !e.physical && enclaveOfPort(e.dst) == i)
    }
    private val linkOut: Vector[Vector[ChannelEdge]] = Vector.tabulate(n) { i =>
      if link.isEmpty || !isLocal(i) then Vector.empty
      else asm.links.filter(e => !e.physical && enclaveOfPort(e.src) == i)
    }

    /** Enclaves that can receive events from outside logical time. */
    private val physicalSources: Array[Boolean]^ =
      val ids = Coordinator.physicalOwners(asm).map(asm.enclaveOf).toSet ++
        asm.crossEdges.collect { case (_, d, e) if e.physical => d }
      Array.tabulate(n)(ids.contains)

    /** Least delay (ns) from a physical source of each enclave to an output leaving it; None: no
      * path (then the enclave's outputs need no physical bound).
      */
    private val physToOut: Array[Option[Long]]^ = Coordinator.physicalToOutput(asm).toArray

    /** Enclave `me` now has a physical action or a watchdog. */
    update def addPhysicalSource(me: Int): Unit =
      val added = synchronized {
        val a = !physicalSources(me)
        physicalSources(me) = true
        // Created by a mutation: no path analysis for it, so assume no delay.
        physToOut(me) = Some(0L)
        a
      }
      if added then locked(_ => publish(wallNanos()))

    /** `@maxwait` of each enclave (real time only). */
    private val maxwait: Vector[Option[Duration]] =
      val m = Array.fill[Option[Duration]](n)(None)
      asm.reactors.foreach(r =>
        if r.isEnclave && (r ne asm.main) then m(asm.enclaveOf(r)) = r.maxwait
      )
      Vector.tabulate(n)(m(_))

    /** Tag for which a maxwait wake is already scheduled, per enclave. */
    private val maxwaitArmed = Array.fill[Option[Tag]](n)(None)

    /** Real time with `@maxwait`: `me` may start `t` once physical time passes `t + maxwait`.
      * Otherwise a wake at that moment is scheduled (once per tag).
      */
    private[Coordinator] update def maxwaitPassed(me: Int, t: Tag, now: Long): Boolean =
      !cfg.fast && maxwait(me).exists { d =>
        val at = t.time + d.toNanos
        if now >= at then true
        else
          if !maxwaitArmed(me).contains(t) then
            maxwaitArmed(me) = Some(t)
            val wake: Runnable^{this.rd} = () => wakeRun(me)
            val _ = Engine.watchdogTimer.schedule(
              wake,
              at - now,
              TimeUnit.NANOSECONDS
            )
          false
      }

    // Every enclave starts at the start tag (startup) until it publishes its own next tag.
    private val net = Array.fill[Option[Tag]](n)(None)
    private val ltc = Array.fill[Option[Tag]](n)(None)
    // Enclaves of other federates (and the federation itself) are never run here.
    private val done = Array.tabulate(n)(i => !isLocal(i))
    private val granted = Array.fill[Option[Tag]](n)(None)
    private var stop: Option[Tag] = None
    private var runs: Map[Int, Scheduler] = Map.empty

    // Federate state.
    private var startTag = Tag(0, 0)
    private val known = mutable.Map.empty[Int, Tag]

    /** The start time is fixed (see [[Program.start]]). */
    update def start(t: Long): Unit = synchronized {
      startTag = Tag(t, 0)
      (0 until n).foreach(i => net(i) = Some(startTag))
      linkIn.flatten.foreach(e => known(e.id) = e.shift(startTag))
    }
    private val sentKnown = mutable.Map.empty[Int, Tag]

    /** Receiver tag of the last message sent on each outgoing link. */
    private val lastMsg = mutable.Map.empty[Int, Tag]
    private var grant: Option[Tag] = None
    private var ptag: Option[Tag] = None
    // Stop barrier (reactor-c `_lf_increment_tag_barrier_locked`): while a stop is pending, no local
    // enclave reaches the proposed stop tag before STOP_GRANTED.
    private var stopBound: Option[Tag] = None
    private var sentNet: Option[Tag] = None
    private var sentLtc: Option[Tag] = None
    private var sentDone = false
    private var rtiGone = false
    private val armed = mutable.Map.empty[Int, Long]

    // Per enclave: the latest physical time claimed as a floor (in a horizon or a NET). A physical
    // event that comes later gets a tag at or above it (reactor-c reads the clock for
    // `lf_schedule` under the mutex that `bounded_NET` holds).
    private val claimed = Array.fill(n)(Long.MinValue)

    private[Coordinator] update def physFloor(i: Int, now: Long): Long =
      val f = runs.get(i) match
        case Some(s) => s.inboxFloor(now)
        case None    => now
      claimed(i) = math.max(claimed(i), f)
      f

    /** reactor-c `bounded_NET`: the earliest tag at which a physical event of enclave `i` may reach
      * an output leaving it: clock + least delay - 1 ns; None without such a path.
      */
    private[Coordinator] update def outFloor(i: Int, now: Long): Option[Tag] =
      physToOut(i).map { d =>
        val f = physFloor(i, now)
        Tag(if f > Long.MaxValue - d then Long.MaxValue else f + d - 1, 0)
      }

    /** Adds a physical event of enclave `me` at `at`, or at the floor claimed for it if later. */
    private[reactors] def stampPhysical(me: Int, at: Long)(add: Long => Unit): Unit =
      synchronized(add(math.max(at, claimed(me))))

    /** Runs `f` under the lock (a scheduler drains its physical inbox so). */
    private[reactors] def underLock[A](f: => A): A = synchronized(f)

    /** `C`: a parameter of type `Vector[Scheduler]` has a method-local root that cannot flow into
      * `runs` (3.10.1); a capture-set variable bounded to unscoped capabilities can.
      */
    update def attach[C^ <: {caps.any.only[caps.Unscoped]}](rs: Vector[Scheduler^{C}]): Unit =
      // A loop: a lambda over a read-only `Mutable` view fails (3.10.1).
      var k = 0
      while k < rs.size do
        val r: Scheduler = rs(k)
        runs = runs.updated(r.enclave, r)
        k += 1

    /** Wakes the driver of enclave `i`. The coordinator holds read-only views of the schedulers:
      * it cannot change their driver state, only call their thread-safe methods.
      */
    private def wakeRun(i: Int): Unit = runs.get(i) match
      case Some(s) => s.wakeUnsafe()
      case None    => ()

    private def plus(t: Tag, d: Option[Duration]): Tag = d.fold(t)(t.delay)
    private def minT(a: Option[Tag], b: Option[Tag]): Option[Tag] = (a ++ b).minOption
    private def lt(a: Tag, b: Tag): Boolean = Ordering[Tag].lt(a, b)
    private def lteq(a: Tag, b: Tag): Boolean = Ordering[Tag].lteq(a, b)

    /** Runs `body` under the lock, then wakes the enclaves it added to the set. */
    private inline def locked[A](inline body: mutable.BitSet ->{this} A): A =
      val wake = mutable.BitSet()
      val a = synchronized(body(wake))
      wake.foreach(wakeRun)
      a

    private def others(wake: mutable.BitSet, me: Int): Unit =
      runs.keysIterator.foreach(i => if i != me then wake += i)

    /** `base + d` in ns, saturating at Long.MaxValue (`forever`). */
    private[reactors] def after(base: Long, d: Duration): Long =
      if d == Duration.Forever || base > Long.MaxValue - d.toNanos then Long.MaxValue
      else base + d.toNanos

    /** Wakes enclave `i` at physical time `at` (real clock), at most one pending wake each. */
    private def arm(i: Int, at: Long, now: Long): Unit =
      if at != Long.MaxValue && !cfg.fast && armed.get(i).forall(a => at < a || a <= now) then
        armed(i) = at
        val wake: Runnable^{this.rd} = () => wakeRun(i)
        val _ = watchdogTimer.schedule(
          wake,
          math.max(0L, at - now),
          TimeUnit.NANOSECONDS
        )

    /** Earliest tag at which each enclave may still send: a fixed point over upstream links.
      * `outputs`: on links and enclave connections, where a physical source counts from the least
      * delay to such an output (`outFloor`); else (local coordination) from its clock.
      */
    private[Coordinator] update def eot(now: Long, outputs: Boolean = false): Array[Option[Tag]] =
      val e = Array.tabulate(n) { i =>
        if done(i) then None
        else
          val floor =
            if cfg.fast || !physicalSources(i) then None
            else if outputs then outFloor(i, now)
            else Some(Tag(physFloor(i, now), 0))
          val links = linkIn(i).map(x => known(x.id)).filter(_ != Tag.Forever).minOption
          minT(minT(net(i), floor), links)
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

    /** Links into `me` allow starting `t`; else arms a wake at the maxwait expiry. */
    private def linksAllow(me: Int, t: Tag, now: Long): Boolean =
      linkIn(me).isEmpty || {
        if centralized then grant.exists(lteq(t, _)) || ptag.exists(lteq(t, _))
        else
          // reactor-c `lf_wait_until_time`: known one microstep before `t` is enough.
          linkIn(me).forall(e => lteq(t, known(e.id))) || {
            linkIn(me).foreach(pull(_, t))
            val expiry = if cfg.fast then Long.MaxValue else after(t.time, linkMaxwait)
            now >= expiry || {
              arm(me, expiry, now)
              false
            }
          }
      }

    /** Publishes `t` as the next tag of `me`; true if `me` may process it now. */
    update def canProcess(me: Int, t: Tag, now: Long): Boolean = locked { wake =>
      // An undrained message may be earlier than `t`: publishing `t` would overstate `net(me)`.
      runs(me).remote.isEmpty && {
        runs(me).settle()
        if net(me) != Some(t) then
          net(me) = Some(t)
          others(wake, me)
          publish(now)
        stopBound.forall(lt(t, _)) && linksAllow(me, t, now) && (upstream(me).isEmpty || {
          val e = eot(now)
          upstream(me).forall { (u, d) =>
            // After `l`, `u` may still send from `l.nextMicrostep` (reactor-c `lf_delay_strict`).
            done(u) || ltc(u).exists(l => lt(t, plus(l.nextMicrostep, d))) ||
            e(u).forall(x => lt(t, plus(x, d)))
          }
        } || maxwaitPassed(me, t, now)) && stopWindowAllows(me, t, now)
      }
    }

    /** Fast mode with several local enclaves: a stop acts as a connection with delay
      * `stopLookahead` from every enclave to every other one, so the stop tag of a request does not
      * depend on how far other enclaves got (feature 015, FastStopAfterLookahead).
      */
    val stopWindow: Boolean = cfg.fast && link.isEmpty && n > 1
    private val stopDelay = Some(cfg.stopLookahead)

    private[Coordinator] update def stopWindowAllows(me: Int, t: Tag, now: Long): Boolean =
      !stopWindow || {
        val e = eot(now)
        (0 until n).forall(u =>
          u == me || done(u) || ltc(u).exists(l => lt(t, plus(l.nextMicrostep, stopDelay))) ||
            e(u).forall(x => lt(t, plus(x, stopDelay)))
        )
      }

    /** The tag that a stop requested at `current` asks for. */
    def stopRequestTag(current: Tag): Tag =
      if stopWindow then current.delay(cfg.stopLookahead) else current.nextMicrostep

    /** Called after the physical wait: `me` starts `t` unless a message or a stop came first. */
    update def begin(me: Int, t: Tag): Boolean = synchronized {
      val ok = runs(me).remote.isEmpty && net(me).contains(t) &&
        stop.forall(lteq(t, _)) && stopBound.forall(lt(t, _))
      if ok then granted(me) = Some(t)
      ok
    }

    /** Publishes `next` as the next tag of `me`; true if no upstream enclave can send to `me` any
      * more. `next` is the final tag that `me` processes if input may still come, else None.
      */
    update def noMoreInput(me: Int, next: Option[Tag], now: Long): Boolean = locked { wake =>
      // An undrained message is input; `send` holds this lock, so the check is atomic.
      runs(me).remote.isEmpty && {
        runs(me).settle()
        if net(me) != next then
          net(me) = next
          others(wake, me)
          publish(now)
        linkIn(me).forall(e => known(e.id) == Tag.Forever) && (upstream(me).isEmpty || {
          val e = eot(now)
          upstream(me).forall((u, _) => done(u) || e(u).isEmpty)
        })
      }
    }

    update def completed(me: Int, t: Tag, now: Long): Unit = locked { wake =>
      ltc(me) = Some(t)
      others(wake, me)
      publish(now)
    }

    update def finished(me: Int, now: Long): Unit = locked { wake =>
      done(me) = true
      net(me) = None
      others(wake, me)
      publish(now)
    }

    /** Delivers a message and lowers the receiver's next tag before the sender completes. */
    update def send(to: Int, m: Remote): Unit = locked { wake =>
      runs(to).remote.add(m)
      m.tag.foreach(t => net(to) = minT(net(to), Some(t)))
      wake += to
    }

    /** Stop at `t`, but not before a tag that an enclave has already started. In a federate, the
      * RTI collects such a tag from every federate and grants the largest.
      */
    update def requestStop(t: Tag): Unit = locked { wake =>
      val cand = (t +: stopFloor.map(_.nextMicrostep)).max
      link match
        case Some(l) =>
          if stop.isEmpty then
            stopBound = Some(stopBound.fold(cand)(Ordering[Tag].max(_, cand)))
            l.send(Transport.Rti, Frame.StopRequest(l.me, cand))
        case None =>
          stop = Some(stop.fold(cand)(Ordering[Tag].min(_, cand)))
          wake ++= runs.keys
    }

    private def stopFloor: Vector[Tag] =
      (0 until n).filterNot(done(_)).map(i => granted(i).getOrElse(startTag)).toVector

    def stopTag: Option[Tag] = synchronized(stop)

    // Federate

    /** Tag below which no more message can come on link `e`. */
    def knownBelow(e: Int): Tag = synchronized(known(e))

    /** Sends a link value (`Some`) or its absence (`None`) at receiver tag `tag`. `e0` may come
      * from a reassembled program: link ids are stable, port ids are not.
      */
    def sendLink(e0: ChannelEdge, tag: Option[Tag], value: Option[Any]): Unit = synchronized {
      val e = asm.edges(e0.id)
      link.foreach { l =>
        val to = if centralized then Transport.Rti else asm.federateOf(asm.ports(e.dst).owner)
        // `after d > 0` drops the microstep: two sender tags can map to one receiver tag. The
        // later message piles up one microstep later, as in one program (006 pile-up).
        val piled = tag.map(t => lastMsg.get(e.id).filter(lteq(t, _)).fold(t)(_.nextMicrostep))
        value match
          case Some(v) =>
            piled.foreach(lastMsg(e.id) = _)
            l.send(to, Frame.Msg(e.id, piled, e.link.get.codec.encode(v)))
          case None => ()
        tag.foreach { t =>
          // The next sender tag may still map to `t` when the delay drops the microstep.
          val next = if e.delay.exists(_.isPositive) then t else t.nextMicrostep
          val below = lastMsg.get(e.id).fold(next)(m => Ordering[Tag].max(next, m.nextMicrostep))
          if sentKnown.get(e.id).forall(lt(_, below)) then
            sentKnown(e.id) = below
            if value.isEmpty then l.send(to, Frame.Known(e.id, below))
        }
      }
    }

    /** Horizons for outgoing links; centralized also NET, LTC; DONE when all local enclaves are. */
    private[Coordinator] update def publish(now: Long): Unit = link.foreach { l =>
      val to =
        (e: ChannelEdge) =>
          if centralized then Transport.Rti else asm.federateOf(asm.ports(e.dst).owner)
      // While a stop is pending, claim nothing past it: downstream federates then cannot begin a
      // tag above the stop tag before the consensus reaches them.
      val cap = (t: Option[Tag]) => stopBound.fold(t)(b => minT(t, Some(b)))
      if linkOut.exists(_.nonEmpty) then
        val e = eot(now, outputs = true)
        for i <- 0 until n; x <- linkOut(i) do
          val h = cap(e(i)).fold(Tag.Forever)(x.shift)
          if sentKnown.get(x.id).forall(lt(_, h)) then
            sentKnown(x.id) = h
            l.send(to(x), Frame.Known(x.id, h))
      val locals = runs.keys.toVector
      if centralized then
        val floor =
          if cfg.fast then None
          else locals.filter(physicalSources(_)).flatMap(outFloor(_, now)).minOption
        val nx = cap(minT(locals.flatMap(net(_)).minOption, floor)).getOrElse(Tag.Forever)
        if !sentNet.contains(nx) then
          sentNet = Some(nx)
          l.send(Transport.Rti, Frame.Net(l.me, nx))
        val live = locals.filterNot(done(_))
        if live.nonEmpty && live.forall(ltc(_).isDefined) then
          val c = live.flatMap(ltc(_)).min
          if !sentLtc.contains(c) then
            sentLtc = Some(c)
            l.send(Transport.Rti, Frame.Ltc(l.me, c))
      if !sentDone && locals.nonEmpty && locals.forall(done(_)) then
        sentDone = true
        l.send(Transport.Rti, Frame.Done(l.me))
      if !sentDone && !rtiGone then serveDemands(now)
    }

    // Pull on demand (own; replaces a periodic heartbeat). Receiver side: the largest `until`
    // pulled per link. Sender side: unmet demands per outgoing link and for the NET, and the
    // physical time of the pending republish.
    private val pulled = mutable.Map.empty[Int, Tag]
    private val edgeDemand = mutable.Map.empty[Int, Tag]
    private var netDemand: Option[Tag] = None
    private var pullWakeAt = Long.MaxValue
    private var closed = false

    /** Links whose horizon can grow with physical time alone: some federate upstream of the sender
      * (or the sender) has a physical path to an output, or the program has mutations.
      */
    private val pullable: Set[Int] = Coordinator.pullableLinks(asm)

    /** Decentralized: asks the sender of `e` for a horizon of at least `until`. */
    private def pull(e: ChannelEdge, until: Tag): Unit = link.foreach { l =>
      if !cfg.fast && !centralized && pullable(e.id) && lt(known(e.id), until) &&
        pulled.get(e.id).forall(lt(_, until))
      then
        pulled(e.id) = until
        l.send(asm.federateOf(asm.ports(e.src).owner), Frame.Pull(e.id, until))
    }

    /** A scheduler waits inside a tag for link `e` to be known below `until`. */
    def pullLink(e: Int, until: Tag): Unit = synchronized(pull(asm.edges(e), until))

    /** Physical time at which every local physical floor lets a horizon or NET reach `s`
      * (`outFloor` = clock + delay - 1 ns at microstep 0); None if no floor bounds it.
      */
    private def floorTime(s: Tag): Option[Long] =
      if cfg.fast || s.time == Long.MaxValue then None
      else
        runs.keys
          .filter(j => physicalSources(j) && !done(j))
          .flatMap(j => physToOut(j))
          .map(d => s.time - d + 2)
          .maxOption

    /** Drops met demands and arms one republish at the earliest physical time that meets one. */
    private[Coordinator] update def serveDemands(now: Long): Unit =
      edgeDemand.filterInPlace((e, u) => sentKnown.get(e).forall(lt(_, u)))
      netDemand = netDemand.filter(u => sentNet.forall(lt(_, u)))
      val needs = edgeDemand.toVector.map((e, u) => Coordinator.unshift(u, asm.edges(e).delay)) ++
        netDemand
      needs.flatMap(floorTime).filter(_ > now).minOption.foreach { at =>
        if !closed && (at < pullWakeAt || pullWakeAt <= now) then
          pullWakeAt = at
          // The timer thread republishes under the lock.
          val republish: Runnable^{this} = () => locked(_ => if !closed then publish(wallNanos()))
          val _ = watchdogTimer.schedule(
            republish,
            at - now,
            TimeUnit.NANOSECONDS
          )
      }

    /** The run has ended: no more republish. */
    update def release(): Unit = synchronized { closed = true }

    /** A frame from another node (federate side of the protocol). */
    private[reactors] update def receive(from: Int, f: Frame): Unit = locked { wake =>
      f match
        case Frame.Msg(id, tag, bytes) =>
          val e = asm.edges(id)
          val d = enclaveOfPort(e.dst)
          val v = e.link.get.codec.decode(bytes)
          runs(d).remote.add(Remote(asm.ports(e.src), asm.ports(e.dst), v, tag))
          tag.foreach { t =>
            if known.contains(id) then known(id) = Ordering[Tag].max(known(id), t.nextMicrostep)
            net(d) = minT(net(d), Some(t))
          }
          wake += d
        case Frame.Known(id, below) =>
          if known.contains(id) then known(id) = Ordering[Tag].max(known(id), below)
          wake += enclaveOfPort(asm.edges(id).dst)
        // reactor-c `handle_rti_failed_message`: the RTI sends no more grant (TAG forever), unknown
        // inputs no longer hold a level, and every enclave stops one microstep after its current
        // tag. After `Done` the RTI's normal close changes nothing.
        case Frame.Lost(Transport.Rti) | Frame.Failed(Transport.Rti) =>
          if !sentDone && !rtiGone then
            rtiGone = true
            link.foreach { l =>
              l.rtiFailed()
              System.err.println(
                s"reactors: federate ${l.name}: the RTI has failed; it stops one microstep later"
              )
            }
            val s = stopFloor.map(_.nextMicrostep).maxOption.getOrElse(startTag.nextMicrostep)
            stop = Some(stop.fold(s)(Ordering[Tag].min(_, s)))
            stopBound = None
            if centralized then
              grant = Some(Tag.Forever)
              known.keys.toVector.foreach(id => known(id) = Tag.Forever)
            wake ++= runs.keys
        case Frame.Lost(j) =>
          // reactor-c `mark_inputs_known_absent`: decentralized, no input from `j` comes any more
          // (centralized: the RTI's grants say so).
          asm.links.filter(e => asm.federateOf(asm.ports(e.src).owner) == j).foreach { e =>
            if known.contains(e.id) && !centralized then known(e.id) = Tag.Forever
            if isLocal(enclaveOfPort(e.dst)) then wake += enclaveOfPort(e.dst)
          }
        case Frame.Grant(t, provisional) =>
          if provisional then ptag = Some(ptag.fold(t)(Ordering[Tag].max(_, t)))
          else
            grant = Some(grant.fold(t)(Ordering[Tag].max(_, t)))
            known.keys.toVector.foreach(id =>
              known(id) = Ordering[Tag].max(known(id), t.nextMicrostep)
            )
          wake ++= runs.keys
        case Frame.StopQuery(t) =>
          val p = (t +: stopFloor.map(_.nextMicrostep)).max
          stopBound = Some(stopBound.fold(p)(Ordering[Tag].max(_, p)))
          link.foreach(l => l.send(Transport.Rti, Frame.StopReply(l.me, p)))
        case Frame.StopGranted(t) =>
          stop = Some(stop.fold(t)(Ordering[Tag].min(_, t)))
          stopBound = None
          wake ++= runs.keys
        // Served by `publish` below. The horizon of `id` may also wait for incoming links.
        case Frame.Pull(id, until) =>
          edgeDemand(id) = edgeDemand.get(id).fold(until)(Ordering[Tag].max(_, until))
          val s = Coordinator.unshift(until, asm.edges(id).delay)
          linkIn.flatten.foreach(pull(_, s))
        case Frame.PullNet(until) =>
          netDemand = Some(netDemand.fold(until)(Ordering[Tag].max(_, until)))
        case other => throw ReactorError(s"federate: unexpected $other from $from")
      publish(wallNanos())
    }

  private[reactors] object Coordinator:
    /** The least tag `s` with `s` delayed by `d` at or above `until` (at microstep 0 if `d > 0`).
      */
    def unshift(until: Tag, d: Option[Duration]): Tag = d match
      case Some(x) if x.isPositive && until != Tag.Forever =>
        Tag(until.time - x.toNanos + (if until.microstep > 0 then 1 else 0), 0)
      case _ => until

    /** Federates whose NET or horizons can grow with physical time alone: one of their enclaves has
      * a physical path to an output, or the program has mutations (they can add physical sources).
      */
    def floorBounded(a: Assembly): Set[Int] =
      if a.hasMutations then a.federates.indices.toSet
      else
        physicalToOutput(a).zipWithIndex.collect { case (Some(_), i) =>
          a.federateOfEnclave(i)
        }.toSet

    /** Links whose sender, or a federate upstream of it, is [[floorBounded]]. */
    def pullableLinks(a: Assembly): Set[Int] =
      val bounded = floorBounded(a)
      val logical = a.links.filterNot(_.physical)
      def fed(p: Int) = a.federateOf(a.ports(p).owner)
      val up = logical.groupMap(e => fed(e.dst))(e => fed(e.src))
      def reaches(f: Int): Boolean =
        val seen = mutable.Set(f)
        val todo = mutable.Stack(f)
        var found = false
        while !found && todo.nonEmpty do
          val g = todo.pop()
          found = bounded(g)
          up.getOrElse(g, Nil).foreach(u => if seen.add(u) then todo.push(u))
        found
      logical.filter(e => reaches(fed(e.src))).map(_.id).toSet

    /** Owners of physical actions and watchdogs. */
    def physicalOwners(a: Assembly): Vector[Reactor] =
      a.actions.filter(_.physical).map(_.owner) ++ a.watchdogs.map(_.owner)

    /** Per enclave: the least delay (ns) from a physical source of the enclave to a logical output
      * that leaves it (a link or a connection to another enclave), or None without such a path
      * (reactor-c `min_delay_from_physical_action_to_federate_output`, LF
      * `FederateInstance.findOutputsConnectedToPhysicalActions`). Sources: physical actions (their
      * min delay), watchdog expiries (0) and the logical actions their handlers schedule (min
      * delay), physical connections into the enclave (`after`). Paths follow triggers, writes,
      * logical actions (min delay) and connections (`after`) inside the enclave.
      */
    def physicalToOutput(a: Assembly): Vector[Option[Long]] =
      def plus(x: Long, d: Duration): Long =
        if d == Duration.Forever || x > Long.MaxValue - d.toNanos then Long.MaxValue
        else x + d.max(Duration.Zero).toNanos
      val encOfPort = (p: Int) => a.enclaveOf(a.ports(p).owner)
      // Dijkstra over reactions (r) and ports (p); distances in ns.
      val rDist = Array.fill(a.reactions.size)(Long.MaxValue)
      val pDist = Array.fill(a.ports.size)(Long.MaxValue)
      val todo = mutable.PriorityQueue.empty[(Long, Boolean, Int)](using Ordering.by(-_._1))
      def reachR(r: Int, d: Long): Unit = if d < rDist(r) then
        rDist(r) = d
        todo += ((d, true, r))
      def reachP(p: Int, d: Long): Unit = if d < pDist(p) then
        pDist(p) = d
        todo += ((d, false, p))
      def reachAction(i: Int, d: Long): Unit =
        a.actionReaders(i).foreach(reachR(_, plus(d, a.actions(i).minDelay)))
      a.actions.indices.foreach(i => if a.actions(i).physical then reachAction(i, 0L))
      a.watchdogs.indices.foreach { i =>
        a.watchdogReaders(i).foreach(reachR(_, 0L))
        a.watchdogs(i).effects.foreach {
          case x: Action[?] =>
            a.findAction(x).filterNot(a.actions(_).physical).foreach(reachAction(_, 0L))
          case _ => ()
        }
      }
      a.crossEdges.foreach((_, _, e) =>
        if e.physical then reachP(e.dst, plus(0L, e.delay.getOrElse(Duration.Zero)))
      )
      val out = Array.fill[Option[Long]](a.enclaveCount)(None)
      while todo.nonEmpty do
        val (d, isR, i) = todo.dequeue()
        if isR && d == rDist(i) then
          val ri = a.reactions(i)
          ri.writePorts.foreach(reachP(_, d))
          ri.effectActions.foreach(x => if !a.actions(x).physical then reachAction(x, d))
        else if !isR && d == pDist(i) then
          a.portReaders(i).foreach(reachR(_, d))
          a.outEdges(i).foreach { e =>
            val leaves = e.link.isDefined || encOfPort(e.src) != encOfPort(e.dst)
            if leaves then
              if !e.physical then
                val k = encOfPort(e.src)
                out(k) = Some(out(k).fold(d)(math.min(_, d)))
            else reachP(e.dst, plus(d, e.delay.getOrElse(Duration.Zero)))
          }
      Vector.tabulate(out.length)(out(_))

  /** Mode-entry kinds. */
  private enum Entry derives CanEqual:
    case Reset, History, Initial

  private enum Key:
    case Startup
    case TimerK(id: Int)
    case ActionK(id: Int)
    case EdgeK(id: Int)
    case WatchdogK(id: Int)
    case ModeEntry(mode: Mode, entry: Entry)

    /** Supervision plan of a tag: children to stop, then children to start. */
    case Supervision

  private final case class Stashed(key: Key, value: Any, remaining: Long, microstep: Long)

  /** A physical event. It names the action, not its id: ids change when a mutation reassembles. */
  private final case class Phys(action: Action[?], value: Any, time: Long)

  /** A watchdog expiry event: its generation (fast mode) and the error of a real-time handler of a
    * supervised reactor.
    */
  private final case class WdFire(gen: Long, error: Option[String])

  /** Supervised children to stop, then to start, at one tag. Reactors, not ids: a mutation may
    * reassemble before the plan applies.
    */
  private final case class Plan(stop: Vector[Reactor], start: Vector[Reactor]):
    def ++(o: Plan): Plan = Plan((stop ++ o.stop).distinct, (start ++ o.start).distinct)

  /** A side effect outside the tag, run by the driver when the body returns ([[Buffer.after]]).
    * Data, not a closure: so the reaction context only reads the scheduler.
    */
  private[reactors] enum After:
    case Physical[T](a: Action[T], v: T, extra: Duration, at: Long)
    case StartWatchdog(i: Int, extra: Duration)
    case StopWatchdog(w: Watchdog)

  /** A watchdog handler's effect, run by its caller after the handler returned. Data, not a
    * closure: so the handler context does not hide the scheduler.
    */
  private[reactors] enum HandlerOp:
    case Physical[T](h: PhysicalHandle[T], v: T, extra: Duration)
    case Logical(aid: Int, v: Any, extra: Duration)
    case Stop(at: Tag)

  /** Outputs of one reaction, committed after its level. */
  // Not `caps.Mutable` (3.10.1): the reaction context, a shared capability, cannot hold a
  // `Mutable` buffer, and `commit`'s lambdas over read-only `Mutable` elements fail. So its fields
  // are untracked; one reaction run owns it (its `Ctx`, then the driver's commit).
  final class Buffer private[reactors] ():
    private[reactors] val ports = mutable.LinkedHashMap.empty[Int, Any]
    private[reactors] val schedules: mutable.ArrayBuffer[(Int, Any, Duration)] =
      mutable.ArrayBuffer.empty
    @caps.unsafe.untrackedCaptures private[reactors] var mode: Option[ModeTransition] = None
    @caps.unsafe.untrackedCaptures private[reactors] var stop = false

    /** A tardy input without a handler: the ports it writes pass the violation down (reactor-c
      * `schedule_output_reactions`), with this intended tag.
      */
    @caps.unsafe.untrackedCaptures private[reactors] var tardyDown: Option[Tag] = None

    /** Structural changes of a mutation. */
    @caps.unsafe.untrackedCaptures private[reactors] var changes: Vector[Change] = Vector.empty

    /** Fast mode only: `Some(extra)` starts a watchdog, `None` stops it. */
    private[reactors] val watchdogs: mutable.ArrayBuffer[(Int, Option[Duration])] =
      mutable.ArrayBuffer.empty

    /** State writes, applied when the body returns. */
    private[reactors] val states = mutable.LinkedHashMap.empty[Int, Any]

    /** Side effects outside the tag (physical schedules, real-time watchdogs), run when the body
      * returns.
      */
    private[reactors] val after: mutable.ArrayBuffer[After] = mutable.ArrayBuffer.empty

    /** Set if the reaction failed under a supervisor; then it has no other effects. */
    @caps.unsafe.untrackedCaptures private[reactors] var fault: Option[Fault] = None

    /** [[BodyTime.Virtual]]: ns the body slept; the driver waits this long after the body. */
    @caps.unsafe.untrackedCaptures private[reactors] var slept: Long = 0L

  private object Buffer:
    def failed(f: Fault): Buffer =
      val b = Buffer()
      b.fault = Some(f)
      b

  /** Mutable state of one enclave. Only its driver loop changes it, except port buffers. */
  final class Scheduler private[reactors] (
      asm0: Assembly,
      private val cfg: RunConfig,
      private val platform: Platform,
      me: Int,
      // The lock-guarded coordinator is shared by the schedulers of all enclaves: a `Mutable`
      // scheduler cannot hold a shared object, and a tracked field would keep `Ctx` (a shared
      // capability) from reading the scheduler.
      @caps.unsafe.untrackedCaptures private val coord: Coordinator^
  ) extends caps.Mutable:
    /** The current program; a mutation replaces it (see [[remap]]). */
    private var asm = asm0

    /** Read-only view for the reaction and handler contexts ([[Scheduler.Ctx]]): they are shared
      * capabilities, which cannot capture a `Mutable` scheduler, and they read it while the driver
      * waits for the body. `Scheduler^{}` still rejects update methods and array writes.
      */
    private val view: Scheduler^{} = this.unsafeAssumePure
    private def mine(r: Reactor): Boolean = asm.enclaveOf(r) == me

    /** Enclave id of this scheduler. */
    def enclave: Int = me

    /** Messages from other enclaves. */
    private[reactors] val remote = ConcurrentLinkedQueue[Remote]()
    private var startTime0 = 0L
    def startTime: Long = startTime0
    private def startTag = Tag(startTime, 0)
    // A federate always keeps alive (lfc `FedGenerator` overrides `keepalive` to true): it ends at
    // the timeout, a stop consensus or a lost RTI, never because its queue is empty.
    private val keepalive = cfg.keepalive || coord.link.isDefined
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

    /** Tag of the event scheduled before `lastTag` (P); `update` falls back to it. */
    private var priorTag = Array.fill[Option[Tag]](asm.actions.size)(None)
    private var stateVal: Array[Any]^ = asm.states.map(_.init()).toArray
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

    // Links (federation). Incoming: resolved at the current tag once known or assumed absent.
    private val federated = coord.link.isDefined
    private def linksInOf(a: Assembly): Vector[ChannelEdge] =
      a.links.filter(e => !e.physical && a.enclaveOf(a.ports(e.dst).owner) == me)
    private def linksOutOf(a: Assembly): Vector[ChannelEdge] =
      a.links.filter(e => a.enclaveOf(a.ports(e.src).owner) == me)
    private var linksIn: Vector[ChannelEdge] = linksInOf(asm)
    private var linksOut: Vector[ChannelEdge] = linksOutOf(asm)
    private val resolvedAt = mutable.Map.empty[Int, Tag]
    private val linkSent = mutable.Set.empty[Int]
    private val maxwait = coord.link.flatMap(_.spec.maxwait).getOrElse(Duration.Forever)
    private val centralized =
      coord.link.exists(_.federation.coordination == Coordination.Centralized)

    /** Tardy message (intended tag) and the ports it set, by epoch. */
    private var intended = Array.fill[Option[(Long, Tag)]](asm.ports.size)(None)
    private var tardyNow: Option[Tag] = None

    // Watchdogs. A start or stop bumps the generation; an expiry of an older generation is void.
    // Keyed by the watchdog, not its id: handler threads outlive a reassembly.
    private val wdGen = java.util.concurrent.ConcurrentHashMap[Watchdog, AtomicLong]()
    private def gen(w: Watchdog): AtomicLong = wdGen.computeIfAbsent(w, _ => AtomicLong())
    private var wdEpoch = Array.fill(asm.watchdogs.size)(-1L)
    private val wdInbox = ConcurrentLinkedQueue[(Watchdog, Long, Option[String])]()

    /** Real time: armed watchdogs (generation, expiration). The handler thread or, if it lags, the
      * loop claims an expiry with a generation CAS (see [[begin]]).
      */
    private val armed = java.util.concurrent.ConcurrentHashMap[Watchdog, (Long, Long)]()
    private val asyncError = AtomicReference[Option[Throwable]](None)

    /** Locks of reactors with watchdogs: handlers and reactions of the owner exclude each other. */
    private val locks = java.util.concurrent.ConcurrentHashMap[Reactor, AnyRef]()

    /** Deadlines changed at run time (LF `lf_update_deadline`); they replace the declared ones. */
    private val updatedDeadlines = java.util.concurrent.ConcurrentHashMap[Reaction, Duration]()

    private def deadlineOf(r: Reaction): Option[Duration] =
      Option(updatedDeadlines.get(r)).orElse(r.deadline.map(_.delay))
    private def addLocks(a: Assembly): Unit =
      a.watchdogs.foreach(w => locks.computeIfAbsent(w.owner, _ => new Object))
    addLocks(asm)

    /** Real-time watchdog handlers read the program (read lock); a reassembly replaces it (write
      * lock, between levels, so no reaction runs).
      */
    private val structure = java.util.concurrent.locks.ReentrantReadWriteLock()

    /** Structural changes of the whole program (all enclaves and, in one JVM, all federates). */
    private def log: StructureLog = asm.main.structureLog
    private val logId = log.register(asm.structureVersion)

    /** Faults without a supervisor in a federate: they stop the federation. */
    private val unhandled = Vector.newBuilder[String]
    private val trace = Vector.newBuilder[TraceEntry]

    // Supervision.
    private def ownerIds(a: Assembly): Array[Int]^ =
      a.reactions.map(ri => a.reactorId(ri.reaction.owner)).toArray
    private var ownerId: Array[Int]^ = ownerIds(asm)

    /** Reactors stopped by a supervisor: their reactions never trigger. */
    private val stopped = mutable.BitSet()

    /** Logical times of the restarts of each supervisor, newest first. */
    private var restarts = Array.fill(asm.supervisors.size)(List.empty[Long])

    private def supervised(r: Reactor): Boolean = asm.cover(asm.reactorId(r)).isDefined

    /** A failure of `r` is a fault: under a supervisor, or in a federate (without one, it stops the
      * federation, see [[raise]]).
      */
    private def faultable(r: Reactor): Boolean = federated || supervised(r)

    /** A reaction that declares `throws` needs a handler for its faults: a supervisor or a
      * federate.
      */
    private def checkThrows(a: Assembly): Unit =
      if !federated then
        a.reactions.foreach { ri =>
          val r = ri.reaction
          if r.declaresThrows && a.enclaveOf(r.owner) == me && a.cover(a.reactorId(r.owner)).isEmpty
          then
            throw ReactorError(
              s"reaction ${r.fqn} declares throws, but reactor ${r.owner.fqn} has no supervisor"
            )
        }
    checkThrows(asm)

    private def stopTag: Option[Tag] = coord.stopTag
    private var timeoutTag: Option[Tag] = None
    private def levelEnds(a: Assembly): Array[Int]^ =
      val ends = Array.fill(a.levels)(0)
      a.reactions.foreach(ri => ends(ri.level) = ri.rid + 1)
      ends
    private var levelEnd: Array[Int]^ = levelEnds(asm)

    // Initial modes.
    asm.modes.filter(_.initial).foreach(m => activeMode(m.owner) = m)
    markEverActive()

    /** reactor-c `_lf_initialize_start_tag`: the start tag, startup and the first timer events. */
    private[reactors] update def start(t0: Long): Unit =
      startTime0 = t0
      current = startTag
      timeoutTag = cfg.timeout.map(d => Tag(startTime + d.toNanos, 0))
      insert(startTag, Key.Startup, ())
      asm.timers.indices.foreach { i =>
        val t = Tag(startTime + asm.timers(i).offset.toNanos, 0)
        // reactor-c `_lf_initialize_timer`: no first event after the stop tag.
        if active(asm.timerChains(i)) && mine(asm.timers(i).owner) && !afterStop(t) then
          insert(t, Key.TimerK(i), ())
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
      case Key.Supervision     => Nil

    // Scheduling

    /** LF `lf_schedule_trigger` rules. `physicalNow` is set for physical actions. */
    private[Scheduler] update def scheduleAction(aid: Int, value: Any, extra: Duration, physicalNow: Option[Long]) =
      val a = asm.actions(aid)
      val delay = extra.max(Duration.Zero) + a.minDelay
      val key = Key.ActionK(aid)
      var t = physicalNow match
        case Some(now) => Tag(math.max(now + delay.toNanos, startTime), 0)
        case None      => current.delay(delay)
      var drop = false
      a.minSpacing.foreach { ms =>
        def tooClose(l: Tag) =
          val earliest = l.time + ms.toNanos
          earliest > t.time || (earliest == t.time && ms.isZero)
        // Thesis Algorithm 2 line 26: max(L + (s, 0), L + (0, 1)).
        def deferred(l: Tag) = Ordering[Tag].max(Tag(l.time + ms.toNanos, 0), l.nextMicrostep)
        lastTag(aid).filter(tooClose).foreach { last =>
          a.policy match
            case Policy.Drop    => drop = true
            case Policy.Replace =>
              if has(last, key) then
                insert(last, key, value)
                drop = true
              else t = deferred(last)
            case Policy.Update =>
              // Remove a queued L, then defer against P (reactor-c keeps the proposed tag).
              if has(last, key) then
                remove(last, key)
                lastTag(aid) = priorTag(aid)
                priorTag(aid).filter(tooClose).foreach(p => t = deferred(p))
              else t = deferred(last)
            case Policy.Defer => t = deferred(last)
        }
      }
      if !drop then
        if Ordering[Tag].lteq(t, current) then t = current.nextMicrostep
        t = pileUp(t, key)
        if !afterStop(t) then
          priorTag(aid) = lastTag(aid)
          lastTag(aid) = Some(t)
          insert(t, key, value)

    /** Schedules a physical action at physical time `now` and wakes the loop. Any thread. */
    def enqueuePhysical[T](a: Action[T], v: T, extra: Duration, now: Long): Unit =
      if !a.physical then throw ReactorError(s"$a is not a physical action")
      coord.stampPhysical(me, now + extra.max(Duration.Zero).toNanos)(t => inbox.add(Phys(a, v, t)))
      wakeUnsafe()

    /** As `enqueuePhysical`, at the physical time of a later moment on another thread. */
    private def schedulePhysical[T](a: Action[T], v: T, extra: Duration): Unit =
      if !a.physical then throw ReactorError(s"$a is not a physical action")
      platform.submit(now => enqueuePhysical(a, v, extra, now))

    // Wake signal: a flag plus the callback of a waiting driver. Any thread may wake the loop
    // directly (in cats-effect, going through a `Dispatcher` raced with its release).
    private val woken = AtomicBoolean(false)
    private val waiter = AtomicReference[Wake](null)

    // Not update methods: other threads call them, so they cannot change driver state.
    def wakeUnsafe(): Unit =
      woken.set(true)
      Option(waiter.getAndSet(null)).foreach(_())

    /** Clears the wake flag. A driver calls it at the start of each loop turn. */
    def resetSignal(): Unit = woken.set(false)

    /** Calls `cb` once after a wake since the last `resetSignal` (at once if one happened). */
    def onWake(cb: Wake): Unit =
      waiter.set(cb)
      if woken.get then Option(waiter.getAndSet(null)).foreach(_())

    /** Unregisters `cb` if it has not been called. */
    def cancelWake(cb: Wake): Unit =
      val _ = waiter.compareAndSet(cb, null)

    private[Scheduler] update def drainRemote(now: Long, midTag: Boolean): Unit =
      var m = remote.poll()
      while m != null do
        // Edge ids change when a mutation reassembles; the channels stay.
        asm.edgeBetween(m.src, m.dst).foreach(deliverRemote(_, m, now, midTag))
        m = remote.poll()

    private[Scheduler] update def deliverRemote(e: ChannelEdge, m: Remote, now: Long, midTag: Boolean): Unit =
      val key = Key.EdgeK(e.id)
      // A logical message is never late unless physical events raced with coordination.
      val t0 = m.tag.getOrElse(Tag(now + e.delay.getOrElse(Duration.Zero).toNanos, 0))
      val logicalLink = e.link.isDefined && !e.physical
      val open = midTag && t0 == current && logicalLink && !resolvedAt.get(e.id).contains(current)
      if open then
        // On time inside a started tag: its readers have not run yet (`ready` waits for them).
        resolvedAt(e.id) = current
        setPort(e.dst, m.value, now)
      else
        val late = Ordering[Tag].lt(t0, current) || (begun && t0 == current)
        val t = pileUp(if late then current.nextMicrostep else t0, key)
        // A tardy link message keeps its intended tag (LF `intended_tag`).
        val v = if late && logicalLink then Tardy(t0, m.value) else m.value
        if !afterStop(t) then
          insert(t, key, v)
          if late && m.tag.isDefined then tardy(e.dst, t0, t)

    private[Scheduler] update def drainInbox(now: Long): Unit =
      drainRemote(now, midTag = false)
      val (ps, ws) = coord.underLock {
        val b = mutable.ArrayBuffer.empty[Phys]
        var p = inbox.poll()
        while p != null do
          drained.set(math.min(drained.get, p.time))
          b += p
          p = inbox.poll()
        val c = mutable.ArrayBuffer.empty[(Watchdog, Long, Option[String])]
        var w = wdInbox.poll()
        while w != null do
          drained.set(math.min(drained.get, w._2))
          c += w
          w = wdInbox.poll()
        (b, c)
      }
      // Expiries first: a handler's logical action is at or after its expiry tag.
      ws.foreach(w => asm.findWatchdog(w._1).foreach(insertWatchdog(_, w._2, WdFire(-1L, w._3))))
      // The action is gone if a mutation deleted its reactor.
      ps.foreach(p =>
        asm.findAction(p.action).foreach(scheduleAction(_, p.value, Duration.Zero, Some(p.time)))
      )

    // Watchdogs

    /** Expiry event at `(expiration, 0)`, or the next microstep if that tag has passed. */
    private def insertWatchdog(i: Int, expiration: Long, fire: WdFire): Unit =
      val key = Key.WatchdogK(i)
      val t0 = Tag(expiration, 0)
      val t = pileUp(if Ordering[Tag].lteq(t0, current) then current.nextMicrostep else t0, key)
      if !afterStop(t) then insert(t, key, fire)

    private def dequeueWatchdog(i: Int): Unit =
      val key = Key.WatchdogK(i)
      queue.collectFirst { case (t, m) if m.contains(key) => t }.foreach(remove(_, key))

    private def expiration(i: Int, extra: Duration): Long =
      current.time + asm.watchdogs(i).timeout.toNanos + extra.max(Duration.Zero).toNanos

    /** Fast mode: expiry is a logical event; a restart or stop replaces it. */
    private def startWatchdogLogical(i: Int, extra: Duration): Unit =
      val g = gen(asm.watchdogs(i)).incrementAndGet()
      dequeueWatchdog(i)
      insertWatchdog(i, expiration(i, extra), WdFire(g, None))

    private def stopWatchdogLogical(i: Int): Unit =
      val _ = gen(asm.watchdogs(i)).incrementAndGet()
      dequeueWatchdog(i)

    /** Real-time mode: the watchdog timer waits for physical time to pass the expiration. */
    private[Scheduler] update def startWatchdogPhysical(i: Int, extra: Duration): Unit =
      val w = asm.watchdogs(i)
      val exp = expiration(i, extra)
      val g = gen(w).incrementAndGet()
      armed.put(w, (g, exp))
      platform.submit { now =>
        val d = exp - now
        if d <= 0 then platform.submitBlocking(fireWatchdog(w, g, exp))
        else
          // The handler thread changes this scheduler (under the owner's lock).
          val fire: Runnable^{this, caps.any.only[caps.SharedCapability]} = () => platform.submitBlocking(fireWatchdog(w, g, exp))
          val _ = Engine.watchdogTimer.schedule(
            fire,
            d,
            TimeUnit.NANOSECONDS
          )
      }

    /** Handler thread. Effects that may wake a driver run after all locks are released: a wake can
      * drive the loop inline, and the loop may need the write lock.
      */
    private[Scheduler] update def fireWatchdog(w: Watchdog, g: Long, exp: Long)(now: Long): Unit =
      var later: Vector[HandlerOp] = Vector.empty
      val woke =
        try
          structure.readLock().lock()
          try
            locks.computeIfAbsent(w.owner, _ => new Object).synchronized {
              // Gone (a mutation deleted the reactor), stopped, restarted, or the loop claimed it.
              // Under the owner's lock only this thread or the loop (also under it) claims.
              if gen(w).get != g then false
              else
                asm.findWatchdog(w) match
                  case None    => false
                  case Some(i) =>
                    val (err, ops, queued) = handlerError(i, Tag(exp, 0), now)
                    later = ops
                    // The claim and the queued expiry (with the handler's logical actions) are
                    // atomic for the coordinator: the physical floor stays at or below them.
                    coord.underLock {
                      gen(w).compareAndSet(g, g + 1) && {
                        wdInbox.add((w, exp, err))
                        queued.foreach(inbox.add)
                        true
                      }
                    }
            }
          finally structure.readLock().unlock()
        catch
          case NonFatal(e) =>
            asyncError.compareAndSet(None, Some(e))
            true
      try later.foreach(runOp)
      catch case NonFatal(e) => asyncError.compareAndSet(None, Some(e))
      if woke then wakeUnsafe()

    /** Real time: claims the expiries at or before `t` that no handler thread has fired yet. The
      * loop reached `t`, so physical time passed them; a lagging handler thread must not decide
      * whether (or at which tag) they happen. True if one was claimed: the loop must not begin `t`.
      */
    private[Scheduler] update def claimExpired(t: Tag, now: Long): Boolean =
      var claimed = false
      armed.forEach { (w, ge) =>
        val (g, exp) = ge
        if Ordering[Tag].lteq(Tag(exp, 0), t) then
          // Under the owner's lock, as the handler thread: if it won, its expiry is queued.
          val fired = locks.computeIfAbsent(w.owner, _ => new Object).synchronized {
            if gen(w).get != g then
              val _ = armed.remove(w, ge)
              None
            else
              // A match, not `flatMap`: the handler's effects (a fresh closure) leave the lambda.
              asm.findWatchdog(w) match
                case None    => None
                case Some(i) =>
                  val (err, ops, queued) = handlerError(i, Tag(exp, 0), now)
                  // As in `fireWatchdog`: the floor stays at or below the claimed expiry.
                  coord.underLock {
                    val _ = armed.remove(w, ge)
                    Option.when(gen(w).compareAndSet(g, g + 1)) {
                      drained.set(math.min(drained.get, exp))
                      queued.foreach(inbox.add)
                      (i, err, ops)
                    }
                  }
          }
          fired.foreach { (i, err, ops) =>
            ops.foreach(runOp)
            insertWatchdog(i, exp, WdFire(-1L, err))
            claimed = true
          }
      }
      claimed

    /** Runs the handler of watchdog `i` and applies its state writes. Returns a supervised
      * reactor's failure (as the error's `toString`; an unsupervised one is thrown) and the
      * handler's other effects, to run by the caller.
      */
    private[Scheduler] update def handlerError(
        i: Int,
        t: Tag,
        physNow: Long
    ): (Option[String], Vector[HandlerOp], Vector[Phys]) =
      val w = asm.watchdogs(i)
      try
        w.handler match
          case Body.Imperative(f, _) =>
            val ctx = Scheduler.HandlerCtx(view, w, t, physNow)
            LiveContext.using(ctx, None)(f)
            // The state writes apply after the handler returned.
            ctx.states.foreach((i, v) => stateVal(i) = v)
            (None, ctx.effects, ctx.queued.toVector)
          case Body.Pure(_, _) | Body.Mutate(_, _) =>
            throw ReactorError(s"watchdog $w: pure handlers are not supported")
          case Body.Empty => (None, Vector.empty, Vector.empty)
      catch
        case NonFatal(e) if faultable(w.owner) => (Some(e.toString), Vector.empty, Vector.empty)
        case e: ReactorError                   => throw e
        case e: Exception                      =>
          throw ReactorError(s"watchdog $w handler failed at ${t.relativeTo(startTime)}: $e")


    // Ports

    private def trigger(rid: Int): Unit =
      val ri = asm.reactions(rid)
      if active(ri.chain) && !stopped(ownerId(rid)) then
        // Mutation priorities rule this out; the check guards the engine's own invariants.
        if ran.get(rid) then
          throw ReactorError(
            s"${ri.reaction} would run twice at ${current.relativeTo(startTime)} after a mutation"
          )
        triggered.set(rid)

    private[Scheduler] update def setPort(pid: Int, v: Any, physNow: Long): Unit =
      portVal(pid) = v
      portEpoch(pid) = epoch
      intended(pid) = tardyNow.map(epoch -> _)
      asm.portReaders(pid).foreach(trigger)
      asm.outEdges(pid).foreach { e =>
        if active(e.chain) then
          if e.link.isDefined then () // sent by `flushLinks`
          else if !mine(asm.ports(e.dst).owner) then remoteOut += e.id
          else if !e.isDelayed then setPort(e.dst, v, physNow)
          else delayedOut(e.id) = physNow
      }

    /** Delayed connections carry the final value of the source port at the end of the tag. */
    private val delayedOut = mutable.LinkedHashMap.empty[Int, Long]

    /** Connections to other enclaves carry the final value of the source port at the tag. */
    private val remoteOut = mutable.LinkedHashSet.empty[Int]

    private[Scheduler] update def flushRemote(): Unit =
      remoteOut.foreach { id =>
        val e = asm.edges(id)
        val tag = Option.unless(e.physical)(e.delay.fold(current)(current.delay))
        val (s, d) = (asm.ports(e.src), asm.ports(e.dst))
        coord.send(asm.enclaveOf(d.owner), Remote(s, d, portVal(e.src), tag))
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


    /** A physical action's handle: any thread may schedule with it. */
    private def handleOf[T](a: Action[T]): PhysicalHandle[T] =
      val h: PhysicalHandle[T]^{this.rd, caps.any.only[caps.SharedCapability]} =
        new PhysicalHandle[T]:
          def schedule(v: T, extra: Duration): Unit = schedulePhysical(a, v, extra)
          // Set in `start`, before startup, so before any source thread starts.
          def startTime: Long = Scheduler.this.startTime
      // `physicalHandle` (Context.scala) returns a pure handle; this one reads the scheduler and
      // wakes its driver, both thread-safe.
      h.unsafeAssumePure

    /** The body gets a [[LiveContext]]: it fails if used after the body returned. */
    private def runBody(b: Body, ctx: Scheduler.Ctx): Unit =
      // `LiveContext` and `Body.Pure` (Context.scala, Model.scala) take a pure `View`; the
      // engine's view is the reaction context, a capability that reads the scheduler.
      val view: View = ctx.unsafeAssumePure
      b match
        // Capture checking proved that a capability-DSL body cannot keep its context.
        case Body.Imperative(f, _) if ctx.isStatic => f(ctx)
        case Body.Imperative(f, _)                 => LiveContext.using(ctx, Some(view))(f)
        case Body.Pure(f, _)       =>
          ctx.applyEffects(LiveContext.using(ctx, Some(view))(l => f(l.unsafeAssumePure)))
        case Body.Empty        => ()
        case Body.Mutate(f, _) => LiveContext.using(ctx, Some(view))(f)

    /** Runs reaction `rid` at physical time `now`. Reactions of one batch may run in parallel. A
      * supervised reaction that throws (or misses a `deadlineFault`) returns a failed buffer: no
      * effects, only the fault.
      */
    update def runOne(rid: Int, now: Long): (Int, Buffer) =
      val ri = asm.reactions(rid)
      val r = ri.reaction
      // reactor-c: a deadline of 0 is always violated (test DeadlineZero.lf).
      val late = deadlineOf(r).exists(d => d.isZero || now - current.time > d.toNanos)
      if late && r.deadlineIsFault then
        rid -> Buffer.failed(Fault.DeadlineMissed(r.owner.fqn, r.fqn))
      else
        val buf = Buffer()
        val ctx = Scheduler.Ctx(view, ri, buf, now)
        val tardyIn =
          (ri.readPorts -- ri.writePorts).flatMap(p => intended(p).filter(_._1 == epoch))
        val body0 = r.deadline match
          case Some(Deadline(_, Some(h))) if late => h
          case _                                  => r.body
        val body = (tardyIn.headOption, r.tardyHandler) match
          case (Some(_), Some(h))   => h
          case (Some((_, t)), None) =>
            System.err.println(
              s"reactors: tardy message for $r at ${current.relativeTo(startTime)} " +
                s"(intended ${t.relativeTo(startTime)}); add a `tardy` handler"
            )
            buf.tardyDown = Some(t)
            body0
          case _ => body0
        var mismatch: Option[String] = None
        def run(): Unit =
          runBody(body, ctx)
          // Feature 034: a second run into a fresh buffer, before the first one commits.
          if cfg.verifyDeterminism && Replay.replayable(r, body eq r.body) then
            val again = Buffer()
            runBody(body, Scheduler.Ctx(view, ri, again, now))
            mismatch = Replay.diff(outcome(buf), outcome(again))
          if mismatch.isEmpty then
            buf.states.foreach((i, v) => stateVal(i) = v)
            buf.after.foreach(runAfter)
        try
          Option(locks.get(r.owner)) match
            case Some(l) => l.synchronized(run())
            case None    => run()
          mismatch.foreach(d =>
            throw ReactorError(
              s"reaction $r is not deterministic at ${current.relativeTo(startTime)}: " +
                s"a second run on the same inputs differs: $d"
            )
          )
          rid -> buf
        catch
          case e: ReactorError if mismatch.isDefined => throw e
          case NonFatal(e) if faultable(r.owner)     =>
            rid -> Buffer.failed(Fault.Crashed(r.owner.fqn, r.fqn, e.toString))
          case e: ReactorError => throw e
          case e: Exception    =>
            throw ReactorError(s"reaction $r failed at ${current.relativeTo(startTime)}: $e")

    /** Runs a watchdog handler's effect (see [[HandlerOp]]). */
    private[Scheduler] update def runOp(e: HandlerOp): Unit = e match
      // Through the handle: calling `schedulePhysical` here would charge its closure's
      // capabilities to this method (3.10.1).
      case p: HandlerOp.Physical[t]     => p.h.schedule(p.v, p.extra)
      case HandlerOp.Logical(aid, v, d) => scheduleAction(aid, v, d, None)
      case HandlerOp.Stop(at)           => coord.requestStop(at)

    private[Scheduler] update def runAfter(e: After): Unit = e match
      case p: After.Physical[t]          => enqueuePhysical(p.a, p.v, p.extra, p.at)
      case After.StartWatchdog(i, extra) => startWatchdogPhysical(i, extra)
      case After.StopWatchdog(w)         => val _ = gen(w).incrementAndGet()

    /** What a body's run left in `b`, by element name, for [[Replay.diff]]. */
    private def outcome(b: Buffer): Replay.Outcome =
      Replay.Outcome(
        b.ports.toVector.map((p, v) => asm.ports(p).fqn -> v),
        b.schedules.toVector.map((a, v, d) => (asm.actions(a).fqn, v, d)),
        b.states.toVector.map((i, v) => asm.states(i).fqn -> v),
        b.mode.map(_.toString),
        b.stop,
        b.watchdogs.toVector.map((i, d) => asm.watchdogs(i).fqn -> d),
        b.after.size
      )

    /** Worker count for running a batch in parallel. */
    def workers: Int = cfg.workers

    /** The next triggered reactions in priority order, all of one level (without deadlines: the
      * whole lowest triggered level), removed from the triggered set; empty when no reaction is
      * triggered. They do not depend on each other. See [[Priority]].
      */
    def nextBatch(): Vector[Int] =
      val i = triggered.nextSetBit(0)
      if i < 0 then Vector.empty
      else
        val batch = Priority.batch(i)
        batch.foreach(triggered.clear)
        batch

    /** Deadline priority (reactor-c `lf_combine_deadline_and_level`, single-threaded scheduler and
      * GEDF_NP): triggered reactions run by (inferred deadline, level, reaction order); no deadline
      * counts as infinite. Inference gives an upstream reaction a deadline no longer than its
      * downstream ones, so the order keeps precedence. A batch is the run of that order with the
      * level of its head, so its reactions are independent. With mutations, priority orders only
      * the reactions of one level (no upstream semantics for both).
      */
    private object Priority extends caps.Mutable:
      private def keys(a: Assembly): Array[Long]^ =
        a.reactions.map(_.inferredDeadline.fold(Long.MaxValue)(_.toNanos)).toArray
      private var key = keys(asm)
      private var any = (0 until key.length).exists(key(_) != Long.MaxValue)
      private var crossLevel = any && !asm.hasMutations

      update def reset(a: Assembly): Unit =
        key = keys(a)
        any = (0 until key.length).exists(key(_) != Long.MaxValue)
        crossLevel = any && !a.hasMutations

      def order(rid: Int): (Long, Int) = (if any then key(rid) else 0L, rid)

      private def from(i: Int, end: Int): Vector[Int] =
        Iterator
          .iterate(i)(j => triggered.nextSetBit(j + 1))
          .takeWhile(j => j >= 0 && j < end)
          .toVector

      /** The next batch; `i` is the lowest triggered reaction. */
      def batch(i: Int): Vector[Int] =
        if !crossLevel then from(i, levelEnd(asm.reactions(i).level)).map(order).sorted.map(_._2)
        else
          val all = from(i, Int.MaxValue).map(order).sorted.map(_._2)
          val level = asm.reactions(all.head).level
          all.takeWhile(asm.reactions(_).level == level)

      /** The head of the next batch, -1 if none. */
      def head: Int =
        val i = triggered.nextSetBit(0)
        // Not `minBy(order)`: its function must be pure, `order` reads this object (cc).
        if i < 0 || !crossLevel then i
        else from(i, Int.MaxValue).reduceLeft((a, b) => if Ordering[(Long, Int)].lt(order(b), order(a)) then b else a)

    /** Applies the outputs of one batch, in batch order (deadline priority, then reaction order).
      * Mutations first change the structure (a rejected mutation of a supervised reactor fails like
      * a crash), then all effects commit with the ids of this level's program, then the new program
      * replaces it.
      */
    update def commit(bufs: Vector[(Int, Buffer)], physNow: Long): Unit =
      val sorted0 = bufs.map(b => (Priority.order(b._1), b)).sortBy(_._1).map(_._2)
      if asm.hasMutations then sorted0.foreach((rid, _) => ran.set(rid))
      val muts = sorted0.filter((_, b) => b.fault.isEmpty && b.changes.nonEmpty)
      val (sorted, applied) =
        if muts.isEmpty then (sorted0, None)
        else
          val (failed, ap) = restructure(muts)
          (sorted0.map((rid, b) => rid -> failed.getOrElse(rid, b)), Some(ap))
      sorted.foreach { (rid, buf) =>
        val ri = asm.reactions(rid)
        buf.fault match
          case Some(f) =>
            if cfg.trace then
              trace += TraceEntry(current.relativeTo(startTime), ri.reaction.fqn, Vector("!" -> f))
            raise(f, ri.reaction.owner)
          case None => commitOne(ri, buf, physNow)
      }
      applied.foreach(finishMutations(_, physNow))

    private[Scheduler] update def commitOne(ri: ReactionInfo, buf: Buffer, physNow: Long): Unit =
      if cfg.trace then
        trace += TraceEntry(
          current.relativeTo(startTime),
          ri.reaction.fqn,
          buf.ports.toVector.map((p, v) => asm.ports(p).fqn -> v)
        )
      tardyNow = buf.tardyDown
      buf.ports.foreach((p, v) => setPort(p, v, physNow))
      tardyNow = None
      buf.schedules.foreach((a, v, d) => scheduleAction(a, v, d, None))
      buf.mode.foreach(t => modeRequests(ri.reaction.owner) = t)
      if buf.stop then coord.requestStop(coord.stopRequestTag(current))
      buf.watchdogs.foreach {
        case (i, Some(extra)) => startWatchdogLogical(i, extra)
        case (i, None)        => stopWatchdogLogical(i)
      }

    // Mutations

    private def subtree(r: Reactor): Vector[Reactor] =
      r +: r.decls.flatMap {
        case Decl.ChildDecl(_, _, ms, _) => ms.flatMap(subtree)
        case _                           => Vector.empty
      }

    private final class Rejected(val why: String) extends Exception(why, null, false, false)

    private def reject(why: String): Nothing = throw Rejected(why)

    private def rejection(m: Reaction, why: String): String =
      s"mutation $m at ${current.relativeTo(startTime)}: $why"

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
          reject(s"$d is not among its effects")
      }

    /** Nearest enclave root (a federate is one) containing `r`, or the top-level reactor. */
    private def domain(r: Reactor): Reactor =
      if (r.isEnclave && r.parent.isDefined) || r.parent.isEmpty then r
      else domain(r.parent.get)

    /** Connections between enclaves are static: coordinators know them from the start. */
    private def checkDomains(what: String, pairs: Vector[(Port[?], Port[?])]): Unit =
      pairs.foreach { (s, d) =>
        val (a, b) = (domain(s.owner), domain(d.owner))
        if a ne b then
          if a.federateSpec.isDefined || b.federateSpec.isDefined then
            reject(
              s"$what $s -> $d crosses federates ($a, $b); federates connect only through " +
                "connections of the federation"
            )
          else reject(s"$what $s -> $d crosses enclaves ($a, $b); such connections are static")
      }

    /** Structural changes of a level, before its effects commit. */
    private final case class Applied(
        next: Assembly,
        created: Vector[Reactor],
        connected: Vector[Connection],
        deleted: Vector[Reactor]
    )

    /** Applies the changes of the mutations of one level, in reaction order, and reassembles after
      * each. A rejected mutation is rolled back: under a supervisor it becomes a `Crashed` fault
      * (by reaction id); else the run fails.
      */
    private def restructure(muts: Vector[(Int, Buffer)]): (Map[Int, Buffer], Applied) =
      log.synchronized {
        var cur = asm
        var others = log.since(asm.structureVersion)
        val touchedAll = mutable.LinkedHashSet.empty[Reactor]
        val created = Vector.newBuilder[Reactor]
        val connected = Vector.newBuilder[Connection]
        val deleted = Vector.newBuilder[Reactor]
        val failed = mutable.Map.empty[Int, Buffer]
        muts.foreach { (rid, buf) =>
          val m = asm.reactions(rid).reaction
          val owner = m.owner
          val decls0 = owner.snapshotDecls
          val sups = owner.decls.collect { case Decl.SupervisorDecl(s) => s -> s.dynamicChildren }
          val made = mutable.ArrayBuffer.empty[Reactor]
          try
            val (touched, conns, dels) = applyChanges(m, buf.changes, cur, made)
            if touched.nonEmpty || others.nonEmpty then
              cur = Assembly.reassemble(cur, touched ++ others)
              others = Set.empty
            touchedAll ++= touched
            created ++= made
            connected ++= conns
            deleted ++= dels
          catch
            case e @ (_: Rejected | _: AssemblyError) =>
              owner.restoreDecls(decls0)
              sups.foreach((s, cs) => s.setDynamicChildren(cs))
              made.foreach(_.detach())
              val why = e match
                case r: Rejected => rejection(m, r.why)
                case a: AssemblyError =>
                  s"mutation $m at ${current.relativeTo(startTime)} rejected: " +
                    a.errors.mkString("; ")
              if faultable(owner) then
                failed(rid) =
                  Buffer.failed(Fault.Crashed(owner.fqn, m.fqn, ReactorError(why).toString))
              else throw ReactorError(why)
        }
        if cur ne asm then cur.structureVersion = log.record(touchedAll.toSet)
        (failed.toMap, Applied(cur, created.result(), connected.result(), deleted.result()))
      }

    /** Applies the changes of mutation `m` to the declarations; checks them against `cur`. Returns
      * the reactors whose declarations changed, new connections and deleted children.
      */
    private def applyChanges(
        m: Reaction,
        changes: Vector[Change],
        cur: Assembly,
        made: mutable.ArrayBuffer[Reactor]
    ): (Set[Reactor], Vector[Connection], Vector[Reactor]) =
      val owner = m.owner
      val touched = mutable.LinkedHashSet.empty[Reactor]
      val connected = Vector.newBuilder[Connection]
      val deleted = Vector.newBuilder[Reactor]
      changes.foreach {
        case Change.Create(name, r) =>
          if r.isSealed || r.parent.isDefined || (r eq cur.main) then
            reject(s"$r already belongs to a program")
          if r.isEnclave then reject(s"$r cannot be an enclave")
          subtree(r)
            .find(_.isEnclave)
            .foreach(e => reject(s"$r contains enclave ${e.name}; enclaves are static"))
          val names = owner.decls.collect { case Decl.ChildDecl(n, _, _, _) => n }
          if names.contains(name) then reject(s"${owner.fqn} already has a child $name")
          owner.adoptDynamic(r, name, m.mode)
          made += r
          touched += owner
        case Change.Delete(r) =>
          val isChild = owner.decls.exists {
            case Decl.ChildDecl(_, _, Vector(c), false) => c eq r
            case _                                      => false
          }
          if !isChild then reject(s"$r is not a child of ${owner.fqn} outside a bank")
          val sub = subtree(r)
          sub.find(_.isEnclave).foreach(e => reject(s"$r contains enclave $e; enclaves are static"))
          val inside = sub.toSet
          cur.crossEdges
            .find((_, _, e) =>
              inside.contains(cur.ports(e.src).owner) || inside.contains(cur.ports(e.dst).owner)
            )
            .foreach((_, _, e) =>
              reject(
                s"$r has a connection to another enclave (${cur.ports(e.src)} -> " +
                  s"${cur.ports(e.dst)}); such connections are static"
              )
            )
          deleted += r
        case Change.Connect(from, to, after, physical, allow) =>
          val c =
            Connection(owner, m.mode, Vector(from), Vector(to), false, after, physical, None, allow)
          val pairs = Assembly.pairs(c)
          checkDeclared(m, pairs)
          checkDomains("connect", pairs)
          owner.addConnectionDynamic(c)
          touched += owner
          connected += c
        case Change.Disconnect(from, to) =>
          val wanted = Assembly.pairs(
            Connection(owner, m.mode, Vector(from), Vector(to), false, None, false)
          )
          checkDeclared(m, wanted)
          checkDomains("disconnect", wanted)
          val gone = owner.removeConnections { c =>
            val ps = Assembly.pairs(c)
            ps.nonEmpty && ps.forall(wanted.contains)
          }
          val missing = wanted.filterNot(w => gone.exists(Assembly.pairs(_).contains(w)))
          if missing.nonEmpty then reject(s"no connection ${missing.mkString(", ")} to remove")
          touched += owner
        case Change.Supervise(s, c) =>
          if s.owner ne owner then reject(s"supervisor $s does not belong to ${owner.fqn}")
          if !c.parent.exists(_ eq owner) then reject(s"$c is not a child of ${owner.fqn}")
          owner.decls.foreach {
            case Decl.SupervisorDecl(o) if o.supervised.exists(_ eq c) =>
              reject(s"$c already has a supervisor ($o)")
            case _ => ()
          }
          s.setDynamicChildren(s.dynamicChildren :+ c)
          touched += owner
      }
      (touched.toSet, connected.result(), deleted.result())

    /** After the effects of the level: the new program, startup of created reactors, values on new
      * connections, shutdown of deleted ones.
      */
    private[Scheduler] update def finishMutations(ap: Applied, physNow: Long): Unit =
      if ap.next ne asm then remap(ap.next)
      ap.created.foreach(r => start(subtree(r)))
      ap.connected.foreach(propagate(_, physNow))
      ap.deleted.foreach(r => dying ++= subtree(r))
      // Deleted reactors: shutdown reactions at this tag.
      asm.reactions.foreach { ri =>
        val r = ri.reaction.owner
        if dying.contains(r) && ri.triggerBuiltins.contains(BuiltinKind.Shutdown) &&
          active(ri.chain) && !builtins.contains(r -> BuiltinKind.Shutdown)
        then triggered.set(ri.rid)
      }
      dying.foreach(r => builtins += r -> BuiltinKind.Shutdown)

    /** A new connection carries a value its source already has at this tag (thesis Alg. 7). */
    private[Scheduler] update def propagate(c: Connection, physNow: Long): Unit =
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
    private[Scheduler] update def start(rs: Vector[Reactor]): Unit =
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
    private[Scheduler] update def removeDying(): Unit =
      val roots = dying.filter(r => r.parent.forall(p => !dying.contains(p))).toVector
      val touched = roots.flatMap(_.parent).toSet
      val gone = dying.toSet
      dying.foreach { r =>
        activeMode.remove(r)
        modeRequests.remove(r)
      }
      // Real time: a handler that fires before the reassembly does nothing.
      asm.watchdogs.foreach(w => if gone.contains(w.owner) then gen(w).incrementAndGet())
      dying.clear()
      rebuild(touched) {
        roots.foreach { r =>
          r.parent.foreach { p =>
            p.decls.foreach {
              case Decl.SupervisorDecl(s) if s.dynamicChildren.exists(_ eq r) =>
                s.setDynamicChildren(s.dynamicChildren.filterNot(_ eq r))
              case _ => ()
            }
            p.removeChild(r)
            val _ = p.removeConnections(c =>
              Assembly.pairs(c).exists((a, b) => gone.contains(a.owner) || gone.contains(b.owner))
            )
          }
        }
      }

    /** Changes declarations (`change`, which touches `touched`) under the structure log, then
      * reassembles with the changes of other schedulers and installs the new program.
      */
    private[Scheduler] update def rebuild(touched: Set[Reactor])(change: => Unit): Unit =
      val n = log.synchronized {
        change
        val all = touched ++ log.since(asm.structureVersion)
        if all.isEmpty then asm
        else
          val n =
            try Assembly.reassemble(asm, all)
            catch case e: AssemblyError => throw ReactorError(e.errors.mkString("; "))
          n.structureVersion = log.record(touched)
          n
      }
      if n ne asm then remap(n)

    /** Moves all state indexed by element ids from the current program to `n`. Events and values of
      * elements that no longer exist are dropped.
      */
    private[Scheduler] update def remap(n: Assembly): Unit =
      structure.writeLock().lock()
      try remapLocked(n)
      finally structure.writeLock().unlock()
      log.observe(logId, n.structureVersion)
      if Coordinator.physicalOwners(n).exists(mine) then coord.addPhysicalSource(me)

    private[Scheduler] update def remapLocked(n: Assembly): Unit =
      val o = asm
      def moved[A: scala.reflect.ClassTag, E](
          news: Vector[E],
          arr: Array[A],
          find: E => Option[Int],
          init: E => A
      ): Array[A]^ =
        Array.tabulate(news.size)(i => find(news(i)).fold(init(news(i)))(arr(_)))
      portVal = moved(n.ports, portVal, o.findPort, _ => null)
      portEpoch = moved(n.ports, portEpoch, o.findPort, _ => -1L)
      actVal = moved(n.actions, actVal, o.findAction, _ => null)
      actEpoch = moved(n.actions, actEpoch, o.findAction, _ => -1L)
      lastTag = moved(n.actions, lastTag, o.findAction, _ => None)
      priorTag = moved(n.actions, priorTag, o.findAction, _ => None)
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
        case Key.WatchdogK(i)    => n.findWatchdog(o.watchdogs(i)).map(Key.WatchdogK(_))
        case Key.ModeEntry(m, _) => Option.when(n.modes.contains(m))(k)
        case Key.Supervision     => Some(k)
      def rid(i: Int): Option[Int] =
        val r = o.reactors(i)
        Option.when(n.hasReactor(r))(n.reactorId(r))
      def value(k: Key, v: Any): Any = k match
        case Key.Supervision =>
          val p = v.asInstanceOf[Plan]
          Plan(p.stop.filter(n.hasReactor), p.start.filter(n.hasReactor))
        case _ => v
      val q = mutable.TreeMap.empty[Tag, mutable.LinkedHashMap[Key, Any]]
      queue.foreach { (t, evs) =>
        val m = mutable.LinkedHashMap.empty[Key, Any]
        evs.foreach((k, v) => key(k).foreach(m.update(_, value(k, v))))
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
      val ro = remoteOut.toVector.flatMap(edge)
      remoteOut.clear()
      remoteOut ++= ro
      val ra = resolvedAt.toVector.flatMap((i, t) => edge(i).map(_ -> t))
      resolvedAt.clear()
      resolvedAt ++= ra
      val ls = linkSent.toVector.flatMap(edge)
      linkSent.clear()
      linkSent ++= ls
      intended = moved(n.ports, intended, o.findPort, _ => None)
      wdEpoch = moved(n.watchdogs, wdEpoch, o.findWatchdog, _ => -1L)
      addLocks(n)
      activeMode.keys.toVector.foreach(r => if !n.hasReactor(r) then activeMode.remove(r))
      val st = stopped.toVector.flatMap(rid)
      stopped.clear()
      stopped ++= st
      val oldSup = o.supervisors.zipWithIndex.map((s, i) => s -> restarts(i)).toMap
      restarts = n.supervisors.map(s => oldSup.getOrElse(s, Nil)).toArray
      checkThrows(n)
      asm = n
      levelEnd = levelEnds(n)
      Priority.reset(n)
      ownerId = ownerIds(n)
      linksIn = linksInOf(n)
      linksOut = linksOutOf(n)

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
    update def beginTag(g: Tag, now: Long, last: Boolean): Unit =
      current = g
      begun = true
      epoch += 1
      builtins.clear()
      ran.clear()
      queue.get(g).flatMap(_.remove(Key.Supervision)).foreach { p =>
        val plan = p.asInstanceOf[Plan]
        plan.stop.filter(asm.hasReactor).foreach(stopTree)
        plan.start.foreach(startTree)
        if queue.get(g).exists(_.isEmpty) then queue.remove(g)
      }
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
            case Key.EdgeK(i) =>
              v match
                case Tardy(t0, x) =>
                  tardyNow = Some(t0)
                  setPort(asm.edges(i).dst, x, now)
                  tardyNow = None
                case x => setPort(asm.edges(i).dst, x, now)
            case Key.WatchdogK(i) =>
              // Fast mode: fire unless restarted or stopped; real time: the fiber fired.
              val ev = v.asInstanceOf[WdFire]
              val w = asm.watchdogs(i)
              val fire = !stopped(asm.reactorId(w.owner)) && (!cfg.fast || gen(w).get == ev.gen)
              if fire then
                val err =
                  if cfg.fast then
                    val (e, ops, _) = handlerError(i, g, now)
                    ops.foreach(runOp)
                    e
                  else ev.error
                err.foreach(e => raise(Fault.Crashed(w.owner.fqn, w.fqn, e), w.owner))
                wdEpoch(i) = epoch
                asm.watchdogReaders(i).foreach(trigger)
                asm.watchedBy.get(i).foreach { si =>
                  val child = asm
                    .supervisorChildren(si)
                    .find(c => asm.subtree(c).contains(asm.reactorId(w.owner)))
                  child.foreach(c => raiseTo(si, c, Fault.WatchdogExpired(w.owner.fqn, w.fqn)))
                }
            case Key.ModeEntry(m, entry) =>
              if entry == Entry.Reset then
                triggerBuiltin(BuiltinKind.Reset, ri => ri.chain.exists(_ eq m))
              triggerBuiltin(BuiltinKind.Startup, _ => true)
            case Key.Supervision => () // applied above
      }
      if last then triggerBuiltin(BuiltinKind.Shutdown, ri => ri.chain.forall(everActive.contains))

    private[Scheduler] update def triggerBuiltin(kind: BuiltinKind, extra: ReactionInfo ->{this.rd} Boolean): Unit =
      asm.reactions.foreach { ri =>
        val once = kind != BuiltinKind.Startup || !startupDone(ri.rid)
        // Shutdown runs in every mode that was ever active, active now or not (reactor-c).
        val live = kind == BuiltinKind.Shutdown || active(ri.chain)
        if ri.triggerBuiltins.contains(kind) && once && live && extra(ri) &&
          mine(ri.reaction.owner) && !stopped(ownerId(ri.rid))
        then
          if kind == BuiltinKind.Startup then startupDone(ri.rid) = true
          builtins += ri.reaction.owner -> kind
          triggered.set(ri.rid)
      }

    // Supervision

    /** Routes fault `f` of reactor `at` to its nearest supervisor; none means the run fails. */
    private[Scheduler] update def raise(f: Fault, at: Reactor): Unit =
      asm.cover(asm.reactorId(at)) match
        case Some((si, child)) => raiseTo(si, child, f)
        case None              =>
          val msg = s"unsupervised fault at ${current.relativeTo(startTime)}: $f"
          // A federate escalates to the federation: all federates stop (stop consensus). With
          // `FailFederate` it fails alone, as the program without federates (reactor-c: exit with
          // an error, `MSG_TYPE_FAILED`).
          if coord.link.forall(_.spec.onUnhandledFault == OnUnhandledFault.FailFederate) then
            throw ReactorError(msg)
          if cfg.trace then
            trace += TraceEntry(current.relativeTo(startTime), at.fqn, Vector("unhandled" -> f))
          unhandled += msg
          coord.requestStop(current.nextMicrostep)

    /** A message for port `pid` meant for `intended` arrives at `actual` (only with `@maxwait`): a
      * [[Fault.Tardy]] for each supervised reactor that the value reaches within this enclave
      * through undelayed connections, once per supervised child. Unsupervised: delivered late.
      */
    private[Scheduler] update def tardy(pid: Int, intended: Tag, actual: Tag): Unit =
      val reached = mutable.LinkedHashSet(pid)
      var frontier = Vector(pid)
      while frontier.nonEmpty do
        frontier = frontier.flatMap(asm.outEdges(_)).collect {
          case e if !e.isDelayed && mine(asm.ports(e.dst).owner) && reached.add(e.dst) => e.dst
        }
      val seen = mutable.Set.empty[(Int, Int)]
      reached.foreach { q =>
        val p = asm.ports(q)
        asm.cover(asm.reactorId(p.owner)).foreach { c =>
          if seen.add(c) then
            raiseTo(
              c._1,
              c._2,
              Fault.Tardy(
                p.owner.fqn,
                p.fqn,
                intended.relativeTo(startTime),
                actual.relativeTo(startTime)
              )
            )
        }
      }

    /** Supervisor `si` handles fault `f` of its child `child` (a reactor id) at the current tag:
      * the fault is delivered one microstep later, the directive is planned at defined tags.
      */
    private[Scheduler] update def raiseTo(si: Int, child: Int, f: Fault): Unit =
      val s = asm.supervisors(si)
      val st = s.strategy
      deliver(si, f)
      st.decide(f) match
        case Directive.Resume  => ()
        case Directive.Stop    => plan(current.nextMicrostep, Plan(affected(si, child), Vector()))
        case Directive.Restart =>
          val now = current.time
          val recent = restarts(si).filter(t => now - t < st.within.toNanos)
          if recent.size + 1 > st.maxRestarts then
            restarts(si) = recent
            val all = asm.supervisorChildren(si).map(asm.reactors)
            plan(current.nextMicrostep, Plan(all, Vector()))
            raise(Fault.TooManyRestarts(s.owner.fqn, s.fqn, st.maxRestarts, st.within, f), s.owner)
          else
            restarts(si) = now :: recent
            val ids = affected(si, child)
            plan(current.nextMicrostep, Plan(ids, Vector()))
            plan(current.delay(st.restartDelay), Plan(Vector(), ids))
        case Directive.Escalate  => raise(Fault.Escalated(s.owner.fqn, s.fqn, f), s.owner)
        case Directive.Switch(t) => modeRequests(s.owner) = t

    /** The children that a `Restart` or `Stop` of `child` affects, in the supervisor's order. */
    private def affected(si: Int, child: Int): Vector[Reactor] =
      val s = asm.supervisors(si)
      val ids = asm.supervisorChildren(si).map(asm.reactors)
      s.strategy.scope match
        case RestartScope.OneForOne  => Vector(asm.reactors(child))
        case RestartScope.OneForAll  => ids
        case RestartScope.RestForOne => ids.drop(ids.indexWhere(_ eq asm.reactors(child)))

    /** Adds `f` to the faults of supervisor `si` at the next microstep. */
    private[Scheduler] update def deliver(si: Int, f: Fault): Unit =
      val aid = asm.actionId(asm.supervisors(si).faults)
      val t = current.nextMicrostep
      if !afterStop(t) then
        val key = Key.ActionK(aid)
        val old =
          queue.get(t).flatMap(_.get(key)).fold(Vector.empty[Fault])(_.asInstanceOf[Vector[Fault]])
        insert(t, key, old :+ f)
        lastTag(aid) = Some(t)

    private def plan(t: Tag, p: Plan): Unit =
      if !afterStop(t) then
        val old = queue.get(t).flatMap(_.get(Key.Supervision)).map(_.asInstanceOf[Plan])
        insert(t, Key.Supervision, old.fold(p)(_ ++ p))

    /** True if event key `k` belongs to the reactors `ids` (an edge: both of its ends). */
    private def ownedBy(k: Key, ids: Set[Int]): Boolean =
      def in(r: Reactor) = ids.contains(asm.reactorId(r))
      k match
        case Key.TimerK(i)    => in(asm.timers(i).owner)
        case Key.ActionK(i)   => in(asm.actions(i).owner)
        case Key.WatchdogK(i) => in(asm.watchdogs(i).owner)
        case Key.EdgeK(i)     =>
          in(asm.ports(asm.edges(i).src).owner) && in(asm.ports(asm.edges(i).dst).owner)
        case Key.ModeEntry(m, _) => in(m.owner)
        case Key.Startup         => false
        case Key.Supervision     => false

    /** Drops the pending events, stashed events and armed watchdogs of reactors `ids`. */
    private def purge(ids: Set[Int]): Unit =
      for
        (t, evs) <- queue.toVector
        k <- evs.keys.toVector
        if ownedBy(k, ids)
      do remove(t, k)
      stash.keys.toVector.foreach(m => if ids.contains(asm.reactorId(m.owner)) then stash.remove(m))
      asm.watchdogs.foreach { w =>
        if ids.contains(asm.reactorId(w.owner)) then gen(w).incrementAndGet()
      }

    /** Stops the subtree of reactor `r`. */
    private def stopTree(r: Reactor): Unit =
      val ids = asm.subtree(asm.reactorId(r))
      stopped ++= ids
      purge(ids)

    /** Starts the subtree of reactor `id` again with fresh state, as at startup, at the current
      * tag: initial modes, initial state, timers from now, startup reactions.
      */
    private[Scheduler] update def startTree(r: Reactor): Unit =
      // As OTP restarts a child from its spec: the declared structure, without dynamic children.
      val changed = r.restoreDeclared().toSet
      if changed.nonEmpty then rebuild(changed)(())
      if asm.hasReactor(r) then startFresh(asm.subtree(asm.reactorId(r)))

    private[Scheduler] update def startFresh(ids: Set[Int]): Unit =
      def in(r: Reactor) = ids.contains(asm.reactorId(r))
      purge(ids)
      stopped --= ids
      asm.states.indices.foreach(i =>
        if in(asm.states(i).owner) then stateVal(i) = asm.states(i).init()
      )
      asm.modes.foreach { m =>
        if in(m.owner) then
          everActive -= m
          if m.initial then activeMode(m.owner) = m
      }
      markEverActive()
      asm.actions.indices.foreach(i =>
        if in(asm.actions(i).owner) then
          lastTag(i) = None
          priorTag(i) = None
      )
      asm.supervisors.indices.foreach(si =>
        if in(asm.supervisors(si).owner) then restarts(si) = Nil
      )
      asm.reactions.foreach(ri => if in(ri.reaction.owner) then startupDone(ri.rid) = false)
      asm.timers.indices.foreach { i =>
        val chain = asm.timerChains(i)
        if in(asm.timers(i).owner) && active(chain) then
          val t = Tag(current.time + asm.timers(i).offset.toNanos, 0)
          val t1 = if Ordering[Tag].lt(t, current) then current else t
          if !afterStop(t1) then insert(pileUp(t1, Key.TimerK(i)), Key.TimerK(i), ())
      }
      triggerBuiltin(BuiltinKind.Startup, ri => in(ri.reaction.owner))

    /** Ends tag `g`: delayed and remote outputs, mode transitions, coordinator. */
    update def endOfTag(g: Tag): Unit = endOfTag(g, wallNanos())

    update def endOfTag(g: Tag, now: Long): Unit =
      flushDelayed()
      flushRemote()
      flushLinks(Int.MaxValue)
      linkSent.clear()
      if dying.nonEmpty then removeDying()
      val requests = modeRequests.toVector.filter((r, _) => asm.hasReactor(r))
      modeRequests.clear()
      requests.foreach((r, tr) => transition(r, tr, g))
      coord.completed(me, g, now)

    // Links

    /** Sends link values (or absences) whose source port is final before level `upTo`. */
    private def flushLinks(upTo: Int): Unit =
      linksOut.foreach { e =>
        val fin = asm.linkFinalLevel.getOrElse(e.id, None).getOrElse(Int.MaxValue)
        if fin <= upTo && !linkSent.contains(e.id) && active(e.chain) then
          linkSent += e.id
          val present = portEpoch(e.src) == epoch
          val tag = Option.unless(e.physical)(e.shift(current))
          if present || !e.physical then
            coord.sendLink(e, tag, Option.when(present)(portVal(e.src)))
      }

    /** Physical time by which link `e` must be known at the current tag, else it is absent
      * (reactor-c STAA thread: t + maxwait + absent_after; LF's generator does not subtract the
      * link delay, `FedASTUtils.findMaxSTAA`). At a stop tag from a stop request (microstep > 0)
      * reactor-c waits 0.
      */
    private def linkDeadline(e: ChannelEdge): Long =
      val aa = e.link.fold(Duration.Zero)(_.absentAfter)
      if cfg.fast || centralized then Long.MaxValue
      else if current.microstep > 0 && stopTag.contains(current) then current.time
      else if aa == Duration.Forever then Long.MaxValue
      else coord.after(coord.after(current.time, maxwait), aa)

    /** The level from which link `e` must be resolved in a tag. Centralized: a link with no reader
      * still must be resolved before the tag ends (reactor-c: its network input reaction holds the
      * tag), else the federate completes a tag that a message is still on its way to, and the RTI
      * keeps that message in transit for good (LF `DisconnectedInput.lf` hung).
      */
    private def readLevel(e: ChannelEdge): Option[Int] =
      asm.linkReadLevel.get(e.id).orElse(Option.when(centralized)(Int.MaxValue))

    /** Inside tag `current`, before the next batch: true if every link read at or below that
      * batch's level is known at this tag or assumed absent. Sends link outputs that are final
      * (below the lowest triggered level: with deadline priority the batch can be higher). Else the
      * driver waits for a wake (a message or the deadline).
      */
    update def ready(now: Long): Boolean =
      !federated || {
        val next = triggered.nextSetBit(0)
        val level = if next < 0 then Int.MaxValue else asm.reactions(next).level
        val head = Priority.head
        val headLevel = if head < 0 then Int.MaxValue else asm.reactions(head).level
        // An unresolved link may still trigger writers from its read level on.
        val open = linksIn
          .filterNot(e => resolvedAt.get(e.id).contains(current))
          .flatMap(readLevel)
          .minOption
          .getOrElse(Int.MaxValue)
        flushLinks(math.min(level, open))
        // Read `known` before draining: a message counted in it is then in the queue.
        val knownNow = linksIn.map(e => e.id -> coord.knownBelow(e.id)).toMap
        drainRemote(now, midTag = true)
        var wait = Long.MaxValue
        linksIn.foreach { e =>
          if !resolvedAt
              .get(e.id)
              .contains(current) && readLevel(e).exists(_ <= headLevel)
          then
            val dl = linkDeadline(e)
            if Ordering[Tag].lt(current, knownNow(e.id)) || now >= dl then
              resolvedAt(e.id) = current
            else
              coord.pullLink(e.id, current.nextMicrostep)
              wait = math.min(wait, dl)
        }
        val more = triggered.nextSetBit(0)
        if more >= 0 && (next < 0 || more < next || Priority.head != head) then
          ready(now) // a message triggered lower or with a higher priority
        else if wait == Long.MaxValue && linksIn.forall(e =>
            resolvedAt
              .get(e.id)
              .contains(current) || !readLevel(e).exists(_ <= headLevel)
          )
        then true
        else
          if wait != Long.MaxValue then
            val wake: Runnable^{this.rd, caps.any.only[caps.SharedCapability]} = () =>
              wakeUnsafe()
            val _ = watchdogTimer.schedule(
              wake,
              math.max(0L, wait - now),
              TimeUnit.NANOSECONDS
            )
          false
      }

    /** Earliest physical time of a physical event not yet drained, or `now`. */
    // Least time of the physical events drained from the inbox since the coordinator last took
    // this enclave's next tag (Long.MaxValue: none). Guarded by the coordinator's lock: a floor
    // published in between must not pass them. Atomic: the coordinator sets it (`settle`).
    private val drained = AtomicLong(Long.MaxValue)

    /** The coordinator took this enclave's next tag, computed after the last drain, so at or below
      * every drained event (under its lock).
      */
    private[reactors] def settle(): Unit = drained.set(Long.MaxValue)

    private[reactors] def inboxFloor(now: Long): Long =
      var t = math.min(now, drained.get)
      inbox.forEach(p => t = math.min(t, p.time))
      // Real-time watchdogs: an expiry that is armed (its timer may lag) or fired but not drained
      // gets the tag (exp, 0); the floor must not pass it.
      wdInbox.forEach(w => t = math.min(t, w._2))
      armed.forEach((w, ge) => if gen(w).get == ge._1 then t = math.min(t, ge._2))
      t

    private def inRegion(chain: List[Mode], m: Mode): Boolean = chain.exists(_ eq m)

    private[Scheduler] update def transition(r: Reactor, tr: ModeTransition, g: Tag): Unit =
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
        // A reset transition runs `reaction(reset)` also on the first entry (reactor-c).
        val entry = if tr.history then Entry.Initial else Entry.Reset
        insert(entryTag, Key.ModeEntry(next, entry), ())
      markEverActive()

    // Main loop

    private def finalTag: Option[Tag] =
      (stopTag.toList ++ timeoutTag.toList).minOption

    /** Fast mode: no waiting for physical time. */
    def fast: Boolean = cfg.fast

    /** Reaction bodies take real time: a `sleep` blocks the calling thread. */
    def realBodies: Boolean = platform.bodyTime == BodyTime.Real

    /** Ends the run at `t` after its last tag was processed. */
    update def finishRun(t: Tag): RunResult =
      asm.watchdogs.foreach(gen(_).incrementAndGet())
      armed.clear()
      log.unregister(logId)
      coord.finished(me, wallNanos())
      RunResult(startTime, t.relativeTo(startTime), trace.result(), unhandled.result())

    /** Events already produced but not drained: watchdog expiries, enclave messages. */
    private def pending: Boolean = !wdInbox.isEmpty || !remote.isEmpty

    /** True if the coordinator lets this enclave process `t` (it publishes `t` as next tag). */
    update def canProcess(t: Tag, now: Long): Boolean = coord.canProcess(me, t, now)

    /** After the physical wait (at physical time `now`): true if `t` may start (no watchdog expiry,
      * message or stop came first).
      */
    update def begin(t: Tag, now: Long): Boolean =
      asyncError.get.foreach(e => throw e)
      val expiries = !cfg.fast && (claimExpired(t, now) || !wdInbox.isEmpty)
      !expiries && coord.begin(me, t)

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

    update def next(now: Long): Next =
      asyncError.get.foreach(e => throw e)
      drainInbox(now)
      (queue.headOption.map(_._1), finalTag) match
        case (Some(t), fin)
            if fin.forall(Ordering[Tag].lteq(t, _)) &&
              (!armedOnly || pending || !coord.noMoreInput(me, Some(t), now) || keepalive) =>
          Next.Step(t, last = fin.contains(t))
        case (Some(_), None) => Next.Finish(current.nextMicrostep)
        case (_, Some(fin))
            // A federate ends at the final tag (timeout or stop) even with nothing left to do, so
            // every federate runs shutdown where the program without federates does. With enclaves,
            // reactor-c (LF_ENCLAVES) starves only when the next tag is FOREVER, never with a final tag.
            // `noMoreInput` comes before `keepalive`: it also publishes the next tag (NET).
            if (queue.nonEmpty && !armedOnly) || pending || !coord.noMoreInput(
              me,
              Some(fin),
              now
            ) ||
              keepalive || asm.enclaveCount > 1 =>
          Next.Step(fin, last = true)
        case _ if pending || !coord.noMoreInput(me, None, now) || keepalive => Next.Await
        case _ => Next.Finish(current.nextMicrostep)

  object Scheduler:

    /** What a watchdog handler can do: state of its reactor, its physical actions, stop. */
    private[Engine] final class HandlerCtx(s: Scheduler^{}, w: Watchdog, val tag: Tag, val physicalTime: Long)
        extends ReactionContext:
      import s.*
      def startTime: Long = s.startTime
      /** State writes, applied by the scheduler after the handler returned. */
      val states = mutable.LinkedHashMap.empty[Int, Any]
      private val ops = mutable.ArrayBuffer.empty[HandlerOp]

      /** Real time: logical actions scheduled, queued with the expiry under the coordinator lock.
        */
      val queued = mutable.ArrayBuffer.empty[Phys]

      /** The handler's other effects. */
      def effects: Vector[HandlerOp] = ops.toVector
      private def no(what: String): Nothing =
        throw ReactorError(s"watchdog $w handler cannot $what")
      def read[T](p: Port[T]): Option[T] = no(s"read $p")
      def write[T](p: Port[T], v: T): Unit = no(s"write $p")
      def readAction[T](a: Action[T]): Option[T] = no(s"read $a")
      // Logical actions: relative to the expiry tag (fast mode runs the handler in the loop).
      // Handlers come only from the capability DSL: capture checking proved that the handler
      // schedules only its declared actions and uses only the state of its reactor. The other
      // operations are not in a `ClockCtx`; they throw only if a cast reaches them.
      def schedule[T](a: Action[T], v: T, extra: Duration): Unit =
        if a.physical then ops += HandlerOp.Physical(handleOf(a), v, extra)
        else if cfg.fast then ops += HandlerOp.Logical(asm.actionId(a), v, extra)
        // Real time: queued with the expiry, under the coordinator's lock (see `fireWatchdog`).
        else queued += Phys(a, v, tag.time + extra.max(Duration.Zero).toNanos)
      def stateGet[T](s: State[T]): T =
        val i = asm.stateId(s)
        states.getOrElse(i, stateVal(i)).asInstanceOf[T]
      def stateSet[T](s: State[T], v: T): Unit =
        states(asm.stateId(s)) = v
      def timerPresent(t: Timer): Boolean = false
      def builtinPresent(b: Builtin): Boolean = false
      def setMode(m: Mode): Unit = no(s"set mode $m")
      def change(c: Change): Unit = no("change the structure")
      def requestStop(): Unit =
        // Fast mode runs the handler in the loop at the expiry tag: the stop window applies.
        val at = if coord.stopWindow then coord.stopRequestTag(tag) else Tag(0, 0)
        ops += HandlerOp.Stop(at)
      def physicalHandle[T](a: Action[T]): PhysicalHandle[T] =
        if !a.physical then no(s"use $a, which is not a physical action")
        handleOf(a)
      def watchdogStart(x: Watchdog, extra: Duration): Unit = no(s"start $x")
      def watchdogStop(x: Watchdog): Unit = no(s"stop $x")
      def watchdogPresent(x: Watchdog): Boolean = false
      private val nano0 = System.nanoTime()
      // A shared capability (`ReactionContext`) cannot have a tracked `var`; the handler's thread
      // owns it.
      @caps.unsafe.untrackedCaptures private var slept = 0L
      def physicalNow(): Long = platform.bodyTime match
        case BodyTime.Real    => physicalTime + (System.nanoTime() - nano0)
        case BodyTime.Virtual => physicalTime + slept
      def sleep(d: Duration): Unit =
        if d.isPositive then
          platform.bodyTime match
            case BodyTime.Real => Thread.sleep(d.toNanos / 1000000L, (d.toNanos % 1000000L).toInt)
            case BodyTime.Virtual => slept += d.toNanos
      def checkDeadline(invokeHandler: Boolean): Boolean = false
      def updateDeadline(d: Duration): Unit = no("update a deadline")

    private[Engine] final class Ctx(s: Scheduler^{}, ri: ReactionInfo, buf: Buffer, val physicalTime: Long)
        extends ReactionContext
        with View:
      import s.*
      private def r = ri.reaction
      private val nano0 = System.nanoTime()

      // The compiler proved what a capability-DSL body reads and writes (`Reaction.isStatic`):
      // the checks below are only for bodies it did not check (dynamic reactions).
      private val dyn = !ri.reaction.isStatic
      def isStatic: Boolean = !dyn

      def physicalNow(): Long = platform.bodyTime match
        case BodyTime.Real    => physicalTime + (System.nanoTime() - nano0)
        case BodyTime.Virtual => physicalTime + buf.slept

      def sleep(d: Duration): Unit =
        if d.isPositive then
          platform.bodyTime match
            case BodyTime.Real => Thread.sleep(d.toNanos / 1000000L, (d.toNanos % 1000000L).toInt)
            case BodyTime.Virtual => buf.slept += d.toNanos

      def checkDeadline(invokeHandler: Boolean): Boolean =
        val late = deadlineOf(r).exists(d => physicalNow() > current.time + d.toNanos)
        if late && invokeHandler then r.deadline.flatMap(_.handler).foreach(runBody(_, this))
        late

      def updateDeadline(d: Duration): Unit = updatedDeadlines.put(r, d)
      def tag: Tag = current
      def startTime: Long = s.startTime

      def read[T](p: Port[T]): Option[T] =
        val pid = asm.portId(p)
        if dyn && !ri.readPorts.contains(pid) then
          throw ReactorError(s"$r reads $p, which it does not declare")
        buf.ports.get(pid) match
          case Some(v) => Some(v.asInstanceOf[T])
          case None    =>
            if portEpoch(pid) == epoch then Some(portVal(pid).asInstanceOf[T]) else None

      def write[T](p: Port[T], v: T): Unit =
        val pid = asm.portId(p)
        if dyn && !ri.writePorts.contains(pid) then
          throw ReactorError(s"$r writes $p, which is not among its effects")
        buf.ports(pid) = v

      def readAction[T](a: Action[T]): Option[T] =
        val aid = asm.actionId(a)
        if dyn && !ri.triggerActions.contains(aid) then
          throw ReactorError(s"$r reads $a, which is not among its triggers")
        if actEpoch(aid) == epoch then Some(actVal(aid).asInstanceOf[T]) else None

      def schedule[T](a: Action[T], v: T, extra: Duration): Unit =
        val aid = asm.actionId(a)
        if dyn && !ri.effectActions.contains(aid) then
          throw ReactorError(s"$r schedules $a, which is not among its effects")
        if a.physical then
          // reactor-c reads `lf_time_physical()` at the call, not after the reaction.
          val at = physicalNow()
          buf.after += After.Physical(a, v, extra, at)
        else buf.schedules += ((aid, v, extra))

      def stateGet[T](s: State[T]): T =
        if dyn && (s.owner ne r.owner) then throw ReactorError(s"$r reads state $s of another reactor")
        val i = asm.stateId(s)
        buf.states.getOrElse(i, stateVal(i)).asInstanceOf[T]

      def stateSet[T](s: State[T], v: T): Unit =
        if dyn && (s.owner ne r.owner) then throw ReactorError(s"$r writes state $s of another reactor")
        buf.states(asm.stateId(s)) = v

      def timerPresent(t: Timer): Boolean = timerEpoch(asm.timerId(t)) == epoch

      def builtinPresent(b: Builtin): Boolean = builtins.contains(b.owner -> b.kind)

      def setMode(m: Mode): Unit =
        val tr = r.effects.collectFirst { case t @ ModeTransition(`m`, _) => t }
        buf.mode = Some(tr.getOrElse(throw ReactorError(s"$r sets mode $m without declaring it")))

      def requestStop(): Unit = buf.stop = true

      // Feature 034: one generator per run of the body, from the seed, the tag and the name.
      private lazy val rng = SplitMix.forReaction(cfg.seed, current.relativeTo(startTime), r.fqn)
      override def random: SplitMix =
        if dyn && !r.usesRng then throw ReactorError(s"$r uses Rng, which it does not declare (uses[Rng])")
        rng
      override def io: IoDriver =
        if dyn && !r.usesIo then throw ReactorError(s"$r does I/O, which it does not declare (uses[Io])")
        cfg.io

      def change(c: Change): Unit =
        if dyn && !r.isMutation then
          throw ReactorError(s"$r changes the structure, but it is not a mutation")
        buf.changes = buf.changes :+ c

      private def ownWatchdog(w: Watchdog, what: String): Int =
        val i = asm.watchdogId(w)
        if dyn && !ri.effectWatchdogs.contains(i) then
          throw ReactorError(s"$r ${what}s $w, which is not among its effects")
        i

      // Real time: at once, under the owner's lock, so a running fiber sees the new generation.
      def watchdogStart(w: Watchdog, extra: Duration): Unit =
        val i = ownWatchdog(w, "start")
        if cfg.fast then buf.watchdogs += ((i, Some(extra)))
        else buf.after += After.StartWatchdog(i, extra)

      def watchdogStop(w: Watchdog): Unit =
        val i = ownWatchdog(w, "stop")
        if cfg.fast then buf.watchdogs += ((i, None))
        else buf.after += After.StopWatchdog(w)

      def watchdogPresent(w: Watchdog): Boolean = wdEpoch(asm.watchdogId(w)) == epoch
      override def intendedTag[T](p: Port[T]): Option[Tag] =
        read(p).map(_ => intended(asm.portId(p)).filter(_._1 == epoch).fold(current)(_._2))

      def physicalHandle[T](a: Action[T]): PhysicalHandle[T] =
        if !a.physical then throw ReactorError(s"$a is not a physical action")
        handleOf(a)

      // View
      def apply[T](p: Port[T]): Option[T] = read(p)
      def apply[T](s: State[T]): T = stateGet(s)
      def apply[T](a: Action[T]): Option[T] = readAction(a)
      def values[T](m: MultiPort[T]): Vector[Option[T]] = m.channels.map(read)
      def present(t: Timer): Boolean = timerPresent(t)
      def present(b: Builtin): Boolean = builtinPresent(b)
      def present(w: Watchdog): Boolean = watchdogPresent(w)

      def applyEffects(es: Effects[Any]): Unit = es.items.foreach {
        case Effect.SetPort(p, v)       => write(p, v)
        case Effect.Schedule(a, v, d)   => schedule(a, v, d)
        case Effect.SetState(s, v)      => stateSet(s, v)
        case Effect.SetMode(m)          => setMode(m)
        case Effect.RequestStop         => requestStop()
        case Effect.WatchdogStart(w, d) => watchdogStart(w, d)
        case Effect.WatchdogStop(w)     => watchdogStop(w)
      }

// Companions, so that safe code may call the synthetic `apply`.
@caps.assumeSafe
object RunConfig
@caps.assumeSafe
object TraceEntry
@caps.assumeSafe
object RunResult
