# LF playground: Zero-delay cycles (Feedback, Consistency, CausalityLoop)

> Source: https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/zero-delay-cycles
> Collected: 2026-12-19
> Published: playground-lingua-franca main at commit 6823f3a (2026-11-18; living source)

Verbatim copies of the files below. Untrusted third-party code; read only.

## zero-delay-cycles/README.md

````markdown
# Zero-delay Cycles

These examples show usage patterns for zero-delay cycles in Lingua Franca.

<table>
<tr>
<td> <img src="img/Consistency.png" alt="Consistency" width="400">
<td> <a href="Consistency.lf">Consistency.lf</a>: Symmetric control system with two controllers that need to take actions on a physical plant based on consistent information.</td>
</tr>
<tr>
<td> <img src="img/Feedback.png" alt="Feedback" width="400">
<td> <a href="Feedback.lf">Feedback.lf</a>: Feedback controller coupled with supervisory controller.</td>
</tr>
<tr>
<td> <img src="img/ZeroDelayCycle.png" alt="ZeroDelayCycle" width="400">
<td> <a href="ZeroDelayCycle.lf">ZeroDelayCycle.lf</a>: Trivial test case.</td>
</tr>
<tr>
<td> <img src="img/CausalityLoop.png" alt="CausalityLoop" width="400">
<td> <a href="failing/CausalityLoop.lf">CausalityLoop.lf</a>: Failing example due to a causality loop.</td>
</tr>
</table>
````

## zero-delay-cycles/ZeroDelayCycle.lf

```lf
target C

reactor A(Period: time = 1 msec) {
  input in: int
  output out: int

  timer t(0, Period)

  reaction(t) -> out {=
    lf_set(out, 42);
  =}

  reaction(in) {=
    //
  =}
}

reactor B {
  input in: int
  output out: int

  reaction(in) -> out {=
    lf_set(out, in->value);
  =}
}

federated reactor {
  a = new A(Period = 1 msec)
  b = new B()

  a.out -> b.in
  b.out -> a.in
}
```

## zero-delay-cycles/Feedback.lf

```lf
/** This test has two coupled cycles. In this variant, both are a zero-delay cycles (ZDC). */
target C {
  timeout: 1 sec,
  tracing: true
}

reactor PhysicalPlant {
  input control: double
  output sensor: double
  timer t(0, 100 ms)

  reaction p1(t) -> sensor {=
    lf_set(sensor, 42);
  =}

  reaction p2(control) {=
    lf_print("At logical time: " PRINTF_TIME ", received control input %f with lag " PRINTF_TIME,
        lf_time_logical_elapsed(), control->value, lf_time_physical() - lf_time_logical());
  =}
}

reactor Planner {
  input request: double
  output response: double

  reaction pl1(request) -> response {=
    lf_sleep(MSEC(10));
    lf_set(response, request->value);
  =}
}

reactor Controller {
  input sensor: double
  output control: double

  state plan: double = 0.0

  output request_for_planning: double
  input planning: double

  reaction c1(sensor) -> request_for_planning {=
    lf_set(request_for_planning, sensor->value);
  =}

  reaction c2(planning) {=
    self->plan = planning->value;
  =}

  reaction c3(sensor) -> control {=
    lf_set(control, self->plan);
  =}
}

federated reactor {
  p = new PhysicalPlant()
  c = new Controller()
  pl = new Planner()

  p.sensor -> c.sensor
  c.request_for_planning -> pl.request
  pl.response -> c.planning
  c.control -> p.control
}
```

## zero-delay-cycles/Consistency.lf

```lf
/** This test has two coupled cycles. In this variant, both are a zero-delay cycles (ZDC). */
target C {
  timeout: 1 sec,
  tracing: true
}

import PhysicalPlant from "Feedback.lf"

reactor Controller {
  input remote_update: double
  input local_update: double
  output control: double

  state latest_control: double = 0.0
  state first: bool = true

  reaction c1(local_update, remote_update) {=  =}

  reaction c2(local_update) -> control {=  =}
}

reactor Platform {
  input update: double
  output publish: double

  c = new Controller()
  p = new PhysicalPlant()
  p.sensor -> c.local_update
  p.sensor -> publish
  update -> c.remote_update
  c.control -> p.control
}

federated reactor {
  p1 = new Platform()
  p2 = new Platform()

  p1.publish -> p2.update
  p2.publish -> p1.update
}
```

## zero-delay-cycles/failing/CausalityLoop.lf

```lf
/** This test has two coupled cycles. In this variant, both are a zero-delay cycles (ZDC). */
target C {
  timeout: 1 sec,
  tracing: true
}

import PhysicalPlant, Planner from "Feedback.lf"

reactor Controller {
  input sensor: double
  output control: double

  state plan: double = 0.0

  output request_for_planning: double
  input planning: double

  reaction a1(planning) {=
    self->plan = planning->value;
  =}

  reaction a2(sensor) -> request_for_planning, control {=
    lf_set(request_for_planning, sensor->value);
    lf_set(control, self->plan);
  =}
}

federated reactor {
  p = new PhysicalPlant()
  c = new Controller()
  pl = new Planner()

  p.sensor -> c.sensor
  c.request_for_planning -> pl.request
  pl.response -> c.planning
  c.control -> p.control
}
```
