package literature.bully

import language.experimental.captureChecking
import language.experimental.safe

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
  type S <: Rec {
    val heartbeatsMissed: Int; def withHeartbeatsMissed(n: Int): S
    val heartbeatsSent: Int; def withHeartbeatsSent(n: Int): S
  }
  def initial: S = Rec.of[S](heartbeatsMissed = 0, heartbeatsSent = 0)

  val in: MultiPort[Message] = MultiPort.input[Message](numNodes)
  val out: MultiPort[Message] = MultiPort.output[Message](numNodes)
  val log: Output[String] = Output[String]

  val idle: Mode[S] = Mode[S](initial = true)
  val backup: Mode[S] = Mode[S]()
  val primary: Mode[S] = Mode[S]()
  val failed: Mode[S] = Mode[S]()
  val prospect: Mode[S] = Mode[S]()

  val t: Timer = Timer(period, period, mode = Some(backup))
  val heartbeat: Timer = Timer(Duration.Zero, period, mode = Some(primary))
  val waitForSorry: Action[Unit] = LogicalAction[Unit](mode = Some(prospect))

  override def inputs = Vector(in)
  override def outputs = Vector(out, log)
  override def modes = Vector(idle, backup, primary, failed, prospect)
  override def timers = Vector(t, heartbeat)
  override def actions = Vector(waitForSorry)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(backup.reset, primary.reset, log).inMode(idle) { (s, _) =>
      val next = if index == numNodes - 1 then primary.reset.effect else backup.reset.effect
      (s, (log := s"start node $index") ++ next)
    },
    Reaction[S].on(in).effects(out, prospect.reset, log).inMode(backup) {
      (s, v) =>
        Node.received(v, in).filter(_.id != index).foldLeft[(S, Effects^{out, prospect.reset, log})]((s, Effects.none)) {
          case ((s, e), Message(Kind.Heartbeat, from)) =>
            (s.withHeartbeatsMissed(0), e ++ (log := s"heartbeat from $from"))
          case ((s, e), Message(Kind.Reveal, from)) if from < index =>
            // Only after a fault: by the semantics, all backups detect a failure at the same tag.
            (s, e ++ Node.send(out, from, Kind.Sorry, index) ++ prospect.reset.effect)
          case (acc, _) => acc
        }
    },
    Reaction[S].on(t).effects(prospect.reset).inMode(backup).state[Node.Missed] { (s, _) =>
      (
        s.withHeartbeatsMissed(s.heartbeatsMissed + 1),
        Effects.when(s.heartbeatsMissed > maxMissed)(prospect.reset.effect)
      )
    },
    Reaction[S].on(heartbeat).effects(out, failed.reset, log).inMode(primary).state[Node.Sent] {
      (s, _) =>
      val effects =
        if s.heartbeatsSent >= primaryFailsAfter then
          (log := s"primary $index fails") ++ failed.reset.effect
        else
          (log := s"primary $index sends heartbeat") ++
            Effects.all((0 until numNodes).filter(_ != index).map(Node.send(out, _, Kind.Heartbeat, index)))
      (s.withHeartbeatsSent(s.heartbeatsSent + 1), effects)
    },
    Reaction[S].on(reset).effects(out, waitForSorry, log).inMode(prospect) {
      (s, _) =>
        (
          s,
          (log := s"node $index is a prospect") ++
            Effects.all((index + 1 until numNodes).map(Node.send(out, _, Kind.Reveal, index))) ++
            // The reveal takes one period to arrive and a sorry one more.
            waitForSorry.scheduled((), Duration.nanos(2 * period.toNanos))
        )
    },
    Reaction[S].on(in).effects(out).inMode(prospect) { (s, v) =>
      val sorries = Node.received(v, in).collect[Effects^{out}] {
        case Message(Kind.Reveal, from) if from < index => Node.send(out, from, Kind.Sorry, index)
      }
      (s, Effects.all[{out}](sorries))
    },
    Reaction[S].on(waitForSorry).uses(in).effects(backup.reset, primary.reset).inMode(prospect) {
      (s, v) =>
      val sorry = Node.received(v, in).exists(_.kind == Kind.Sorry)
      (s, if sorry then backup.reset.effect else primary.reset.effect)
    }
  )

object Node:
  // Footprints: a backup counts missed heartbeats, the primary counts sent ones.
  type Missed[S] = Rec { val heartbeatsMissed: Int; def withHeartbeatsMissed(n: Int): S }
  type Sent[S] = Rec { val heartbeatsSent: Int; def withHeartbeatsSent(n: Int): S }

  /** Sends `kind` from node `index` on channel `to`. */
  def send(out: MultiPort[Message]^, to: Int, kind: Kind, index: Int): Effects^{out} =
    out(to) := Message(kind, index)

  /** The messages of the present channels. */
  def received(v: View, in: MultiPort[Message]^): Vector[Message] = v.values(in).flatten

/** `numNodes` nodes, every output channel to every node, each message delayed by one period. */
final class HeartbeatBully(numNodes: Int = 4, period: Duration = 1.sec) extends Stateless:
  val nodes: Bank[Node] = Bank(numNodes)(i => Node(i, numNodes, period))

  override def children = Vector(nodes)
  override def connections = Vector(
    (nodes.ports(_.out) ~> interleaved(nodes.ports(_.in))).after(period)
  )
