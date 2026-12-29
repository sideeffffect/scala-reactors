package reactors.zio

import _root_.zio.blocks.scope.Resource
import reactors.*

import java.io.{
  BufferedInputStream,
  BufferedOutputStream,
  DataInputStream,
  DataOutputStream,
  IOException
}
import java.net.{InetSocketAddress, ServerSocket, Socket}
import java.util.concurrent.{ConcurrentLinkedQueue, LinkedBlockingQueue}

/** The federation [[Transport]] on TCP sockets for the zio-blocks family. The zio-blocks modules
  * used here (`async`, `scope`, `streams`) have no TCP socket API, so this uses blocking `java.net`
  * sockets on virtual threads; the [[TcpTransport.resource]] closes them. Same protocol as the
  * Typelevel `TcpTransport`: each local node listens at its address; a node opens one connection
  * per peer on its first send (retrying until `connectFor` has passed); a connection carries the
  * sender's id, then [[Transport.framed]] frames. One thread per local node delivers frames in
  * order.
  */
private[zio] final class TcpTransport private (
    addresses: Map[Int, Host],
    local: Set[Int],
    connectFor: Duration
) extends Transport:
  Transport.checkPorts(addresses)

  private enum Inbound:
    case Join(deliver: (Int, Frame) => Unit)
    case Got(from: Int, f: Frame)
    case Stop

  @volatile private var closed = false
  private val sockets = ConcurrentLinkedQueue[Socket]()
  private val inbox = local.map(n => n -> LinkedBlockingQueue[Inbound]()).toMap
  private val outbox =
    (for
      f <- local
      t <- addresses.keySet if t != f
    yield (f, t) -> LinkedBlockingQueue[Option[Frame]]()).toMap
  private val servers = local.map { n =>
    val s = ServerSocket()
    s.setReuseAddress(true)
    s.bind(InetSocketAddress(addresses(n).address, addresses(n).port))
    n -> s
  }.toMap

  private def fork(name: String)(body: => Unit): Thread =
    Thread.ofVirtual().name(name).start(() => body)

  inbox.foreach((n, q) => fork(s"reactors-tcp-deliver-$n")(deliverLoop(q)))
  servers.foreach((n, s) => fork(s"reactors-tcp-accept-$n")(acceptLoop(n, s)))
  private val writers = outbox.toVector.map { case ((f, t), q) =>
    fork(s"reactors-tcp-$f-$t")(writeLoop(f, t, q))
  }

  def join(me: Int, deliver: (Int, Frame) => Unit): Endpoint =
    inbox
      .getOrElse(me, throw ReactorError(s"node $me is not local to this transport"))
      .put(Inbound.Join(deliver))
    new Endpoint:
      def send(to: Int, f: Frame): Unit =
        outbox.getOrElse((me, to), throw ReactorError(s"no node $to")).put(Some(f))
      // Its connections close after their queued frames: the peers read the end (`Lost`).
      def close(): Unit = outbox.foreach { case ((f, _), q) => if f == me then q.put(None) }

  /** Sends what is queued (at most [[TcpTransport.drainFor]]), then stops all threads and closes
    * all sockets. A node often closes right after its last frame (`Done`): it must still go out.
    */
  def close(): Unit =
    outbox.values.foreach(_.put(None))
    val deadline = System.nanoTime() + TcpTransport.drainFor.toNanos
    writers.foreach(w =>
      val left = (deadline - System.nanoTime()) / 1000000L
      if left > 0 then w.join(left)
    )
    closed = true
    servers.values.foreach(_.close())
    inbox.values.foreach(_.put(Inbound.Stop))
    sockets.forEach(_.close())

  /** Frames that come before `join` wait; then they go out in arrival order. */
  private def deliverLoop(q: LinkedBlockingQueue[Inbound]): Unit =
    var target: Option[(Int, Frame) => Unit] = None
    val pending = scala.collection.mutable.ArrayBuffer.empty[(Int, Frame)]
    var go = true
    while go do
      q.take() match
        case Inbound.Join(d) =>
          target = Some(d)
          pending.foreach((from, f) => d(from, f))
          pending.clear()
        case Inbound.Got(from, f) =>
          target match
            case Some(d) => d(from, f)
            case None    => pending += (from -> f)
        case Inbound.Stop => go = false

  private def acceptLoop(me: Int, server: ServerSocket): Unit =
    try
      while !closed do
        val s = server.accept()
        sockets.add(s)
        val _ = fork(s"reactors-tcp-read-$me")(readLoop(me, s))
    catch case _: IOException => () // closed

  private def readLoop(me: Int, s: Socket): Unit =
    var from: Option[Int] = None
    try
      val in = DataInputStream(BufferedInputStream(s.getInputStream))
      val id = in.readInt()
      from = Some(id)
      while true do
        val bytes = new Array[Byte](in.readInt())
        in.readFully(bytes)
        inbox(me).put(Inbound.Got(id, Frame.fromBytes(bytes)))
    catch
      case _: IOException =>
        // End of stream: the peer is gone, after its last frame (reactor-c: socket closed).
        if !closed then from.foreach(f => inbox(me).put(Inbound.Got(f, Frame.Lost(f))))

  private def writeLoop(from: Int, to: Int, q: LinkedBlockingQueue[Option[Frame]]): Unit =
    q.take().foreach { first =>
      try
        val s = connect(addresses(to), System.nanoTime() + connectFor.toNanos)
        sockets.add(s)
        val out = DataOutputStream(BufferedOutputStream(s.getOutputStream))
        out.writeInt(from)
        var next: Option[Frame] = Some(first)
        while next.isDefined do
          next.foreach(f => out.write(Transport.framed(f)))
          // Flush only when nothing more is queued: one write for a burst of frames.
          if q.isEmpty then out.flush()
          next = q.take()
        out.flush()
        s.close()
      catch
        case e: IOException =>
          if !closed then
            System.err.println(
              s"reactors: TCP from node $from to node $to at ${addresses(to)} failed: $e"
            )
    }

  private def connect(at: Host, deadline: Long): Socket =
    try Socket(at.address, at.port)
    catch
      case e: IOException =>
        if closed || System.nanoTime() > deadline then throw e
        Thread.sleep(20)
        connect(at, deadline)

object TcpTransport:

  /** How long `close` waits for queued frames to go out. */
  val drainFor: Duration = 5.sec

  /** A TCP transport for the `local` nodes; one process, one node:
    * `resource(Transport.addresses(asm), Set(i))` with `Runtime.runFederate(asm, i, cfg, t)`.
    */
  def resource(
      addresses: Map[Int, Host],
      local: Set[Int],
      connectFor: Duration = 30.sec
  ): Resource[Transport] =
    Resource
      .acquireRelease(new TcpTransport(addresses, local, connectFor))(_.close())
      .map(t => t: Transport)
