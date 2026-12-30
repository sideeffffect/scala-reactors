package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, DataInputStream, DataOutputStream}
import java.util.concurrent.{Executors, ScheduledExecutorService, TimeUnit}
import scala.collection.mutable

/** One message of the federation protocol. Tags are absolute. Names follow reactor-c `net_common.h`
  * where a counterpart exists.
  */
enum Frame:
  /** Federate to RTI on join: its physical clock (`FED_IDS` + `TIMESTAMP`). */
  case Hello(federate: Int, clock: Long)

  /** RTI to all: the start time (`TIMESTAMP` reply). */
  case Start(time: Long)

  /** A value on a link (`TAGGED_MESSAGE`); `tag` is the receiver tag, None on a physical link. */
  // A frame owns its bytes: nobody writes them after it is made, so the array is untracked and
  // `Frame` stays an immutable value (an `IArray` would change the `Codec` API).
  case Msg(edge: Int, tag: Option[Tag], @caps.unsafe.untrackedCaptures payload: Array[Byte])

  /** No more message on `edge` below tag `below` (exclusive). `PORT_ABSENT` at tag g is
    * `Known(e, g.nextMicrostep)`; a horizon (null message) gives the earliest tag the sender may
    * still send.
    */
  case Known(edge: Int, below: Tag)

  /** Federate to RTI, centralized: next event tag (`NEXT_EVENT_TAG`); Tag.Forever = none. */
  case Net(federate: Int, tag: Tag)

  /** Federate to RTI, centralized: latest tag completed (`LATEST_TAG_CONFIRMED`). */
  case Ltc(federate: Int, tag: Tag)

  /** RTI to federate, centralized: `TAG` or, if provisional, `PTAG`. */
  case Grant(tag: Tag, provisional: Boolean)

  /** Stop consensus (`STOP_REQUEST`, `..._REPLY`, `..._GRANTED`). */
  case StopRequest(federate: Int, tag: Tag)
  case StopQuery(tag: Tag)
  case StopReply(federate: Int, tag: Tag)
  case StopGranted(tag: Tag)

  /** A federate has finished (`RESIGN`). */
  case Done(federate: Int)

  /** The connection from node `federate` (a federate, or the RTI: `Transport.Rti`) closed
    * (reactor-c: the socket closed; a federate without `Done` is `NOT_CONNECTED`). The receiver's
    * transport makes it after the last frame from there; it never goes on the wire.
    */
  case Lost(federate: Int)

  /** `node` stops abnormally (`FAILED`): a federate to the RTI when its run fails; the RTI
    * (`Transport.Rti`) to every federate when it must stop before the federation has finished.
    */
  case Failed(node: Int)

  /** A decentralized receiver blocked on `edge` asks its sender for a horizon of at least `until`
    * (own; replaces a periodic heartbeat). The sender republishes now and again when its physical
    * clock lets the horizon reach `until`.
    */
  case Pull(edge: Int, until: Tag)

  /** RTI to federate, centralized: a grant waits for this federate's NET to reach `until` (own; as
    * [[Pull]], for the NET).
    */
  case PullNet(until: Tag)

