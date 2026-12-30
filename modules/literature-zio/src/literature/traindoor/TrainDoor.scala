package literature.traindoor

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/* LF playground `train-door/` (TrainDoorSimplest.lf, TrainDoorWithDeadlines.lf); Sirjani, Lee and
 * Khamespanah, "Verification of Cyberphysical Systems", Mathematics 8(7), 2020. */

/** Operator commands: go (lock the door, then move) or stop (stop, then unlock the door). */
enum Command derives CanEqual:
  case Go, Stop

// The simplest controller: one command sets both outputs at the same tag.

final class SimpleController extends Stateless:
  val command: Action[Command] = PhysicalAction[Command]()
  val lock: Output[Boolean] = Output[Boolean]
  val move: Output[Boolean] = Output[Boolean]

  override def actions = Vector(command)
  override def outputs = Vector(lock, move)
  override def reactions = Vector(
    Reaction[S].on(command).effects(lock, move) { (s, v) =>
      val go = v.get(command) == Command.Go
      (s, (lock := go) ++ (move := go))
    }
  )

final class SimpleTrain extends Stateless:
  val move: Input[Boolean] = Input[Boolean]
  val log: Output[String] = Output[String]

  override def inputs = Vector(move)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(move).effects(log) { (s, v) =>
      (s, log := (if v.get(move) then "Train moving." else "Train stopped."))
    }
  )

final class SimpleDoor extends Stateless:
  val lock: Input[Boolean] = Input[Boolean]
  val log: Output[String] = Output[String]

  override def inputs = Vector(lock)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(lock).effects(log) { (s, v) =>
      (s, log := (if v.get(lock) then "Door locked." else "Door unlocked."))
    }
  )

/** Door and train react at the same tag: logically simultaneous, physically in any order. */
final class TrainDoorSimplest extends Stateless:
  val controllerR: SimpleController = SimpleController()
  val controller: Child.One[SimpleController] = Child(controllerR)
  val doorR: SimpleDoor = SimpleDoor()
  val door: Child.One[SimpleDoor] = Child(doorR)
  val trainR: SimpleTrain = SimpleTrain()
  val train: Child.One[SimpleTrain] = Child(trainR)

  override def children = Vector(controller, door, train)
  override def connections = Vector(
    controllerR.lock ~> doorR.lock,
    controllerR.move ~> trainR.move
  )

// With `after` delays and deadlines: the order is logical, and enforced in physical time.

final class Controller extends Stateless:
  val command: Action[Command] = PhysicalAction[Command]()
  val lock: Output[Boolean] = Output[Boolean]
  val unlock: Output[Boolean] = Output[Boolean]
  val move: Output[Boolean] = Output[Boolean]
  val stop: Output[Boolean] = Output[Boolean]

  override def actions = Vector(command)
  override def outputs = Vector(lock, unlock, move, stop)
  override def reactions = Vector(
    Reaction[S].on(command).effects(lock, unlock, move, stop) { (s, v) =>
      v.get(command) match
        case Command.Go   => (s, (lock := true) ++ (move := true))
        case Command.Stop => (s, (unlock := true) ++ (stop := true))
    }
  )

final class Train extends Reactor:
  type S <: Rec { val moving: Boolean; def withMoving(m: Boolean): S }
  def initial: S = Rec.of[S](moving = false)

  val move: Input[Boolean] = Input[Boolean]
  val stop: Input[Boolean] = Input[Boolean]
  val log: Output[String] = Output[String]

  override def inputs = Vector(move, stop)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S]
      .on(stop)
      .effects(log)
      .deadline(50.ms)((s, _) => (s, log := "Deadline violated! Ignoring stop command."))((s, _) =>
        (s.withMoving(false), log := "Train stopped.")
      ),
    Reaction[S]
      .on(move)
      .effects(log)
      .deadline(48.ms)((s, _) => (s, log := "Deadline violated! Ignoring move command."))((s, _) =>
        (s.withMoving(true), log := "Train moving.")
      )
  )

final class Door extends Reactor:
  type S <: Rec { val locked: Boolean; def withLocked(l: Boolean): S }
  def initial: S = Rec.of[S](locked = false)

  val lock: Input[Boolean] = Input[Boolean]
  val unlock: Input[Boolean] = Input[Boolean]
  val log: Output[String] = Output[String]

  override def inputs = Vector(lock, unlock)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S]
      .on(lock)
      .effects(log)
      .deadline(50.ms)((s, _) => (s, log := "Deadline violated! Ignoring the command."))((s, _) =>
        (s.withLocked(true), log := "Locking the door.")
      ),
    Reaction[S].on(unlock).effects(log)((s, _) => (s.withLocked(false), log := "Door unlocked."))
  )

/** Lock now, move 51 ms later; stop now, unlock 51 ms later. The 50 ms deadline on locking and
  * stopping means they are done in physical time before the delayed command starts.
  */
final class TrainDoorWithDeadlines extends Stateless:
  val controllerR: Controller = Controller()
  val controller: Child.One[Controller] = Child(controllerR)
  val doorR: Door = Door()
  val door: Child.One[Door] = Child(doorR)
  val trainR: Train = Train()
  val train: Child.One[Train] = Child(trainR)

  override def children = Vector(controller, door, train)
  override def connections = Vector(
    controllerR.lock ~> doorR.lock,
    (controllerR.move ~> trainR.move).after(51.ms),
    (controllerR.unlock ~> doorR.unlock).after(51.ms),
    controllerR.stop ~> trainR.stop
  )
