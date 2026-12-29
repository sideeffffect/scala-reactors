package literature.bully

import literature.Run
import reactors.*

/* LF playground `leader-election/HeartbeatBully.lf` (Edward A. Lee, Marjan Sirjani): leader
 * election with heartbeats and the bully algorithm (Garcia-Molina, 1982). */

enum Kind:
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

  val in = MultiPort.input[Message](numNodes)
  val out = MultiPort.output[Message](numNodes)
  val log = Output[String]

  val idle = Mode[S](initial = true)
  val backup = Mode[S]()
  val primary = Mode[S]()
  val failed = Mode[S]()
  val prospect = Mode[S]()

  val t = Timer(period, period, mode = Some(backup))
  val heartbeat = Timer(Duration.Zero, period, mode = Some(primary))
  val waitForSorry = LogicalAction[Unit](mode = Some(prospect))

  private def send(to: Int, kind: Kind): Effects = out(to) := Message(kind, index)

  /** The messages of the present channels, by channel. */
  private def received(v: View): Vector[Message] = v.values(in).flatten

  override def inputs = Vector(in)
  override def outputs = Vector(out, log)
  override def modes = Vector(idle, backup, primary, failed, prospect)
  override def timers = Vector(t, heartbeat)
  override def actions = Vector(waitForSorry)
  override def reactions = Vector(
    Reaction(
      on = Vector(startup),
      effects = Vector(backup.reset, primary.reset, log),
      mode = Some(idle)
    ) { (s, _) =>
      val next = if index == numNodes - 1 then primary else backup
      (s, (log := s"start node $index") ++ next.reset.effect)
    },
    Reaction(on = Vector(in), effects = Vector(out, prospect.reset, log), mode = Some(backup)) {
      (s, v) =>
        received(v).filter(_.id != index).foldLeft((s, Effects.none)) {
          case ((s, e), Message(Kind.Heartbeat, from)) =>
            (s.withHeartbeatsMissed(0), e ++ (log := s"heartbeat from $from"))
          case ((s, e), Message(Kind.Reveal, from)) if from < index =>
            // Only after a fault: by the semantics, all backups detect a failure at the same tag.
            (s, e ++ send(from, Kind.Sorry) ++ prospect.reset.effect)
          case (acc, _) => acc
        }
    },
    Reaction(on = Vector(t), effects = Vector(prospect.reset), mode = Some(backup)) { (s, _) =>
      (
        s.withHeartbeatsMissed(s.heartbeatsMissed + 1),
        Effects.when(s.heartbeatsMissed > maxMissed)(prospect.reset.effect)
      )
    },
    Reaction(
      on = Vector(heartbeat),
      effects = Vector(out, failed.reset, log),
      mode = Some(primary)
    ) { (s, _) =>
      val effects =
        if s.heartbeatsSent >= primaryFailsAfter then
          (log := s"primary $index fails") ++ failed.reset.effect
        else
          (log := s"primary $index sends heartbeat") ++
            Effects.all((0 until numNodes).filter(_ != index).map(send(_, Kind.Heartbeat)))
      (s.withHeartbeatsSent(s.heartbeatsSent + 1), effects)
    },
    Reaction(on = Vector(reset), effects = Vector(out, waitForSorry, log), mode = Some(prospect)) {
      (s, _) =>
        (
          s,
          (log := s"node $index is a prospect") ++
            Effects.all((index + 1 until numNodes).map(send(_, Kind.Reveal))) ++
            // The reveal takes one period to arrive and a sorry one more.
            waitForSorry.scheduled((), Duration.nanos(2 * period.toNanos))
        )
    },
    Reaction(on = Vector(in), effects = Vector(out), mode = Some(prospect)) { (s, v) =>
      val sorries = received(v).collect {
        case Message(Kind.Reveal, from) if from < index => send(from, Kind.Sorry)
      }
      (s, Effects.all(sorries))
    },
    Reaction(
      on = Vector(waitForSorry),
      uses = Vector(in),
      effects = Vector(backup.reset, primary.reset),
      mode = Some(prospect)
    ) { (s, v) =>
      val sorry = received(v).exists(_.kind == Kind.Sorry)
      (s, (if sorry then backup else primary).reset.effect)
    }
  )

/** `numNodes` nodes, every output channel to every node, each message delayed by one period. */
final class HeartbeatBully(numNodes: Int = 4, period: Duration = 1.sec) extends Stateless:
  val nodes = Bank(numNodes)(i => Node(i, numNodes, period))

  override def children = Vector(nodes)
  override def connections = Vector(
    (nodes.ports(_.out) ~> interleaved(nodes.ports(_.in))).after(period)
  )

@main def bullyMain(): Unit = Run.print(Run.fast(HeartbeatBully(), 30.sec))
