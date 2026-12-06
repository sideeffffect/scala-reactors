package reactors

import scala.collection.mutable

/** Runtime infrastructure of a federation (reactor-c `rti_common.c`). In both coordinations it
  * fixes the start time and runs stop consensus. In centralized coordination it also forwards every
  * link frame and grants tag advances: `TAG(g)` when no upstream federate can still send a message
  * with a tag ≤ g, `PTAG(g)` when none can send one below g (zero-delay cycles). All state is
  * guarded by this object's lock; frames arrive on transport threads.
  *
  * @param startDelay
  *   start time = latest clock reading of all federates + this delay (LF: about 1 s).
  * @param finished
  *   called once, on a transport thread, when every federate has finished.
  */
final class Rti(asm: Assembly, transport: Transport, startDelay: Duration, finished: () => Unit):
  private val fed = asm.federation.getOrElse(throw ReactorError(s"${asm.main} is no federation"))
  private val n = asm.federates.size
  private val centralized = fed.coordination == Coordination.Centralized

  private def federateOfPort(p: Int): Int = asm.federateOf(asm.ports(p).owner)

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

  private val hellos = mutable.Map.empty[Int, Long]
  private var start: Option[Long] = None
  private val net = Array.fill[Option[Tag]](n)(None)
  private val ltc = Array.fill[Option[Tag]](n)(None)
  // Tags of messages forwarded to each federate and not yet completed there (reactor-c
  // `in_transit_message_tags`): a `Net` sent before such a message arrived must not hide it.
  private val inTransit = Array.fill(n)(mutable.ArrayBuffer.empty[Tag])
  private val done = Array.fill(n)(false)
  private val granted = Array.fill[Option[Tag]](n)(None)
  private val provisional = Array.fill[Option[Tag]](n)(None)
  // Federates whose connection closed without `Done` (counted as resigned).
  private val lostSet = mutable.Set.empty[Int]
  private var stopRound: Option[mutable.Map[Int, Tag]] = None
  private var stopTag: Option[Tag] = None
  private var over = false

  // Joined under the lock: a frame that comes at once waits for the constructor.
  private val endpoint: Endpoint = synchronized(transport.join(Transport.Rti, receive))

  /** The start time, once all federates have joined. */
  def startTime: Option[Long] = synchronized(start)

  /** Federates whose connection closed without `Done`; the RTI counted them as resigned. */
  def lost: Set[Int] = synchronized(lostSet.toSet)

  def close(): Unit = endpoint.close()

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
          if !lostSet(to) then
            tag.foreach(inTransit(to) += _)
            endpoint.send(to, m)
        case k @ Frame.Known(e, _) =>
          val to = federateOfPort(asm.edges(e).dst)
          if !lostSet(to) then endpoint.send(to, k)
        case Frame.Net(i, t) =>
          net(i) = Option.unless(t == Tag.Forever)(t)
          grants()
        case Frame.Ltc(i, t) =>
          ltc(i) = Some(t)
          inTransit(i).filterInPlace(lt(t, _))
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
            // Its physical links end (a centralized receiver gets their end marker from here).
            asm.links
              .filter(e => e.physical && federateOfPort(e.src) == i)
              .foreach(e => endpoint.send(federateOfPort(e.dst), Frame.Known(e.id, Tag.Forever)))
            resign(i)
        case other => throw ReactorError(s"RTI: unexpected $other from $from")
      val end = !over && done.forall(identity)
      if end then over = true
      end
    }
    if end then finished()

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

  /** Sends every TAG or PTAG that has become safe (reactor-c `tag_advance_grant_if_safe`). */
  private def grants(): Unit = if centralized && start.isDefined then
    val e = eot()
    for i <- 0 until n if !done(i) && upstream(i).nonEmpty; g <- net(i) do
      val eimt =
        upstream(i).flatMap((u, d) => if done(u) then None else e(u).map(plus(_, d))).minOption
      // After `l`, `u` may still send from `l.nextMicrostep`: reactor-c `lf_delay_strict`.
      val byLtc =
        upstream(i).forall((u, d) => done(u) || ltc(u).exists(l => lt(g, plus(l.nextMicrostep, d))))
      // reactor-c `eimt_strict`: EIMT over the upstreams outside zero-delay cycles.
      val strict = upstream(i)
        .flatMap((u, d) => if done(u) || inZeroDelayCycle(u) then None else e(u).map(plus(_, d)))
        .minOption
      val fresh = granted(i).forall(lt(_, g))
      if byLtc || eimt.forall(lt(g, _)) then
        if fresh then
          granted(i) = Some(g)
          endpoint.send(i, Frame.Grant(g, provisional = false))
      else if eimt.contains(g) && inZeroDelayCycle(i) && strict.forall(lt(g, _)) && fresh &&
        provisional(i).forall(lt(_, g))
      then
        provisional(i) = Some(g)
        endpoint.send(i, Frame.Grant(g, provisional = true))
