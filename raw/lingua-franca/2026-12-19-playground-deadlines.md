# LF playground: Deadlines (Deadline, PeriodicDeadline)

> Source: https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/deadlines
> Collected: 2026-12-19
> Published: playground-lingua-franca main at commit 6823f3a (2026-11-18; living source)

Verbatim copies of the files below. Untrusted third-party code; read only.

## deadlines/README.md

````markdown
# Deadlines

These examples illustrate the use of deadlines in Lingua Franca. The first example illustrates the most common use of deadlines, which require a reaction to start executing before physical time exceeds the logical time of the triggering event plus the specified deadline. The second example illustrates a long-running reaction that violates the deadline *after* execution has started, detects that violation, and stops executing.

<table>
<tr>
<td> <img src="img/Deadline.png" alt="Deadline" width="100%"> </td>
<td> <a href="Deadline.lf">Deadline.lf</a>: An asynchronous input (keyboard Return button) alternates between triggering a long computation and skipping it. When the long reaction occurs, the deadline in the Actuator is missed. Otherwise, the deadline is met.</td>
</tr>
<tr>
<td> <img src="img/AnytimePrime.png" alt="AnytimePrime" width="100%"> </td>
<td> <a href="AnytimePrime.lf">AnytimePrime.lf</a>: This example calculates the largest prime number that it can find within three sections of (physical) execution time. This is an example of an <a href="https://en.wikipedia.org/wiki/Anytime_algorithm">anytime algorithm</a>. Here, the deadline specified in the Prime reactor is always met, in that the reaction starts within the deadline. But within the reaction execution, the <code>lf_check_deadline()</code> function gets checked periodically so that the computation is stopped as soon as possible after the deadline expires.</td>
</tr>
<tr>
<td> <img src="img/PeriodicDeadline.png" alt="PeriodicDeadline" width="100%"> </td>
<td> <a href="PeriodicDeadline.lf">PeriodicDeadline.lf</a>: This example shows two ways to prevent deadline misses from occurring as a consequence of lengthy or unpredictable startup times. If a startup reaction takes a long time, then the first few reactions to a time or other events may be delayed by that startup reaction. We can compensate for this by either offseting a timer or by starting a periodic timer only after the startup reaction has finished.</td>
</tr>
</table>````

## deadlines/Deadline.lf

```lf
/**
 * Example that demonstrates the detection of deadline misses. This program models a sensor, some
 * work done on the sensor data, and an actuator with a deadline. The sensor is your keyboard Return
 * or Enter button. The work that is done is simulated every second time to take more than 500
 * microseconds (by sleeping for 500 usecs). Hence, you should see that deadline is missed every
 * second time you hit Return.
 *
 * @author Edward A. Lee
 */
target C {
  keepalive: true
}

preamble {=
  #include <unistd.h>
  #include "platform.h" // Defines PRINTF_TIME and thread functions
=}

reactor Sensor {
  preamble {=
    void* read_input(void* response) {
      int c;
      while(1) {
        while((c = getchar()) != '\n') {
          if (c == EOF) {
            lf_request_stop();
            break;
          }
        }
        lf_schedule(response, 0);
        if (c == EOF) {
          break;
        }
      }
      return NULL;
    }
  =}

  physical action response
  output y: bool

  reaction(startup) -> response {=
    lf_thread_t thread_id;
    lf_thread_create(&thread_id, &read_input, response);
    printf("Press Enter to produce a sensor value.\n");
  =}

  reaction(response) -> y {=
    printf("Reacting to physical action at " PRINTF_TIME "\n", lf_time_logical_elapsed());
    lf_set(y, true);
  =}
}

reactor Analysis {
  input x: bool
  output y: bool
  state do_work: bool = false

  reaction(x) -> y {=
    if (self->do_work) {
      printf("Working for 500 ms...\n");
      usleep(500);
    } else {
      printf("Skipping work!\n");
    }
    self->do_work = !self->do_work;
    lf_set(y, true);
  =}
}

reactor Actuator {
  input x: bool

  reaction(x) {=
    instant_t l = lf_time_logical_elapsed();
    instant_t p = lf_time_physical_elapsed();
    lf_print("Actuating... Logical time: " PRINTF_TIME
        ". Physical time: " PRINTF_TIME ". Lag: " PRINTF_TIME,
        l, p, p-l);
  =} deadline(500 usecs) {=
    instant_t d = lf_time_physical_elapsed()
        - lf_time_logical_elapsed();
    lf_print("***** Deadline missed! Lag: " PRINTF_TIME
        " (too late by " PRINTF_TIME " nsecs)",
        d, d-500000);
  =}
}

main reactor {
  sense = new Sensor()
  analyze = new Analysis()
  actuate = new Actuator()
  sense.y -> analyze.x
  analyze.y -> actuate.x
}
```

