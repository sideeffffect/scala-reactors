package literature.traindoor

import literature.Run
import reactors.*

/* LF playground `train-door/` (TrainDoorSimplest.lf, TrainDoorWithDeadlines.lf); Sirjani, Lee and
 * Khamespanah, "Verification of Cyberphysical Systems", Mathematics 8(7), 2020. */

/** Operator commands: go (lock the door, then move) or stop (stop, then unlock the door). */
enum Command:
  case Go, Stop

// The simplest controller: one command sets both outputs at the same tag.

final class SimpleController extends Stateless:
  val command = PhysicalAction[Command]()
  val lock = Output[Boolean]
  val move = Output[Boolean]

  override def actions = Vector(command)
  override def outputs = Vector(lock, move)
  override def reactions = Vector(
    Reaction(on = Vector(command), effects = Vector(lock, move)) { (s, v) =>
      val go = v.get(command) == Command.Go
      (s, (lock := go) ++ (move := go))
    }
  )

final class SimpleTrain extends Stateless:
  val move = Input[Boolean]
  val log = Output[String]

  override def inputs = Vector(move)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction(on = Vector(move), effects = Vector(log)) { (s, v) =>
      (s, log := (if v.get(move) then "Train moving." else "Train stopped."))
    }
  )

final class SimpleDoor extends Stateless:
  val lock = Input[Boolean]
  val log = Output[String]

  override def inputs = Vector(lock)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction(on = Vector(lock), effects = Vector(log)) { (s, v) =>
      (s, log := (if v.get(lock) then "Door locked." else "Door unlocked."))
    }
  )

/** Door and train react at the same tag: logically simultaneous, physically in any order. */
final class TrainDoorSimplest extends Stateless:
  val controller = Child(SimpleController())
  val door = Child(SimpleDoor())
  val train = Child(SimpleTrain())

  override def children = Vector(controller, door, train)
  override def connections = Vector(
    controller(_.lock) ~> door(_.lock),
    controller(_.move) ~> train(_.move)
  )

// With `after` delays and deadlines: the order is logical, and enforced in physical time.

final class Controller extends Stateless:
  val command = PhysicalAction[Command]()
  val lock = Output[Boolean]
  val unlock = Output[Boolean]
  val move = Output[Boolean]
  val stop = Output[Boolean]

  override def actions = Vector(command)
  override def outputs = Vector(lock, unlock, move, stop)
  override def reactions = Vector(
    Reaction(on = Vector(command), effects = Vector(lock, unlock, move, stop)) { (s, v) =>
      v.get(command) match
        case Command.Go   => (s, (lock := true) ++ (move := true))
        case Command.Stop => (s, (unlock := true) ++ (stop := true))
    }
  )

final class Train extends Reactor:
  type S <: Rec { val moving: Boolean; def withMoving(m: Boolean): S }
  def initial: S = Rec.of[S](moving = false)

  val move = Input[Boolean]
  val stop = Input[Boolean]
  val log = Output[String]

  override def inputs = Vector(move, stop)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S](on = Vector(stop), effects = Vector(log))((s, _) =>
      (s.withMoving(false), log := "Train stopped.")
    ).deadline(50.ms)((s, _) => (s, log := "Deadline violated! Ignoring stop command.")),
    Reaction[S](on = Vector(move), effects = Vector(log))((s, _) =>
      (s.withMoving(true), log := "Train moving.")
    ).deadline(48.ms)((s, _) => (s, log := "Deadline violated! Ignoring move command."))
  )

final class Door extends Reactor:
  type S <: Rec { val locked: Boolean; def withLocked(l: Boolean): S }
  def initial: S = Rec.of[S](locked = false)

  val lock = Input[Boolean]
  val unlock = Input[Boolean]
  val log = Output[String]

  override def inputs = Vector(lock, unlock)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S](on = Vector(lock), effects = Vector(log))((s, _) =>
      (s.withLocked(true), log := "Locking the door.")
    ).deadline(50.ms)((s, _) => (s, log := "Deadline violated! Ignoring the command.")),
    Reaction[S](on = Vector(unlock), effects = Vector(log))((s, _) =>
      (s.withLocked(false), log := "Door unlocked.")
    )
  )

/** Lock now, move 51 ms later; stop now, unlock 51 ms later. The 50 ms deadline on locking and
  * stopping means they are done in physical time before the delayed command starts.
  */
final class TrainDoorWithDeadlines extends Stateless:
  val controller = Child(Controller())
  val door = Child(Door())
  val train = Child(Train())

  override def children = Vector(controller, door, train)
  override def connections = Vector(
    controller(_.lock) ~> door(_.lock),
    (controller(_.move) ~> train(_.move)).after(51.ms),
    (controller(_.unlock) ~> door(_.unlock)).after(51.ms),
    controller(_.stop) ~> train(_.stop)
  )

@main def trainDoorMain(): Unit =
  val main = TrainDoorWithDeadlines()
  println("Type g and Enter to lock and go, s and Enter to stop and unlock, Control-D to quit.")
  val r = Run.interactive(main, 10.minutes) { run =>
    Iterator.continually(Option(scala.io.StdIn.readLine())).takeWhile(_.isDefined).flatten.foreach {
      case "g" => run.schedule(main.controller(_.command), Command.Go)
      case "s" => run.schedule(main.controller(_.command), Command.Stop)
      case _   => ()
    }
    run.stop()
  }
  Run.print(r)
