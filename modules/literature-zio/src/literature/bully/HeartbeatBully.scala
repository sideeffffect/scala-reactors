package literature.bully

import language.experimental.captureChecking

import literature.Run
import reactors.cap.*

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
  val in: MultiInput[Message]^ = multiInput[Message](numNodes)
  val out: MultiOutput[Message]^ = multiOutput[Message](numNodes)
  val log: Output[String]^ = output[String]
  val heartbeatsMissed: State.Of[Int, this.type]^ = state(0)
  val heartbeatsSent: State.Of[Int, this.type]^ = state(0)

  val idle: Mode^ = initialMode
  val backup: Mode^ = mode
  val primary: Mode^ = mode
  val failed: Mode^ = mode
  val prospect: Mode^ = mode

  inMode(idle)
  reaction(startup).effects(backup.reset, primary.reset, log) {
    log.set(s"start node $index")
    if index == numNodes - 1 then primary.reset.set() else backup.reset.set()
  }

  inMode(backup)
  val t: Timer^ = timer(period, period)
  reaction(in).effects(out, prospect.reset, log).writes(heartbeatsMissed) {
    var k = 0
    val present = in.presentChannels
    while k < present.size do
      in.get(present(k)) match
        case Message(Kind.Heartbeat, from) if from != index =>
          log.set(s"heartbeat from $from")
          heartbeatsMissed.set(0)
        case Message(Kind.Reveal, from) if from < index =>
          // Only after a fault: by the semantics, all backups detect a failure at the same tag.
          out.set(from, Message(Kind.Sorry, index))
          prospect.reset.set()
        case _ => ()
      k += 1
  }
  reaction(t).effects(prospect.reset).writes(heartbeatsMissed) {
    if heartbeatsMissed.get > maxMissed then prospect.reset.set()
    heartbeatsMissed.update(_ + 1)
  }

  inMode(primary)
  val heartbeat: Timer^ = timer(Duration.Zero, period)
  reaction(heartbeat).effects(out, failed.reset, log).writes(heartbeatsSent) {
    if heartbeatsSent.get >= primaryFailsAfter then
      log.set(s"primary $index fails")
      failed.reset.set()
    else
      log.set(s"primary $index sends heartbeat")
      var to = 0
      while to < numNodes do
        if to != index then out.set(to, Message(Kind.Heartbeat, index))
        to += 1
    heartbeatsSent.update(_ + 1)
  }

  inMode(prospect)
  val waitForSorry: LogicalAction[Unit]^ = logicalAction[Unit]()
  reaction(reset).effects(out, waitForSorry, log) {
    log.set(s"node $index is a prospect")
    var to = index + 1
    while to < numNodes do
      out.set(to, Message(Kind.Reveal, index))
      to += 1
    // The reveal takes one period to arrive and a sorry one more.
    waitForSorry.schedule((), Duration.nanos(2 * period.toNanos))
  }
  reaction(in).effects(out) {
    var k = 0
    val present = in.presentChannels
    while k < present.size do
      in.get(present(k)) match
        case Message(Kind.Reveal, from) if from < index => out.set(from, Message(Kind.Sorry, index))
        case _                                          => ()
      k += 1
  }
  reaction(waitForSorry).sources(in).effects(backup.reset, primary.reset) {
    val sorry = in.presentChannels.exists(i => in.get(i).kind == Kind.Sorry)
    if sorry then backup.reset.set() else primary.reset.set()
  }
  noMode()

/** `numNodes` nodes, every output channel to every node, each message delayed by one period. */
final class HeartbeatBully(numNodes: Int = 4, period: Duration = 1.sec) extends Reactor:
  val nodes: Bank^ = bank(numNodes)(i => Node(i, numNodes, period))
  connect(nodes.outputs[Node](_.out), interleaved(nodes.inputs[Node](_.in)), after = period)

@main def bullyMain(): Unit = Run.print(Run.fast(HeartbeatBully(), 30.sec))