## deadlines/PeriodicDeadline.lf

```lf
/**
 * In a periodic sense-compute-actuate system, we can put a deadline on the actuator to specify a
 * real-time requirement. However, a common situation is that there is an initialization phase that
 * takes considerable physical time to complete. Without some precautions, this can lead to the
 * deadline being violated during the first few cycles.
 *
 * This example illustrates the problem and two solutions. There are three parallel subsystems:
 *
 * 1. This naive system is the only one that should miss deadlines. It starts its periodic sensing
 * at the starting logical time, ignoring the lengthy time taken by the startup reaction.
 *
 * 2. This better system introduces an offset in the timer that an estimate of the maximum time that
 * the startup reaction is likely to take. Only after that offset does it start periodic sensing.
 *
 * 3. This even better system does not assume any knowledge of how long the startup reaction will
 * take. Instead, at the conclusion of the startup reaction, it schedules an action that starts the
 * periodic sensing at the current physical time.
 *
 * @author Edward A. Lee
 */
target C {
  timeout: 5 s
}

preamble {=
  #include "platform.h"  // Defines PRINTF_TIME and lf_sleep.
=}

reactor Sensor {
  output y: int
  state count: int = 0
}

reactor OffsetSensor(offset: time = 0) extends Sensor {
  timer t(offset, 500 ms)

  reaction(startup) {=
    // Take a long time.
    lf_sleep(SEC(2));
  =}

  reaction(t) -> y {=
    lf_set(y, self->count++);
  =}
}

reactor StartupSensor extends Sensor {
  logical action a

  reaction(startup) -> a {=
    // Take a long time.
    lf_sleep(SEC(2));
    // After startup phase is over, start periodic cycle.
    // Calculate an offset for a reasonable starting logical time.
    instant_t offset = lf_time_physical_elapsed();
    lf_schedule(a, offset);
  =}

  reaction(a) -> y, a {=
    lf_set(y, self->count++);
    lf_schedule(a, MSEC(500));
  =}
}

reactor Compute {
  input x: int
  output y: int

  reaction(x) -> y {=
    // Do some work...
    lf_set(y, x->value);
  =}
}

reactor Actuator(id: int = 1) {
  input x: int

  reaction(x) {=
    lf_print("Actuator %d: Actuating with lag " PRINTF_TIME,
      self->id,
      lf_time_physical_elapsed() - lf_time_logical_elapsed()
    );
  =} deadline(30 ms) {=
    lf_print("Actuator %d: **** Deadline missed with lag " PRINTF_TIME,
      self->id,
      lf_time_physical_elapsed() - lf_time_logical_elapsed()
    );
  =}
}

main reactor {
  s1 = new OffsetSensor(offset=0)
  c1 = new Compute()
  a1 = new Actuator(id=1)
  s1.y -> c1.x
  c1.y -> a1.x

  s2 = new OffsetSensor(offset = 2 s)
  c2 = new Compute()
  a2 = new Actuator(id=2)
  s2.y -> c2.x
  c2.y -> a2.x

  s3 = new StartupSensor()
  c3 = new Compute()
  a3 = new Actuator(id=3)
  s3.y -> c3.x
  c3.y -> a3.x
}
```
