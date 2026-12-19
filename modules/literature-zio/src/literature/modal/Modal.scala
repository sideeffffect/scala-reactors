package literature.modal

import literature.Run
import reactors.*

/* LF handbook, "Modal Models", timing example; executable form: lfc test
 * `test/C/src/modal_models/ModalActions.lf`. Schulz-Rosengarten et al., "Modal Reactors", 2023. */

/** Two modes with the same timer-and-action pattern. `One -> Two` is a reset transition, `Two ->
  * One` a history transition: the local time of a mode stops while it is inactive.
  */
final class Modal extends Reactor:
  val next = input[Boolean]
  val log = output[String]

  val one = initialMode
  val two = mode

  inMode(one) {
    val t1 = timer(Duration.Zero, 750.ms)
    val delay1 = logicalAction[Unit](minDelay = 500.ms)
    reaction(t1).effects(delay1, log) {
      delay1.schedule(())
      log.set("a1 scheduled")
    }
    reaction(delay1).effects(log)(log.set("a1 executed"))
    reaction(next).effects(two.reset, log) {
      log.set("switch to Two (reset)")
      setMode(two)
    }
  }

  inMode(two) {
    val t2 = timer(Duration.Zero, 750.ms)
    val delay2 = logicalAction[Unit](minDelay = 500.ms)
    reaction(t2).effects(delay2, log) {
      delay2.schedule(())
      log.set("a2 scheduled")
    }
    reaction(delay2).effects(log)(log.set("a2 executed"))
    reaction(next).effects(one.history, log) {
      log.set("switch to One (history)")
      setMode(one)
    }
  }

/** Switches the mode of [[Modal]] every second. */
final class ModalActions extends Reactor:
  val stepper = timer(1.sec, 1.sec)
  val modal = child(Modal())
  reaction(stepper).effects(modal.next)(modal.next.set(true))

@main def modalMain(): Unit = Run.print(Run.fast(ModalActions(), 4.sec))
