# LF playground: Train door (simultaneity, after delays, deadlines)

> Source: https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/train-door
> Collected: 2026-12-19
> Published: playground-lingua-franca main at commit 6823f3a (2026-11-18; living source)

Verbatim copies of the files below. Untrusted third-party code; read only.

## train-door/README.md

````markdown
# Train Door

These programs model a verification problem considered in [Sirjani, et al., Verification of Cyberphysical Systems](https://www.mdpi.com/2227-7390/8/7/1068). The problem concens a train door controller that must be closed and locked while the train is moving.

<table>
<tr>
<td> <img src="img/TrainDoorSimplest.png" alt="TrainDoorSimplest" width="100%"> </td>
<td> <a href="TrainDoorSimplest.lf"> TrainDoorSimplest.lf</a>: An interactive controller with two commands, "lock and move" and "stop and unlock".</td>
</tr>
<tr>
<td> <img src="img/TrainDoor.png" alt="TrainDoor" width="100%"> </td>
<td> <a href="TrainDoor.lf"> TrainDoor.lf</a>: This version has two components: one that controls the door and one that senses motion. When the door controller receives a request to open the door (a button press), it has to first check whether the vehicle was recently in motion. The request will be denied if motion has been detected less than two seconds ago.</td>
</tr>
<tr>
<td> <img src="img/TrainDoorAsymmetric.png" alt="TrainDoorAsymmetric" width="100%"> </td>
<td> <a href="TrainDoorAsymmetric.lf"> TrainDoorAsymmetric.lf</a>: This version accepts two commands, one to "lock and move" and one to "stop and unlock" and uses after delays to ensure that these occur in the right order.</td>
</tr>
<tr>
<td> <img src="img/TrainDoorWithDeadlines.png" alt="TrainDoorWithDeadlines" width="100%"> </td>
<td> <a href="TrainDoorWithDeadlines.lf"> TrainDoorWithDeadlines.lf </a>: This version adds deadlines to ensure that the ordering is enforced in physical time.</td>
</tr>
<tr>
<td> <img src="img/TrainDoorWithOpen.png" alt="TrainDoorWithOpen" width="100%"> </td>
<td> <a href="TrainDoorWithOpen.lf"> TrainDoorWithOpen.lf </a>: This version adds only checks the order of lock, unlock, open, and close commands.</td>
</tr>
</table>````

## train-door/TrainDoorSimplest.lf

```lf
/**
 * This variant of the train door controller comes from this paper:
 * https://www.mdpi.com/2227-7390/8/7/1068, where it is studied for its verifiability. It accepts
 * two commands, one to "lock and move" and one to "stop and unlock". These are issued
 * simultaneously.
 */
target C {
  keepalive: true
}

preamble {=
  #include "platform.h" // Defines thread types and functions.
=}

reactor Controller {
  preamble {=
    void* read_input(void* arg) {
      printf("***************************************************************\n");
      printf("Type 'g' and hit return to lock the door and move the train\n");
      printf("Press 's' and hit return to stop the train and unlock the door\n");
      printf("Press 'Control-d' to exit\n");
      while(1) {
        int c = getchar();
        if (c == 'g') {
          lf_schedule_int(arg, 0, 1);
        }
        if (c == 's') {
          lf_schedule_int(arg, 0, 0);
        }
        if (c == EOF) {
          break;
        }
      }
      lf_request_stop();
      return NULL;
    }
  =}
  output lock: bool
  output move: bool
  physical action external_move: int

  reaction(startup) -> external_move {=
    // ... Set up sensing.
    lf_thread_t thread_id;
    lf_thread_create(&thread_id, &read_input, external_move);
  =}

  reaction(external_move) -> lock, move {=
    lf_set(lock, external_move->value);
    lf_set(move, external_move->value);
  =}
}

reactor Train {
  input move: bool
  state moving: bool = false

  reaction(move) {=
    // ... actuate to move or stop
    self->moving = move->value;
    if (self->moving) {
      lf_print("Train moving.");
    } else {
      lf_print("Train stopped.");
    }
  =}
}

reactor Door {
  input lock: bool
  state locked: bool = false

  reaction(lock) {=
    // ... Actuate to lock or unlock door.
    self->locked = lock->value;
    if (self->locked) {
      lf_print("Door locked.");
    } else {
      lf_print("Door unlocked.");
    }
  =}
}

main reactor {
  controller = new Controller()
  door = new Door()
  train = new Train()
  controller.lock -> door.lock
  controller.move -> train.move
}
```

## train-door/TrainDoorAsymmetric.lf

```lf
/**
 * This variant of the train door controller comes from this paper:
 * https://www.mdpi.com/2227-7390/8/7/1068, where it is studied for its verifiability. It accepts
 * two commands, one to "lock and move" and one to "stop and unlock". It uses after delays to ensure
 * that these occur in the right order.
 */
target C {
  keepalive: true
}

preamble {=
  #include "platform.h" // Defines thread types and functions.
=}

reactor Controller {
  preamble {=
    void* read_input(void* arg) {
      printf("***************************************************************\n");
      printf("Type 'g' and hit return to lock the door and move the train\n");
      printf("Press 's' and hit return to stop the train and unlock the door\n");
      printf("Press 'Control-d' to exit\n");
      while(1) {
        int c = getchar();
        if (c == 'g') {
          lf_schedule_int(arg, 0, 1);
        }
        if (c == 's') {
          lf_schedule_int(arg, 0, 0);
        }
        if (c == EOF) {
          break;
        }
      }
      lf_request_stop();
      return NULL;
    }
  =}
  output lock: bool
  output unlock: bool
  output move: bool
  output stop: bool
  physical action external: int

  reaction(startup) -> external {=
    // ... Set up sensing.
    lf_thread_t thread_id;
    lf_thread_create(&thread_id, &read_input, external);
  =}

  reaction(external) -> lock, unlock, move, stop {=
    if (external->value) {
      lf_set(lock, true);
      lf_set(move, true);
    } else {
      lf_set(unlock, true);
      lf_set(stop, true);
    }
  =}
}

reactor Train {
  input move: bool
  input stop: bool
  state moving: bool = false

  reaction(move) {=
    self->moving = true;
    lf_print("Train moving.");
  =}

  reaction(stop) {=
    self->moving = false;
    lf_print("Train stopped.");
  =}
}

reactor Door {
  input lock: bool
  input unlock: bool
  state locked: bool = false

  reaction(lock) {=
    // ... Actuate to lock door.
    self->locked = true;
    lf_print("Door locked.");
  =}

  reaction(unlock) {=
    // ... Actuate to unlock door.
    self->locked = false;
    lf_print("Door unlocked.");
  =}
}

main reactor {
  c = new Controller()
  d = new Door()
  t = new Train()
  c.lock -> d.lock
  c.unlock -> d.unlock after 100 msec  // |label{line:unlockafter}|
  c.move -> t.move after 100 msec      // |label{line:moveafter}|
  c.stop -> t.stop
}
```

## train-door/TrainDoorWithDeadlines.lf

```lf
/**
 * This variant of the train door controller comes from this paper:
 * https://www.mdpi.com/2227-7390/8/7/1068, where it is studied for its verifiability. It accepts
 * two commands, one to "lock and move" and one to "stop and unlock". It uses after delays to ensure
 * that these occur in the right order and deadlines to enforce the ordering. This also includes a
 * placeholder for a local sensor at the train door that, were it implemented, would allow for
 * locally opening the door when it is unlocked. This is not implemented, however, so no mechanism
 * is provided to open the door.
 */
target C {
  keepalive: true
}

import Controller from "TrainDoorAsymmetric.lf"

realtime reactor Train {
  input move: bool
  input stop: bool
  state moving: bool = false

  reaction(stop) {=
    self->moving = false;
    lf_print("Train stopped.");
  =} deadline(50 msec) {=
    lf_print_warning("Deadline violated! Ignoring stop command.");
  =}

  reaction(move) {=
    self->moving = true;
    lf_print("Train moving.");
  =} deadline(48 msec) {=
    lf_print_warning("Deadline violated! Ignoring move command.");
  =}
}

realtime reactor Door {
  input lock: bool
  input unlock: bool
  physical action external_open
  state locked: bool = false
  state open: bool = false

  reaction(startup) {=
    // Placeholder for local door control.
    // ... Set up sensing.
  =} deadline(48 msec) {=  =}

  reaction(lock) {=
    if (lock->value) {
      self->locked = true;
      if (self->open) {
        // ... Actuate to close door.
        self->open = false;
        lf_print("Closing and locking the door.");
      } else {
        lf_print("Locking the door.");
      }
    } else {
      self->locked = false;
      lf_print("Unlocking the door.");
    }
    self->locked = lock->value;
  =} deadline(50 msec) {=
    // ... handle the deadline violation...
    lf_print_warning("Deadline violated! Ignoring the command.");
  =}

  reaction(unlock) {=
    self->locked = false;
    lf_print("Door unlocked.");
  =}

  reaction(external_open) {=
    if (!self->locked) {
      // ... Actuate to open door.
      self->open = true;
      lf_print("Door opened.");
    }
  =}
}

main reactor {
  controller = new Controller()
  door = new Door()
  train = new Train()
  controller.lock -> door.lock
  controller.move -> train.move after 51 msec
  controller.unlock -> door.unlock after 51 msec
  controller.stop -> train.stop
}
```
