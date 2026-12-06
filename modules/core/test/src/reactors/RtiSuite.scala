package reactors

import munit.FunSuite
import scala.collection.mutable

/** The RTI alone: frames go in by hand, grants come out. No runtime, no threads. */
class RtiSuite extends FunSuite:
  import FedPrograms.*

  /** Delivers frames on the caller's thread and records what the RTI sends. */
  private final class Capture extends Transport:
    var deliver: (Int, Frame) => Unit = (_, _) => ()
    val sent = mutable.ArrayBuffer.empty[(Int, Frame)]
    def join(me: Int, d: (Int, Frame) => Unit): Endpoint =
      deliver = d
      new Endpoint:
        def send(to: Int, f: Frame): Unit = sent += (to -> f)
        def close(): Unit = ()

  private def grantsTo(c: Capture, i: Int): Vector[Frame.Grant] =
    c.sent.collect { case (`i`, g: Frame.Grant) => g }.toVector

  test("a message in transit is not hidden by an older NET (reactor-c in-transit tags)"):
    val asm = Assembly.of(Pipeline(Coordination.Centralized))
    val c = Capture()
    val _ = Rti(asm, c, Duration.Zero, () => ())
    (0 to 2).foreach(i => c.deliver(i, Frame.Hello(i, 0L)))
    def at(ms: Long) = Tag(ms * 1000000L, 0)
    val srcToRelay = asm.links.find(e => asm.federateOf(asm.ports(e.dst).owner) == 1).get.id
    // The source has run ahead to 50 ms and sent a value for 10 ms; the RTI forwards it.
    c.deliver(0, Frame.Net(0, at(50)))
    c.deliver(0, Frame.Msg(srcToRelay, Some(at(10)), Codec[Int].encode(1)))
    // The relay's NET was sent before that message reached it: it has nothing before 100 ms.
    c.deliver(1, Frame.Net(1, at(100)))
    // The sink asks for 20 ms. The relay may still send for 10 ms + 5 ms (after) = 15 ms.
    c.deliver(2, Frame.Net(2, at(20)))
    assert(
      !grantsTo(c, 2).exists(g => !g.provisional && Ordering[Tag].gteq(g.tag, at(15))),
      grantsTo(c, 2)
    )
    // Once the relay has completed 10 ms, the message is no longer in transit.
    c.deliver(1, Frame.Ltc(1, at(10)))
    c.deliver(1, Frame.Net(1, at(100)))
    assert(grantsTo(c, 2).contains(Frame.Grant(at(20), provisional = false)), grantsTo(c, 2))
