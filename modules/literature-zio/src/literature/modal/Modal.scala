package literature.modal

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/* LF handbook, "Modal Models", timing example; executable form: lfc test
 * `test/C/src/modal_models/ModalActions.lf`. Schulz-Rosengarten et al., "Modal Reactors", 2023. */

/** Two modes with the same timer-and-action pattern. `One -> Two` is a reset transition, `Two ->
  * One` a history transition: the local time of a mode stops while it is inactive.
  */
final class Modal extends Stateless:
  val next: Input[Boolean] = Input[Boolean]
  val log: Output[String] = Output[String]

  val one: Mode[S] = Mode[S](initial = true)
  val two: Mode[S] = Mode[S]()

  val t1: Timer = Timer(Duration.Zero, 750.ms, mode = Some(one))
  val delay1: Action[Unit] = LogicalAction[Unit](minDelay = 500.ms, mode = Some(one))
  val t2: Timer = Timer(Duration.Zero, 750.ms, mode = Some(two))
  val delay2: Action[Unit] = LogicalAction[Unit](minDelay = 500.ms, mode = Some(two))

  override def inputs = Vector(next)
  override def outputs = Vector(log)
  override def modes = Vector(one, two)
  override def timers = Vector(t1, t2)
  override def actions = Vector(delay1, delay2)
  override def reactions = Vector(
    // Mode One.
    Reaction[S].on(t1).effects(delay1, log).inMode(one) { (s, _) =>
      (s, delay1.scheduled(()) ++ (log := "a1 scheduled"))
    },
    Reaction[S].on(delay1).effects(log).inMode(one) { (s, _) =>
      (s, log := "a1 executed")
    },
    Reaction[S].on(next).effects(two.reset, log).inMode(one) { (s, _) =>
      (s, (log := "switch to Two (reset)") ++ two.reset.effect)
    },
    // Mode Two.
    Reaction[S].on(t2).effects(delay2, log).inMode(two) { (s, _) =>
      (s, delay2.scheduled(()) ++ (log := "a2 scheduled"))
    },
    Reaction[S].on(delay2).effects(log).inMode(two) { (s, _) =>
      (s, log := "a2 executed")
    },
    Reaction[S].on(next).effects(one.history, log).inMode(two) { (s, _) =>
      (s, (log := "switch to One (history)") ++ one.history.effect)
    }
  )

/** Switches the mode of [[Modal]] every second. */
final class ModalActions extends Stateless:
  val stepper: Timer = Timer(1.sec, 1.sec)
  val modalR: Modal = Modal()
  val modal: Child.One[Modal] = Child(modalR)

  override def timers = Vector(stepper)
  override def children = Vector(modal)
  override def reactions = Vector(
    Reaction[S].on(stepper).effects(modalR.next)((s, _) => (s, modalR.next := true))
  )
