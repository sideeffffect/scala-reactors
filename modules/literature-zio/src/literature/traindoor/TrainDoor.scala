package literature.traindoor

import literature.Run
import reactors.*

/* LF playground `train-door/` (TrainDoorSimplest.lf, TrainDoorWithDeadlines.lf); Sirjani, Lee and
 * Khamespanah, "Verification of Cyberphysical Systems", Mathematics 8(7), 2020. */

/** Operator commands: go (lock the door, then move) or stop (stop, then unlock the door). */
enum Command derives CanEqual:
  case Go, Stop

// The simplest controller: one command sets both outputs at the same tag.

final class SimpleController extends Reactor:
  val command = physicalAction[Command]()
  val lock = output[Boolean]
  val move = output[Boolean]
  reaction(command).effects(lock, move) {
    val go = command.get == Command.Go
    lock.set(go)
    move.set(go)
  }

final class SimpleTrain extends Reactor:
  val move = input[Boolean]
  val log = output[String]
  reaction(move).effects(log)(log.set(if move.get then "Train moving." else "Train stopped."))

final class SimpleDoor extends Reactor:
  val lock = input[Boolean]
  val log = output[String]
  reaction(lock).effects(log)(log.set(if lock.get then "Door locked." else "Door unlocked."))

/** Door and train react at the same tag: logically simultaneous, physically in any order. */
final class TrainDoorSimplest extends Reactor:
  val controller = child(SimpleController())
  val door = child(SimpleDoor())
  val train = child(SimpleTrain())
  connect(controller.lock, door.lock)
  connect(controller.move, train.move)

// With `after` delays and deadlines: the order is logical, and enforced in physical time.

final class Controller extends Reactor:
  val command = physicalAction[Command]()
  val lock = output[Boolean]
  val unlock = output[Boolean]
  val move = output[Boolean]
  val stop = output[Boolean]
  reaction(command).effects(lock, unlock, move, stop) {
    command.get match
      case Command.Go =>
        lock.set(true)
        move.set(true)
      case Command.Stop =>
        unlock.set(true)
        stop.set(true)
  }

final class Train extends Reactor:
  val move = input[Boolean]
  val stop = input[Boolean]
  val log = output[String]
  val moving = state(false)
  reaction(stop)
    .effects(log) {
      moving.set(false)
      log.set("Train stopped.")
    }
    .deadline(50.ms)(log.set("Deadline violated! Ignoring stop command."))
  reaction(move)
    .effects(log) {
      moving.set(true)
      log.set("Train moving.")
    }
    .deadline(48.ms)(log.set("Deadline violated! Ignoring move command."))

final class Door extends Reactor:
  val lock = input[Boolean]
  val unlock = input[Boolean]
  val log = output[String]
  val locked = state(false)
  reaction(lock)
    .effects(log) {
      locked.set(true)
      log.set("Locking the door.")
    }
    .deadline(50.ms)(log.set("Deadline violated! Ignoring the command."))
  reaction(unlock).effects(log) {
    locked.set(false)
    log.set("Door unlocked.")
  }

/** Lock now, move 51 ms later; stop now, unlock 51 ms later. The 50 ms deadline on locking and
  * stopping means they are done in physical time before the delayed command starts.
  */
final class TrainDoorWithDeadlines extends Reactor:
  val controller = child(Controller())
  val door = child(Door())
  val train = child(Train())
  connect(controller.lock, door.lock)
  connect(controller.move, train.move, after = 51.ms)
  connect(controller.unlock, door.unlock, after = 51.ms)
  connect(controller.stop, train.stop)

@main def trainDoorMain(): Unit =
  val main = TrainDoorWithDeadlines()
  println("Type g and Enter to lock and go, s and Enter to stop and unlock, Control-D to quit.")
  val r = Run.interactive(main, 10.minutes) { run =>
    Iterator.continually(scala.io.StdIn.readLine()).takeWhile(_ != null).foreach {
      case "g" => run.schedule(main.controller.command, Command.Go)
      case "s" => run.schedule(main.controller.command, Command.Stop)
      case _   => ()
    }
    run.stop()
  }
  Run.print(r)
