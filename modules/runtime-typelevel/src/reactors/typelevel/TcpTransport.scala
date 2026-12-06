package reactors.typelevel

import cats.effect.std.unsafe.UnboundedQueue
import cats.effect.std.Queue
import cats.effect.{Deferred, IO, Resource}
import cats.syntax.all.*
import com.comcast.ip4s.{Host as IpHost, Port, SocketAddress}
import fs2.io.net.{Network, Socket}
import fs2.{Chunk, Stream}
import reactors.*

import scala.concurrent.duration.*

/** The federation [[Transport]] on fs2 TCP sockets. Each local node listens at its address; a node
  * opens one connection to each peer on its first send (retrying until `connectFor` has passed, as
  * peers start at different times). A connection carries one direction: the sender's id, then
  * length-prefixed frames ([[Transport.framed]]). One fiber per local node delivers frames in
  * order.
  *
  * On release, queued frames go out first (at most `drainFor`): a node often stops right after its
  * last frame (`Done`), and the frame must still arrive.
  *
  * One process, one node: `TcpTransport.resource(Transport.addresses(asm), Set(i))` with
  * `Runtime.runFederate(asm, i, cfg, transport)`; the RTI: `Set(Transport.Rti)` with `Runtime.rti`.
  */
object TcpTransport:

  def resource(
      addresses: Map[Int, Host],
      local: Set[Int],
      connectFor: FiniteDuration = 30.seconds,
      drainFor: FiniteDuration = 5.seconds
  ): Resource[IO, Transport] =
    for
      _ <- Resource.eval(IO(Transport.checkPorts(addresses)))
      inbox <- local.toVector
        .traverse(n => Resource.eval(Queue.unsafeUnbounded[IO, Inbound]).map(n -> _))
        .map(_.toMap)
      pairs =
        for
          f <- local.toVector
          t <- addresses.keys.toVector if t != f
        yield (f, t)
      outbox <- pairs
        .traverse(p => Resource.eval(Queue.unsafeUnbounded[IO, Option[Frame]]).map(p -> _))
        .map(_.toMap)
      servers <- local.toVector.traverse(n =>
        Network[IO].bind(socketAddress(addresses(n)), Nil).map(n -> _)
      )
      _ <- inbox.values.toVector.traverse_(q => deliverLoop(q).background)
      _ <- servers.traverse_((n, server) =>
        server.accept.map(read(_, inbox(n))).parJoinUnbounded.compile.drain.background
      )
      written <- outbox.toVector.traverse { case ((f, t), q) =>
        Resource
          .eval(Deferred[IO, Unit])
          .flatTap(done =>
            writeLoop(f, t, addresses(t), q, connectFor)
              .guarantee(done.complete(()).void)
              .background
          )
      }
      // Released first, before the fibers above are canceled.
      _ <- Resource.onFinalize(
        outbox.values.toVector.traverse_(_.offer(None)) >>
          written.traverse_(_.get).timeout(drainFor).attempt.void
      )
    yield new Transport:
      def join(me: Int, deliver: (Int, Frame) => Unit): Endpoint =
        val q = inbox.getOrElse(me, throw ReactorError(s"node $me is not local to this transport"))
        q.unsafeOffer(Inbound.Join(deliver))
        new Endpoint:
          def send(to: Int, f: Frame): Unit =
            outbox.getOrElse((me, to), throw ReactorError(s"no node $to")).unsafeOffer(Some(f))
          // Its connections close after their queued frames: the peers read the end (`Lost`).
          def close(): Unit =
            outbox.foreach { case ((f, _), q) => if f == me then q.unsafeOffer(None) }

  private enum Inbound:
    case Join(deliver: (Int, Frame) => Unit)
    case Got(from: Int, f: Frame)

  private def socketAddress(h: Host): SocketAddress[IpHost] =
    SocketAddress(
      IpHost.fromString(h.address).getOrElse(throw ReactorError(s"bad host ${h.address}")),
      Port.fromInt(h.port).getOrElse(throw ReactorError(s"bad port ${h.port}"))
    )

  private def intBytes(i: Int): Chunk[Byte] =
    Chunk.array(java.nio.ByteBuffer.allocate(4).putInt(i).array)

  /** Frames that come before `join` wait; then they go out in arrival order. */
  private def deliverLoop(q: UnboundedQueue[IO, Inbound]): IO[Unit] =
    def go(target: Option[(Int, Frame) => Unit], pending: Vector[(Int, Frame)]): IO[Unit] =
      q.take.flatMap {
        case Inbound.Join(d) =>
          IO(pending.foreach((from, f) => d(from, f))) >> go(Some(d), Vector.empty)
        case Inbound.Got(from, f) =>
          target match
            case Some(d) => IO(d(from, f)) >> go(target, pending)
            case None    => go(None, pending :+ (from -> f))
      }
    go(None, Vector.empty)

  private def read(socket: Socket[IO], q: UnboundedQueue[IO, Inbound]): Stream[IO, Nothing] =
    val int: IO[Option[Int]] =
      socket.readN(4).map(c => Option.when(c.size == 4)(c.toByteBuffer.getInt))
    def frames(from: Int): IO[Unit] = int.flatMap {
      case None      => IO.unit
      case Some(len) =>
        socket.readN(len).flatMap { c =>
          if c.size < len then IO.unit
          else q.offer(Inbound.Got(from, Frame.fromBytes(c.toArray))) >> frames(from)
        }
    }
    // End of stream (or a broken socket): the peer is gone, after its last frame (reactor-c:
    // socket closed). Not on release: then this fiber is canceled.
    def lost(from: Int): IO[Unit] = q.offer(Inbound.Got(from, Frame.Lost(from)))
    Stream.exec(int.flatMap(_.traverse_(from => frames(from).attempt >> lost(from))).attempt.void)

  private def writeLoop(
      from: Int,
      to: Int,
      at: Host,
      q: UnboundedQueue[IO, Option[Frame]],
      connectFor: FiniteDuration
  ): IO[Unit] =
    def write(s: Socket[IO], f: Frame): IO[Unit] = s.write(Chunk.array(Transport.framed(f)))
    def rest(s: Socket[IO]): IO[Unit] = q.take.flatMap(_.traverse_(f => write(s, f) >> rest(s)))
    val run = q.take.flatMap(_.traverse_ { first =>
      Resource.eval(IO.monotonic).flatMap(t0 => connect(at, t0 + connectFor)).use { s =>
        s.write(intBytes(from)) >> write(s, first) >> rest(s)
      }
    })
    run.handleErrorWith(e =>
      IO(System.err.println(s"reactors: TCP from node $from to node $to at $at failed: $e"))
    )

  private def connect(at: Host, deadline: FiniteDuration): Resource[IO, Socket[IO]] =
    Network[IO].connect(socketAddress(at), Nil).handleErrorWith { (e: Throwable) =>
      Resource.eval(IO.monotonic).flatMap { now =>
        if now > deadline then Resource.raiseError[IO, Socket[IO], Throwable](e)
        else Resource.eval(IO.sleep(20.millis)) >> connect(at, deadline)
      }
    }