object Frame:

  /** Binary form, as one length-prefixed record per frame on a stream. */
  def toBytes(f: Frame): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    val out = DataOutputStream(bytes)
    def tag(t: Tag): Unit =
      out.writeLong(t.time)
      out.writeLong(t.microstep)
    out.writeByte(f.ordinal)
    f match
      case Hello(n, c) =>
        out.writeInt(n)
        out.writeLong(c)
      case Start(t)     => out.writeLong(t)
      case Msg(e, t, p) =>
        out.writeInt(e)
        out.writeBoolean(t.isDefined)
        t.foreach(tag)
        out.writeInt(p.length)
        out.write(p)
      case Known(e, t) =>
        out.writeInt(e)
        tag(t)
      case Net(n, t) =>
        out.writeInt(n)
        tag(t)
      case Ltc(n, t) =>
        out.writeInt(n)
        tag(t)
      case Grant(t, p) =>
        tag(t)
        out.writeBoolean(p)
      case StopRequest(n, t) =>
        out.writeInt(n)
        tag(t)
      case StopQuery(t)    => tag(t)
      case StopReply(n, t) =>
        out.writeInt(n)
        tag(t)
      case StopGranted(t) => tag(t)
      case Done(n)        => out.writeInt(n)
      case Lost(n)        => out.writeInt(n)
      case Failed(n)      => out.writeInt(n)
      case Pull(e, t)     =>
        out.writeInt(e)
        tag(t)
      case PullNet(t) => tag(t)
    out.flush()
    bytes.toByteArray

  def fromBytes(b: Array[Byte]): Frame =
    val in = DataInputStream(ByteArrayInputStream(b))
    def tag(): Tag = Tag(in.readLong(), in.readLong())
    in.readByte().toInt match
      case 0 => Hello(in.readInt(), in.readLong())
      case 1 => Start(in.readLong())
      case 2 =>
        val e = in.readInt()
        val t = Option.when(in.readBoolean())(tag())
        val p = new Array[Byte](in.readInt())
        in.readFully(p)
        Msg(e, t, p)
      case 3  => Known(in.readInt(), tag())
      case 4  => Net(in.readInt(), tag())
      case 5  => Ltc(in.readInt(), tag())
      case 6  => Grant(tag(), in.readBoolean())
      case 7  => StopRequest(in.readInt(), tag())
      case 8  => StopQuery(tag())
      case 9  => StopReply(in.readInt(), tag())
      case 10 => StopGranted(tag())
      case 11 => Done(in.readInt())
      case 12 => Lost(in.readInt())
      case 13 => Failed(in.readInt())
      case 14 => Pull(in.readInt(), tag())
      case 15 => PullNet(tag())
      case k  => throw ReactorError(s"unknown frame kind $k")

/** The sending side of one node. Thread-safe and non-blocking. */
trait Endpoint:
  def send(to: Int, f: Frame): Unit

  /** The node sends no more: each node it sent to gets [[Frame.Lost]] after its last frame (over
    * TCP: its connections close after their queued frames).
    */
  def close(): Unit

/** Moves frames between the nodes of one federation. Delivery is reliable and in order for each
  * pair of nodes (as TCP); frames from one sender reach `deliver` one at a time. When a node's
  * connection ends (its endpoint closes, its process stops), each node it sent to gets
  * [[Frame.Lost]] after its last frame.
  */
trait Transport:
  def join(me: Int, deliver: (Int, Frame) -> Unit): Endpoint

@caps.assumeSafe
object Transport:
  /** A transport between the nodes of one JVM; see [[InMemoryTransport]]. */
  def inMemory(
      latency: (Int, Int, Frame) -> Duration = (_, _, _) => Duration.Zero,
      serialize: Boolean = true
  ): Transport = InMemoryTransport(latency, serialize)

  /** Node id of the RTI. Federates are 0 until n, in instance order. */
  val Rti: Int = -1

  /** Where each node of `asm` listens: federates at their `at` host, the RTI at the federation's
    * `rti` host. A network transport needs fixed ports (not [[Host.local]]).
    */
  def addresses(asm: Assembly): Map[Int, Host] =
    val fed = asm.federation.getOrElse(throw ReactorError(s"${asm.main} is no federation"))
    asm.federates.indices.map(i => i -> asm.federates(i).federateSpec.get.host).toMap +
      (Rti -> fed.rti)

  /** Checks that every node has a fixed port. */
  def checkPorts(addresses: Map[Int, Host]): Unit =
    addresses.foreach((n, h) =>
      if h.port <= 0 then
        throw ReactorError(s"node $n at $h: a network transport needs a fixed port, not 0")
    )

  /** Wire form on a stream: `Int` length, then [[Frame.toBytes]]. A connection starts with the
    * sender's node id (`Int`).
    */
  def framed(f: Frame): Array[Byte] =
    val b = Frame.toBytes(f)
    java.nio.ByteBuffer.allocate(4 + b.length).putInt(b.length).put(b).array

