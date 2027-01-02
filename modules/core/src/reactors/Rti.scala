package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import scala.collection.mutable

/** Runtime infrastructure of a federation (reactor-c `rti_common.c`). In both coordinations it
  * fixes the start time and runs stop consensus. In centralized coordination it also forwards every
  * link frame and grants tag advances: `TAG(g)` when no upstream federate can still send a message
  * with a tag ≤ g, `PTAG(g)` when none can send one below g (zero-delay cycles). Kernel: its state
  * is mutable because frames arrive on transport threads; all of it is guarded by this object's
  * lock, and only frames (immutable values) leave it. Not a `caps.Mutable`: the transport calls it
  * through a stored callback, so its lock-guarded fields are untracked by separation checking.
  *
  * @param startDelay
  *   start time = latest clock reading of all federates + this delay (LF: about 1 s).
  * @param finished
  *   called once: on a transport thread when every federate has finished, or by [[close]] or
  *   [[abort]] before that.
  *
  * Private to `reactors`: users start an RTI with `Runtime.rti` of their family.
  */
private[reactors] final class Rti(
    asm: Assembly,
    transport: Transport,
    startDelay: Duration,
    finished: RtiEnd -> Unit
):
  private val fed = asm.federation.getOrElse(throw ReactorError(s"${asm.main} is no federation"))
  private val n = asm.federates.size
  private val centralized = fed.coordination == Coordination.Centralized

  private def federateOfPort(p: Int): Int = asm.federateOf(asm.portOwner(p))

  /** Logical upstream federates of each federate, with the link delay. */
  private val upstream: Vector[Vector[(Int, Option[Duration])]] =
    val b = Vector.fill(n)(Vector.newBuilder[(Int, Option[Duration])])
    asm.links
      .filterNot(_.physical)
      .foreach(e => b(federateOfPort(e.dst)) += federateOfPort(e.src) -> e.delay)
    b.map(_.result().distinct)

  /** Federates on a cycle of links without `after` (reactor-c `is_in_zero_delay_cycle`). */
  private val inZeroDelayCycle: Vector[Boolean] =
    def reaches(from: Int, to: Int): Boolean =
      val seen = mutable.Set.empty[Int]
      def go(i: Int): Boolean =
        upstream(i).exists((u, d) => d.isEmpty && (u == to || (seen.add(u) && go(u))))
      go(from)
    Vector.tabulate(n)(i => reaches(i, i))

  /** Federates whose NET can grow with physical time alone (they get [[Frame.PullNet]]). */
  private val floorBounded: Set[Int] = Engine.Coordinator.floorBounded(asm)

  /** Largest `until` pulled per federate and not yet met by its NET. */
  @caps.unsafe.untrackedCaptures private val pulledNet: Array[Option[Tag]]^ = Array.fill[Option[Tag]](n)(None)

  private val hellos = mutable.Map.empty[Int, Long]
  @caps.unsafe.untrackedCaptures private var start: Option[Long] = None
  @caps.unsafe.untrackedCaptures private val net: Array[Option[Tag]]^ = Array.fill[Option[Tag]](n)(None)
  @caps.unsafe.untrackedCaptures private val ltc: Array[Option[Tag]]^ = Array.fill[Option[Tag]](n)(None)
  // Tags of messages forwarded to each federate and not yet completed there (reactor-c
  // `in_transit_message_tags`): a `Net` sent before such a message arrived must not hide it.
  @caps.unsafe.untrackedCaptures private val inTransit: Array[mutable.ArrayBuffer[Tag]]^ = Array.fill(n)(mutable.ArrayBuffer.empty[Tag])
  @caps.unsafe.untrackedCaptures private val done: Array[Boolean]^ = Array.fill(n)(false)
  @caps.unsafe.untrackedCaptures private val granted: Array[Option[Tag]]^ = Array.fill[Option[Tag]](n)(None)
  @caps.unsafe.untrackedCaptures private val provisional: Array[Option[Tag]]^ = Array.fill[Option[Tag]](n)(None)
  // Federates whose connection closed without `Done` (counted as resigned).
  private val lostSet = mutable.Set.empty[Int]
  // Federates that reported failure (`FAILED`; counted as resigned).
  private val failedSet = mutable.Set.empty[Int]
  @caps.unsafe.untrackedCaptures private var stopRound: Option[mutable.Map[Int, Tag]] = None
  @caps.unsafe.untrackedCaptures private var stopTag: Option[Tag] = None
  @caps.unsafe.untrackedCaptures private var over = false

  // Joined under the lock: a frame that comes at once waits for the constructor.
  private val endpoint: Endpoint = synchronized(
    transport.join(Transport.Rti, (receive(_, _): @unchecked))
  )

  /** The start time, once all federates have joined. */
  def startTime: Option[Long] = synchronized(start)

  /** Federates whose connection closed without `Done`; the RTI counted them as resigned. */
  def lost: Set[Int] = synchronized(lostSet.toSet)

  /** Federates that reported failure (reactor-c `_lf_federate_reports_error`: the RTI exits with an
    * error); the RTI counted them as resigned.
    */
  def failed: Set[Int] = synchronized(failedSet.toSet)

  def close(): Unit = endEarly(())

  /** Stops before the federation has finished (reactor-c `termination` on a signal): `Failed` to
    * every federate still running, then the connections close.
    */
  def abort(): Unit = endEarly(all(Frame.Failed(Transport.Rti)))

  private def endEarly(last: => Unit): Unit =
    val early = synchronized {
      val e = !over
      over = true
      last
      e
    }
    endpoint.close()
    if early then finished(RtiEnd.Closed)

  private def all(f: Frame): Unit = (0 until n).foreach(i => if !done(i) then endpoint.send(i, f))
  private def plus(t: Tag, d: Option[Duration]): Tag = d.fold(t)(t.delay)
  private def lt(a: Tag, b: Tag): Boolean = Ordering[Tag].lt(a, b)
  private def lteq(a: Tag, b: Tag): Boolean = Ordering[Tag].lteq(a, b)

  private def receive(from: Int, f: Frame): Unit =
    val end = synchronized {
      f match
        case Frame.Hello(i, clock) =>
          hellos(i) = clock
          if hellos.size == n && start.isEmpty then
            val t = hellos.values.max + startDelay.toNanos
            start = Some(t)
            (0 until n).foreach(i => net(i) = Some(Tag(t, 0)))
            all(Frame.Start(t))
            grants()
        // reactor-c drops messages to a federate that is `NOT_CONNECTED`.
        case m @ Frame.Msg(e, tag, _) =>
          val to = federateOfPort(asm.edges(e).dst)
          if !lostSet(to) && !failedSet(to) then
            tag.foreach(inTransit(to) += _)
            endpoint.send(to, m)
        case k @ Frame.Known(e, _) =>
          val to = federateOfPort(asm.edges(e).dst)
          if !lostSet(to) && !failedSet(to) then endpoint.send(to, k)
        case Frame.Net(i, t) =>
          net(i) = Option.unless(t == Tag.Forever)(t)
          if pulledNet(i).exists(lteq(_, t)) then pulledNet(i) = None
          grants()
        case Frame.Ltc(i, t) =>
          ltc(i) = Some(t)
          inTransit(i).filterInPlace(lt(t, _)): Unit
          grants()
        case Frame.StopRequest(_, t) =>
          if stopRound.isEmpty && stopTag.isEmpty then
            stopRound = Some(mutable.Map.empty)
            all(Frame.StopQuery(t))
        case Frame.StopReply(i, t) =>
          stopRound.foreach(_(i) = t)
          stopReady()
        case Frame.Done(i) => resign(i)
        // reactor-c `federate_info_thread_TCP`: `NOT_CONNECTED`, next event FOREVER, grants again.
        case Frame.Lost(i) =>
          if i >= 0 && !done(i) then
            System.err.println(
              s"reactors: RTI: the connection to federate $i closed without Done; it counts as resigned"
            )
            lostSet += i
            resign(i)
        // reactor-c `handle_federate_failed`: as a lost connection, and the run reports an error.
        case Frame.Failed(i) =>
          if i >= 0 && !done(i) then
            System.err.println(s"reactors: RTI: federate $i reports an error and has exited")
            failedSet += i
            resign(i)
        case other => throw ReactorError(s"RTI: unexpected $other from $from")
      val end = !over && done.forall(identity)
      if end then over = true
      Option.when(end)(RtiEnd.Finished(lostSet.toSet, failedSet.toSet))
    }
    end.foreach(finished)

  private def resign(i: Int): Unit =
    done(i) = true
    net(i) = None
    inTransit(i).clear()
    stopReady()
    grants()

  private def stopReady(): Unit = stopRound.foreach { replies =>
    if (0 until n).forall(i => done(i) || replies.contains(i)) then
      val s = replies.values.maxOption.getOrElse(Tag(start.getOrElse(0L), 0))
      stopTag = Some(s)
      stopRound = None
      all(Frame.StopGranted(s))
  }

  /** Earliest tag at which each federate may still send: `min(NET, in-transit messages, upstream
    * EOT + delay)`.
    */
  private def eot(): Array[Option[Tag]] =
    val e =
      Array.tabulate(n)(i => if done(i) then None else (net(i).toList ++ inTransit(i)).minOption)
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
        val c = (e(i).toList ++ e(u).map(plus(_, d))).minOption
        if c != e(i) then
          e(i) = c
          changed = true
    e

  /** Sends every TAG or PTAG that has become safe (reactor-c `tag_advance_grant_if_safe`, then
    * `notify_tag_advance_grant`: a grant goes out only above the last TAG and the last PTAG).
    *
    *   - No connected upstream: TAG(forever) (no transient federates).
    *   - Every upstream's LTC, delayed strictly (`lf_delay_strict`), at or above the NET and above
    *     the last TAG: TAG(that bound).
    *   - EIMT above the NET: TAG(the latest tag before the EIMT), which may be past the NET.
    *   - EIMT = NET, the federate is in a zero-delay cycle and the strict EIMT is above it: PTAG.
    */
  private def grants(): Unit = if centralized && start.isDefined then
    val e = eot()
    for i <- 0 until n if !done(i) && upstream(i).nonEmpty do
      val nx = net(i).getOrElse(Tag.Forever)
      val lastTag = granted(i).getOrElse(Tag.Never)
      val lastPtag = provisional(i).getOrElse(Tag.Never)
      val live = upstream(i).filterNot((u, _) => done(u))
      val decision: Option[Frame.Grant] =
        if live.isEmpty then Some(Frame.Grant(Tag.Forever, provisional = false))
        else
          val byLtc = live.map((u, d) => ltc(u).fold(Tag.Never)(_.delayStrict(d))).min
          if lt(lastTag, byLtc) && lteq(nx, byLtc) then
            Some(Frame.Grant(byLtc, provisional = false))
          else
            val eimt = live.flatMap((u, d) => e(u).map(plus(_, d))).minOption.getOrElse(Tag.Forever)
            // reactor-c `eimt_strict`: EIMT over the upstreams outside zero-delay cycles.
            val strict = live
              .flatMap((u, d) => if inZeroDelayCycle(u) then None else e(u).map(plus(_, d)))
              .minOption
              .getOrElse(Tag.Forever)
            if lt(nx, eimt) && lteq(lastPtag, eimt) && lt(lastTag, eimt) then
              Some(Frame.Grant(eimt.latestEarlier, provisional = false))
            else if eimt == nx && inZeroDelayCycle(i) && lt(nx, strict) && lt(lastPtag, eimt) &&
              lt(lastTag, eimt)
            then Some(Frame.Grant(nx, provisional = true))
            else None
      decision match
        case Some(g) =>
          if lt(lastTag, g.tag) && lt(lastPtag, g.tag) then
            if g.provisional then provisional(i) = Some(g.tag) else granted(i) = Some(g.tag)
            endpoint.send(i, g)
        case None =>
          // The grant of `nx` needs every upstream EOT, delayed, above `nx`.
          if nx != Tag.Forever then
            live.foreach((u, d) => demand(e, u, Engine.Coordinator.unshift(nx.nextMicrostep, d)))

  /** Pulls the NET of `u`, and of the federates upstream of it, until its EOT can reach `until`
    * (own; replaces a periodic heartbeat of federates with physical sources).
    */
  private def demand(e: Array[Option[Tag]], u: Int, until: Tag): Unit =
    val seen = mutable.Set.empty[Int]
    def go(u: Int, until: Tag): Unit =
      if !done(u) && seen.add(u) && e(u).exists(lt(_, until)) then
        if floorBounded(u) && net(u).exists(lt(_, until)) &&
          pulledNet(u).forall(lt(_, until))
        then
          pulledNet(u) = Some(until)
          endpoint.send(u, Frame.PullNet(until))
        upstream(u).foreach((v, d) => go(v, Engine.Coordinator.unshift(until, d)))
    go(u, until)
