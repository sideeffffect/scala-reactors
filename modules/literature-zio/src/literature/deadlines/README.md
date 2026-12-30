# Deadlines: detect a late reaction, and avoid misses after a slow startup

A deadline bounds the physical time between the tag of an event and the start of its reaction. If the reaction is late, a handler runs instead of the body.

## Source

- LF handbook, "Deadlines" (`Deadline` and `DeadlineTest`): <https://www.lf-lang.org/docs/writing-reactors/deadlines>.
  Local copy: [raw/lingua-franca/lf-handbook-deadlines.md](../../../../../raw/lingua-franca/lf-handbook-deadlines.md)
- LF playground, `deadlines/PeriodicDeadline.lf` (Edward A. Lee):
  <https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/deadlines>.
  Local copy: [raw/lingua-franca/2026-12-19-playground-deadlines.md](../../../../../raw/lingua-franca/2026-12-19-playground-deadlines.md)
- Code: [Deadlines.scala](Deadlines.scala), test: [DeadlinesSuite.scala](../../../test/src/literature/deadlines/DeadlinesSuite.scala)

## What it teaches

- Deadlines are lazy. The runtime checks the deadline only when the reaction is ready to run.
- `DeadlineTest` sends two inputs to `WithDeadline`: one at tag (0, 0), one at tag (0, 1).
- The second input is set by a reaction `work` that takes 20 ms of physical time (a cost of the run: `DeadlineTestCosts.work()`). The value of an output is known only when the reaction that sets it returns. So the second input is late by that time.
- The handler can set outputs. Here it forwards `x` on `d`, and the parent reports it.
- `PeriodicDeadline` has three sense-compute-actuate chains. Each sensor takes long at startup.
- Chain 1 (naive): the timer starts at 0. The first tags wait for the slow startup, so they miss the deadline.
- Chain 2: the timer offset is the startup time. No miss, but you must know the startup time.
- Chain 3: at the end of startup, the sensor schedules a logical action at the elapsed physical time. No miss, and no estimate is necessary.

## Structure

```mermaid
flowchart LR
  subgraph DeadlineTest
    st(("startup")) --> r1["reaction 1: x = 0, schedule a"]
    act{{"logical action a"}} --> r2["reaction work (20 ms): x = 0"]
    r1 -.-> act
    subgraph WithDeadline
      wR["reaction: x, deadline"]
    end
    r1 -- "d.x" --> wR
    r2 -- "d.x" --> wR
    wR -- "d (handler only)" --> r3["reaction 3: report"]
  end
  wR --> dlog(["d.log"])
  r3 --> mlog(["log"])
```

```mermaid
flowchart LR
  subgraph PeriodicDeadline
    s1["s1: OffsetSensor, offset 0"] --> c1["c1: Compute"] --> a1["a1: Actuator, deadline"]
    s2["s2: OffsetSensor, offset = startup"] --> c2["c2: Compute"] --> a2["a2: Actuator, deadline"]
    s3["s3: StartupSensor, logical action"] --> c3["c3: Compute"] --> a3["a3: Actuator, deadline"]
  end
```

## Chain 1 in physical time (test values)

```mermaid
sequenceDiagram
  participant S as s1
  participant A as a1
  Note over S: startup takes 600 ms
  Note over S: tags 0, 200, 400 ms wait for the startup
  S->>A: tags 0, 200, 400 handled at about 600 ms
  Note over A: lag 600, 400, 200 ms > 100 ms: miss
  S->>A: tag 600 ms and later, on time
  Note over A: lag below 100 ms: met
```

## Expected behaviour

Handbook test: times 10 times the source (deadline 100 ms, work 200 ms).

| Port | Tag | Value |
| --- | --- | --- |
| `main.d.log` | (0, 0) | `Normal reaction.` |
| `main.d.log` | (0, 1) | `Deadline violation detected.` |
| `main.log` | (0, 1) | `Deadline reactor produced an output.` |

PeriodicDeadline test: period 200 ms, startup 600 ms, deadline 100 ms, timeout 1.6 s, 3 workers. `true` means "deadline met".

| Actuator | Tags (ms) | Value |
| --- | --- | --- |
| `a1` | 0, 200, 400 | `false` |
| `a1` | 600, 800, ..., 1600 | `true` |
| `a2` | first tag 600, then each period | always `true` |
| `a3` | first tag >= 600, then each period | always `true` |

## Why it is implemented this way

- The class is `WithDeadline`, not `Deadline`, because `reactors.Deadline` exists in the DSL.
- `.deadline(d)(handler)` follows the reaction body, as in LF `reaction(x) {= =} deadline(d) {= =}`.
- Each reactor writes to a `log` output port. The test reads it with `RunResult.valuesOf`. `Actuator` logs a `Boolean`, so the test compares "met" per tag.
- Real time (`Run.realTime`). A deadline compares logical time with physical time, so fast mode cannot show it.
- The tests use larger times than the sources, so the margin is 100 ms. A cold or loaded JVM can handle the first tag tens of milliseconds late.
- `beforeAll` does one run first. When all suites started at once, tag (0, 0) of a first run was more than 100 ms late.
- The bodies are pure. Execution time is a cost of the platform, given with the run (`BodyTime.Virtual`): `DeadlineTestCosts.work(d)` for the reaction `work`, `PeriodicDeadlineCosts.startup(d)` for the `startup` reaction of each sensor. The driver waits the cost after the body, and `physicalNow` in the body is its start plus the cost.
- `PeriodicDeadline` runs with 3 workers. The three slow startups then run in parallel, as on the reactor-c thread pool, and the level takes the longest cost. With 1 worker they would run one after the other.
- `StartupSensor` schedules its action with `physicalNow - startTime`. This is LF `lf_time_physical_elapsed()`.

## Deviations from the source

- `PeriodicDeadline.lf` uses `extends Sensor` for the two sensors. Here they are two separate classes.
- Period, startup time and deadline are parameters. The source hard-codes 500 ms, 2 s and 30 ms. `deadlinesMain` uses those values.
- The source prints the lag. Here the actuator logs only met or missed.
- The handbook body prints only. Here it also logs to `log`.
- The playground programs `Deadline.lf` (keyboard input) and `AnytimePrime.lf` (`lf_check_deadline`) are not implemented.

## How to run

```sh
./mill literature-zio.runMain literature.deadlines.deadlinesMain
./mill literature-zio.test.testOnly literature.deadlines.DeadlinesSuite
```