/** Frames between nodes of one JVM, with injected latency `latency(from, to, frame)` (physical
  * time, real clock). Order per pair is kept even when latencies differ. `serialize` sends each
  * frame through its binary form.
  *
  * Kernel: mutable maps guarded by `synchronized`, because nodes on several threads share one
  * transport. Only frames (immutable values) leave it. Private to `reactors`: users get one from
  * [[Transport.inMemory]], typed as a [[Transport]].
  */
private[reactors] final class InMemoryTransport(
    latency: (Int, Int, Frame) -> Duration = (_, _, _) => Duration.Zero,
    serialize: Boolean = true
) extends Transport:
  private val nodes = mutable.Map.empty[Int, (Int, Frame) -> Unit]
  private val pending = mutable.Map.empty[Int, mutable.ArrayBuffer[(Int, Frame)]]
  private val due = mutable.Map.empty[(Int, Int), Long]
  private val queues = mutable.Map.empty[(Int, Int), mutable.Queue[Frame]]
  private val closed = mutable.Set.empty[Int]
  private val timer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r =>
    val t = Thread(r, "reactors-in-memory-transport")
    t.setDaemon(true)
    t
  }

  def join(me: Int, deliver: (Int, Frame) -> Unit): Endpoint =
    // Registers on the delivery thread: frames that came before keep their order.
    timer.execute { () =>
      val early = synchronized {
        nodes(me) = deliver
        pending.remove(me).getOrElse(mutable.ArrayBuffer.empty)
      }
      early.foreach((from, f) => deliver(from, f))
    }
    new Endpoint:
      def send(to: Int, f: Frame): Unit = InMemoryTransport.this.send(me, to, f)
      def close(): Unit = InMemoryTransport.this.close(me)

  /** Later frames from `me` are dropped; if `me` is a federate, each node it sent to gets `Lost`.
    */
  private def close(me: Int): Unit =
    val peers = synchronized {
      if !closed.add(me) then Vector.empty
      else queues.keys.collect { case (`me`, to) => to }.toVector
    }
    peers.foreach(to => send(me, to, Frame.Lost(me), last = true))

  private def send(from: Int, to: Int, f: Frame, last: Boolean = false): Unit =
    val frame = if serialize then Frame.fromBytes(Frame.toBytes(f)) else f
    val now = System.nanoTime()
    val at = synchronized {
      Option.unless(closed(from) && !last) {
        val t = math.max(due.getOrElse((from, to), now), now + latency(from, to, f).toNanos)
        due((from, to)) = t
        queues.getOrElseUpdate((from, to), mutable.Queue.empty).enqueue(frame): Unit
        t
      }
    }
    // Each task delivers the head of its pair's queue: order per pair holds even if two tasks
    // run in another order; the head is never due later than the frame of the task.
    at.foreach(t =>
      timer.schedule((() => deliverHead(from, to)): Runnable, t - now, TimeUnit.NANOSECONDS)
    )

  private def deliverHead(from: Int, to: Int): Unit =
    val f = synchronized(queues((from, to)).dequeue())
    deliver(from, to, f)

  private def deliver(from: Int, to: Int, f: Frame): Unit =
    val target = synchronized {
      nodes.get(to) match
        case Some(d) => Some(d)
        case None    =>
          pending.getOrElseUpdate(to, mutable.ArrayBuffer.empty) += ((from, f))
          None
    }
    target.foreach(_(from, f))

  /** Stops the delivery thread. */
  def shutdown(): Unit = timer.shutdownNow().forEach(_ => ())
