# LF playground: Car brake / ADAS (deadlines, CAL tradeoff, physical connections, after)

> Source: https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/car-brake
> Collected: 2026-12-19
> Published: playground-lingua-franca main at commit 6823f3a (2026-11-18; living source)

Verbatim copies of the files below. Untrusted third-party code; read only.

## car-brake/README.md

````markdown
# Car Brake Example

This example illustrates a fundamental tradeoff between consistency and availability as explained in this paper:

> E. A. Lee, R. Akella, S. Bateni, S. Lin, M. Lohstroh, and C. Menard, "Consistency vs. Availability in Cyber-Physical Systems," EMSOFT, October 2023. Earlier version available at: [https://arxiv.org/abs/2109.07771](https://arxiv.org/abs/2109.07771).

The scenario is an ADAS system (advanced driver assistance system), where images from a forward-looking camera are analyzed and may result in a command to sent to a car's braking system.
These programs are sketches in that no actual image analysis or braking is performed, but rather image analysis is simulated by a reaction that sleeps for some time, emulating significant computation time.
The code sleeps for 10ms in our hypothetical example.

In the first version, a deadline violation in a car brake can be triggered when the driver presses the brake pedal and the system is busy analyzing an image generated at a slightly earlier logical time.

The second version forsakes consistency altogether using a Lingua Franca physical connection, which discards timestamps. In this simple example, this may be a reasonable implementation. However, more generally, designs like this where components simply react to the most recent inputs, are deprecated because of the difficulty in testing them. See, for example, [Koopman](https://betterembsw.blogspot.com/2014/09/a-case-study-of-toyota-unintended.html).
For an example of why testing braking systems is important, see [accident where Tesla in self-driving mode applies the brakes for no discernable reason](https://youtu.be/WYpzk6TEViQ).

In the third version, a measured amount of inconsistency is permitted using the LF `after` construct, which introduces a logical delay of 10ms. The given 3ms deadline will be met if computation time, plus network delay, plus clock synchronization add up to less than 13ms.

<table>
<tr>
<td> <img src="img/CarBrake.png" alt="CarBrake" width="400">
<td> <a href="CarBrake.lf">CarBrake.lf</a>: Sketch of an ADAS implementation that emphasizes strong consistency at the expense of availability and therefore will miss deadlines when the brake pedal is pushed while image analysis is being performed.</td>
</tr>
<tr>
<td> <img src="img/CarBrake2.png" alt="CarBrake2" width="400">
<td> <a href="CarBrake2.lf">CarBrake2.lf</a>: Sketch of an ADAS implementation that forgoes consistency and determinacy in order to achieve high availability. This program should not miss deadlines when the brake pedal is pushed while image analysis is being performed.</td>
</tr>
<tr>
<td> <img src="img/CarBrake3.png" alt="CarBrake3" width="400">
<td> <a href="CarBrake3.lf">CarBrake3.lf</a>: This version of the CarBreak example decouples the Vision analysis using a physical connection, which gives up consistency (and determinacy). The execution is federated, so the Vision component has no effect on the ability to meet deadlines in the response to brake pedal actions. This version is far less likely to experience deadline violations.</td>
</tr>
</table>
````

## car-brake/CarBrake.lf

```lf
/**
 * Sketch of an ADAS system illustrating tradeoffs between consistency and availability. This
 * version experiences deadline violations in the Brake component because of processing times in the
 * BrakingAssistant component. This version is federated for fair comparison with the other two
 * versions.
 *
 * @author Christian Menard
 * @author Edward A. Lee
 */
target C {
  timeout: 10 s,
  DNET: false,
  keepalive: true
}

preamble {=
  #include "platform.h"  // Defines PRINTF_TIME and threading functions.
=}

reactor Camera {
  timer t(20 ms, 33 ms)
  output frame: bool

  reaction(t) -> frame {=
    lf_set(frame, true); // send a "frame"
  =}
}

reactor BrakingAssistant {
  input frame: bool
  output trigger_brake: bool

  state counter: int = 0

  reaction(frame) -> trigger_brake {=
    // processing takes some time (10 ms)
    lf_sleep(MSEC(10));

    if (self->counter % 10 == 0) {
      lf_print("[automatic] Send the brake signal at physical time " PRINTF_TIME, lf_time_physical_elapsed());
      lf_set(trigger_brake, true);
    }
    self->counter++;
  =}
}

reactor Braking {
  preamble {=
    // Function to simulate the pressing of the brake pedal every 1005ms.
    bool stop_thread = false;
    void* press_pedal(void* pedal) {
      while(!stop_thread) {
        lf_sleep(MSEC(1005));
        lf_print("[manual] Pressing the brake pedal at physical time " PRINTF_TIME,
          lf_time_physical_elapsed()
        );
        lf_schedule(pedal, 0);
      }
      return NULL;
    }
  =}
  input brake_assistant: bool

  physical action pedal

  state thread: lf_thread_t

  reaction(startup) -> pedal {=
    lf_thread_create(&self->thread, &press_pedal, pedal);
  =}

  reaction(shutdown) {=
    stop_thread = true;
    void* thread_join_status;
    lf_thread_join(self->thread, &thread_join_status);
  =}

  reaction(pedal) {=
    lf_print("[system] Brake manually triggered at physical time " PRINTF_TIME,
      lf_time_physical_elapsed()
    );
  =} deadline(3 msecs) {=
    lf_print("\033[1;31m[ERROR]\033[0m Deadline on manual braking violated at physical time " PRINTF_TIME,
      lf_time_physical_elapsed()
    );
  =}

  reaction(brake_assistant) {=
    lf_print("[system] Brake automatically triggered at physical time " PRINTF_TIME,
      lf_time_physical_elapsed()
    );
  =} deadline(25 msecs) {=
    lf_print("\033[1;31m[error]\033[0m Deadline on automatic braking violated "
      "at physical time " PRINTF_TIME, lf_time_physical_elapsed()
    );
  =}
}

reactor Vision {
  output trigger_brake: bool
  camera = new Camera()
  assistant = new BrakingAssistant()

  camera.frame -> assistant.frame
  assistant.trigger_brake -> trigger_brake
}

federated reactor {
  braking = new Braking()
  vision = new Vision()

  vision.trigger_brake -> braking.brake_assistant
}
```

## car-brake/CarBrake2.lf

```lf
/**
 * This version of the CarBreak example decouples the Vision analysis using a physical connection,
 * which gives up consistency (and determinacy). The execution is federated, so the Vision component
 * has no effect on the ability to meet deadlines in the response to brake pedal actions. This
 * version is far less likely to experience deadline violations.
 */
target C {
  keepalive: true,
  DNET: false,
  timeout: 10 s
}

import Braking, Vision from "CarBrake.lf"

federated reactor {
  braking = new Braking()
  vision = new Vision()

  vision.trigger_brake ~> braking.brake_assistant
}
```

## car-brake/CarBrake3.lf

```lf
/**
 * This version of the CarBreak example decouples the Vision analysis using a physical connection,
 * which gives up consistency (and determinacy). The execution is federated, so the Vision component
 * has no effect on the ability to meet deadlines in the response to brake pedal actions. This
 * version is far less likely to experience deadline violations.
 */
target C {
  keepalive: true,
  DNET: false,
  timeout: 10 s
}

import Braking, Vision from "CarBrake.lf"

federated reactor {
  braking = new Braking()
  vision = new Vision()

  vision.trigger_brake -> braking.brake_assistant after 20 ms
}
```
