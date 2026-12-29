package literature.modal

import literature.Run
import reactors.*

/* LF handbook, "Modal Models", timing example; executable form: lfc test
 * `test/C/src/modal_models/ModalActions.lf`. Schulz-Rosengarten et al., "Modal Reactors", 2023. */

/** Two modes with the same timer-and-action pattern. `One -> Two` is a reset transition, `Two ->
  * One` a history transition: the local time of a mode stops while it is inactive.
  */
final class Modal extends Stateless:
  val next = Input[Boolean]
  val log = Output[String]

  val one = Mode[S](initial = true)
  val two = Mode[S]()

  val t1 = Timer(Duration.Zero, 750.ms, mode = Some(one))
  val delay1 = LogicalAction[Unit](minDelay = 500.ms, mode = Some(one))
  val t2 = Timer(Duration.Zero, 750.ms, mode = Some(two))
  val delay2 = LogicalAction[Unit](minDelay = 500.ms, mode = Some(two))

  override def inputs = Vector(next)
  override def outputs = Vector(log)
  override def modes = Vector(one, two)
  override def timers = Vector(t1, t2)
  override def actions = Vector(delay1, delay2)
  override def reactions = Vector(
    // Mode One.
    Reaction(on = Vector(t1), effects = Vector(delay1, log), mode = Some(one)) { (s, _) =>
      (s, delay1.scheduled(()) ++ (log := "a1 scheduled"))
    },
    Reaction(on = Vector(delay1), effects = Vector(log), mode = Some(one)) { (s, _) =>
      (s, log := "a1 executed")
    },
    Reaction(on = Vector(next), effects = Vector(two.reset, log), mode = Some(one)) { (s, _) =>
      (s, (log := "switch to Two (reset)") ++ two.reset.effect)
    },
    // Mode Two.
    Reaction(on = Vector(t2), effects = Vector(delay2, log), mode = Some(two)) { (s, _) =>
      (s, delay2.scheduled(()) ++ (log := "a2 scheduled"))
    },
    Reaction(on = Vector(delay2), effects = Vector(log), mode = Some(two)) { (s, _) =>
      (s, log := "a2 executed")
    },
    Reaction(on = Vector(next), effects = Vector(one.history, log), mode = Some(two)) { (s, _) =>
      (s, (log := "switch to One (history)") ++ one.history.effect)
    }
  )

/** Switches the mode of [[Modal]] every second. */
final class ModalActions extends Stateless:
  val stepper = Timer(1.sec, 1.sec)
  val modal = Child(Modal())

  override def timers = Vector(stepper)
  override def children = Vector(modal)
  override def reactions = Vector(
    Reaction(on = Vector(stepper), effects = Vector(modal(_.next)))((s, _) =>
      (s, modal(_.next) := true)
    )
  )

@main def modalMain(): Unit = Run.print(Run.fast(ModalActions(), 4.sec))
