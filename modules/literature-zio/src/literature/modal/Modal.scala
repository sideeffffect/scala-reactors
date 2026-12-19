package literature.modal

import language.experimental.captureChecking

import literature.Run
import reactors.cap.*

/* LF handbook, "Modal Models", timing example; executable form: lfc test
 * `test/C/src/modal_models/ModalActions.lf`. Schulz-Rosengarten et al., "Modal Reactors", 2023. */

/** Two modes with the same timer-and-action pattern. `One -> Two` is a reset transition, `Two ->
  * One` a history transition: the local time of a mode stops while it is inactive.
  */
final class Modal extends Reactor:
  val next: Input[Boolean]^ = input[Boolean]
  val log: Output[String]^ = output[String]

  val one: Mode^ = initialMode
  val two: Mode^ = mode

  inMode(one)
  val t1: Timer^ = timer(Duration.Zero, 750.ms)
  val delay1: LogicalAction[Unit]^ = logicalAction[Unit](minDelay = 500.ms)
  reaction(t1).effects(delay1, log) {
    delay1.schedule(())
    log.set("a1 scheduled")
  }
  reaction(delay1).effects(log)(log.set("a1 executed"))
  reaction(next).effects(two.reset, log) {
    log.set("switch to Two (reset)")
    two.reset.set()
  }

  inMode(two)
  val t2: Timer^ = timer(Duration.Zero, 750.ms)
  val delay2: LogicalAction[Unit]^ = logicalAction[Unit](minDelay = 500.ms)
  reaction(t2).effects(delay2, log) {
    delay2.schedule(())
    log.set("a2 scheduled")
  }
  reaction(delay2).effects(log)(log.set("a2 executed"))
  reaction(next).effects(one.history, log) {
    log.set("switch to One (history)")
    one.history.set()
  }
  noMode()

/** Switches the mode of [[Modal]] every second. */
final class ModalActions extends Reactor:
  val stepper: Timer^ = timer(1.sec, 1.sec)
  val modal: Modal^ = child(Modal())
  reaction(stepper).effects(modal.next)(modal.next.set(true))

@main def modalMain(): Unit = Run.print(Run.fast(ModalActions(), 4.sec))
