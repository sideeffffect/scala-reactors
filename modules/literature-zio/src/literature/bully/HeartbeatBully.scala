package literature.bully

import literature.Run
import reactors.*

/* LF playground `leader-election/HeartbeatBully.lf` (Edward A. Lee, Marjan Sirjani): leader
 * election with heartbeats and the bully algorithm (Garcia-Molina, 1982). */

enum Kind derives CanEqual:
  case Heartbeat, Reveal, Sorry

final case class Message(kind: Kind, id: Int)

/** One node of a bank. The node with the highest index starts as primary and sends heartbeats; it
  * fails after `primaryFailsAfter` of them. Backups that miss more than `maxMissed` heartbeats bid
  * to become primary (Prospect); a node with a higher index answers "sorry".
  */
final class Node(
    index: Int,
    numNodes: Int,
    period: Duration,
    maxMissed: Int = 2,
    primaryFailsAfter: Int = 3
) extends Reactor:
  val in = multiInput[Message](numNodes)
  val out = multiOutput[Message](numNodes)
  val log = output[String]
  val heartbeatsMissed = state(0)
  val heartbeatsSent = state(0)

  val idle = initialMode
  val backup = mode
  val primary = mode
  val failed = mode
  val prospect = mode

  private def send(to: Int, kind: Kind)(using Ctx[out.Key]): Unit =
    out(to).set(Message(kind, index))

  inMode(idle) {
    reaction(startup).effects(backup.reset, primary.reset, log) {
      log.set(s"start node $index")
      setMode(if index == numNodes - 1 then primary else backup)
    }
  }

  inMode(backup) {
    val t = timer(period, period)
    reaction(in).effects(out, prospect.reset, log) {
      in.presentChannels.map(in(_).get).filter(_.id != index).foreach {
        case Message(Kind.Heartbeat, from) =>
          log.set(s"heartbeat from $from")
          heartbeatsMissed.set(0)
        case Message(Kind.Reveal, from) if from < index =>
          // Only after a fault: by the semantics, all backups detect a failure at the same tag.
          send(from, Kind.Sorry)
          setMode(prospect)
        case _ => ()
      }
    }
    reaction(t).effects(prospect.reset) {
      if heartbeatsMissed.get > maxMissed then setMode(prospect)
      heartbeatsMissed.update(_ + 1)
    }
  }

  inMode(primary) {
    val heartbeat = timer(Duration.Zero, period)
    reaction(heartbeat).effects(out, failed.reset, log) {
      if heartbeatsSent.get >= primaryFailsAfter then
        log.set(s"primary $index fails")
        setMode(failed)
      else
        log.set(s"primary $index sends heartbeat")
        (0 until numNodes).filter(_ != index).foreach(send(_, Kind.Heartbeat))
      heartbeatsSent.update(_ + 1)
    }
  }

  inMode(prospect) {
    val waitForSorry = logicalAction[Unit]()
    reaction(reset).effects(out, waitForSorry, log) {
      log.set(s"node $index is a prospect")
      (index + 1 until numNodes).foreach(send(_, Kind.Reveal))
      // The reveal takes one period to arrive and a sorry one more.
      waitForSorry.schedule((), Duration.nanos(2 * period.toNanos))
    }
    reaction(in).effects(out) {
      in.presentChannels.map(in(_).get).foreach {
        case Message(Kind.Reveal, from) if from < index => send(from, Kind.Sorry)
        case _                                          => ()
      }
    }
    reaction(waitForSorry).uses(in).effects(backup.reset, primary.reset) {
      val sorry = in.presentChannels.exists(in(_).get.kind == Kind.Sorry)
      setMode(if sorry then backup else primary)
    }
  }

/** `numNodes` nodes, every output channel to every node, each message delayed by one period. */
final class HeartbeatBully(numNodes: Int = 4, period: Duration = 1.sec) extends Reactor:
  val nodes = bank(numNodes)(i => Node(i, numNodes, period))
  connect(nodes.ports(_.out), interleaved(nodes.ports(_.in)), after = period)

@main def bullyMain(): Unit = Run.print(Run.fast(HeartbeatBully(), 30.sec))
