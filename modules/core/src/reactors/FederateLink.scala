package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import scala.collection.mutable

/** The network side of one federate in this process: joins the transport, says hello to the RTI
  * (after the program is built), learns the start time and hands later frames to the engine's
  * coordinator. Frames that come before the program has started wait here.
  *
  * Kernel: network state of one federate (start time, callbacks, frames that came early). Mutable
  * because transport threads deliver frames while the driver runs; every change is under this
  * object's lock (or volatile), and only immutable values leave it. Not a `caps.Mutable`: the
  * transport calls it through a stored callback, so its lock-guarded fields are untracked by
  * separation checking. Private to `reactors`: only the drivers use it.
  */
private[reactors] final class FederateLink(val asm: Assembly, val me: Int, transport: Transport):
  if me < 0 || me >= asm.federates.size then throw ReactorError(s"no federate $me in ${asm.main}")
  val federation: Federation ^ {} = Untracked(asm.federation.get)
  val spec: FederateSpec = asm.federates(me).federateSpec.get
  @caps.unsafe.untrackedCaptures
  private var start: Option[Long] = None
  @caps.unsafe.untrackedCaptures
  private var onStartCbs =
    Vector.empty[Either[ReactorError, Long] -> Unit]
  @caps.unsafe.untrackedCaptures
  private var failedBeforeStart: Option[ReactorError] = None
  // The RTI has failed or its connection closed: nothing more goes to it (reactor-c `rti_failed`).
  @volatile @caps.unsafe.untrackedCaptures
  private var rtiGone = false
  @volatile @caps.unsafe.untrackedCaptures
  private var closed = false
  // Hands a frame to the engine's coordinator (thread-safe).
  @caps.unsafe.untrackedCaptures
  private var target: Option[(Int, Frame) -> Unit] = None
  private val early = mutable.ArrayBuffer.empty[(Int, Frame)]

  // Joined under the lock: a frame that comes at once waits for the constructor.
  private val endpoint: Endpoint = synchronized(transport.join(me, (receive(_, _): @unchecked)))

  /** Sends the clock reading `clock` (ns since the epoch) to the RTI for the start time. A driver
    * calls it once the program is built, so that a cold build does not eat into the first tags.
    */
  def hello(clock: Long): Unit = endpoint.send(Transport.Rti, Frame.Hello(me, clock))

  /** Calls `cb` with the start time once the RTI has sent it (at once if it has), or with an error
    * if the RTI fails before (reactor-c: "RTI has failed" while it waits for the start time).
    */
  def onStart(cb: Either[ReactorError, Long] -> Unit): Unit =
    val now = synchronized {
      val r = failedBeforeStart.map(Left(_)).orElse(start.map(Right(_)))
      if r.isEmpty then onStartCbs :+= cb
      r
    }
    now.foreach(cb)

  /** Name of this federate. */
  def name: String = asm.federates(me).name

  /** Sends `f` to node `to`; nothing goes to an RTI that has failed. */
  def send(to: Int, f: Frame): Unit = if !(to == Transport.Rti && rtiGone) then endpoint.send(to, f)

  def close(): Unit =
    closed = true
    endpoint.close()

  /** The run of this federate failed: `Failed` to the RTI (reactor-c `send_failed_signal`), then
    * the connections close.
    */
  def fail(): Unit =
    send(Transport.Rti, Frame.Failed(me))
    close()

  private[reactors] def rtiFailed(): Unit = rtiGone = true

  private[reactors] def attach(deliver: (Int, Frame) -> Unit): Unit = synchronized {
    target = Some(deliver)
    early.foreach(deliver(_, _))
    early.clear()
  }

  // Frames are handled under this lock (then the coordinator's): order holds across `attach`.
  private def receive(from: Int, f: Frame): Unit =
    val started = synchronized {
      f match
        case _ if closed    => Vector.empty
        case Frame.Start(t) =>
          start = Some(t)
          val cbs = onStartCbs
          onStartCbs = Vector.empty
          cbs.map(cb => () => cb(Right(t)))
        case Frame.Lost(Transport.Rti) | Frame.Failed(Transport.Rti) if start.isEmpty =>
          rtiGone = true
          val e = ReactorError(s"federate $name: the RTI failed before the start")
          failedBeforeStart = Some(e)
          val cbs = onStartCbs
          onStartCbs = Vector.empty
          cbs.map(cb => () => cb(Left(e)))
        case other =>
          target match
            case Some(deliver) => deliver(from, other)
            case None          => early += ((from, other))
          Vector.empty
    }
    started.foreach(_())
