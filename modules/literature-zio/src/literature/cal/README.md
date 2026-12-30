# CAL: trade consistency for availability in a federation

A federated program meets a deadline only if the latency is not more than the tolerance for inconsistency plus the deadline: L <= C + A.

## Source

- LF playground, `distributed/CAL.lf` (Edward A. Lee):
  <https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/distributed>.
  Local copy: [raw/lingua-franca/2026-12-19-playground-cal.md](../../../../../raw/lingua-franca/2026-12-19-playground-cal.md)
- The CAL theorem: Lee, Akella, Bateni, Lin, Lohstroh, Menard, "Consistency vs. Availability in Distributed Cyber-Physical Systems", ACM TECS 22(5s), 2023, <https://doi.org/10.1145/3609119> (arXiv: <https://arxiv.org/abs/2301.08906>).
  Local copy: [raw/distributed/2023-01-21-lee-consistency-availability-realtime.md](../../../../../raw/distributed/2023-01-21-lee-consistency-availability-realtime.md)
- Code: [Cal.scala](Cal.scala), test: [CalSuite.scala](../../../test/src/literature/cal/CalSuite.scala)

## What it teaches

- Four federates: sensors `s1` and `s2`, processing `c1`, actuator `a`.
- `c1` takes `latency` of physical time (L) for each value.
- `a` has a deadline on its `in2` reaction (A, the availability requirement).
- The `after` delay on `c1 -> a.in1` is the tolerance for inconsistency (C).
- In `a`, the `in1` reaction is declared first. At a tag where both inputs are present, the `in2` reaction must wait for `in1`.
- Without `after`, `in1` and `in2` have the same tag. `in2` waits for the processing in `c1`. Its lag is at least L, so it misses its deadline at each tag.
- With `after = C`, `in1` comes at a later tag. `in2` does not wait for it. If L <= C + A, the deadline is always met.
- Centralized coordination keeps consistency when it cannot keep both. The result is a deadline miss, not a wrong order.

## Structure

```mermaid
flowchart LR
  subgraph s1["federate s1: Sense"]
    t1(("timer 0, period")) --> s1R["count"]
  end
  subgraph s2["federate s2: Sense"]
    t2(("timer 0, period")) --> s2R["count"]
  end
  subgraph c1["federate c1: Process"]
    cR["process (latency): pass on"]
  end
  subgraph a["federate a: Actuate"]
    aR1["reaction 1: in1"]
    aR2["reaction 2: in2, deadline"]
    aR1 -. "declaration order" .-> aR2
  end
  s1R -- "out to in" --> cR
  cR -- "out to in1, after = tolerance" --> aR1
  s2R -- "out to in2" --> aR2
  aR1 --> logOut(["a.log"])
  aR2 --> logOut
```

## Timing at the first tag (test values)

```mermaid
sequenceDiagram
  participant S as s1 and s2
  participant C as c1
  participant A as a
  Note over S,A: tolerance None: one tag for in1 and in2
  S->>C: tag 0: s1 value 1
  S->>A: tag 0: s2 value 1 on in2
  Note over C: takes 140 ms
  C->>A: tag 0: in1 = 1, about 140 ms late
  Note over A: in1 reaction, then in2 reaction with lag 140 ms or more
  Note over A: 140 ms > 120 ms deadline: PANIC
  Note over S,A: tolerance 800 ms: in1 moves to tag 800 ms
  S->>A: tag 0: in2 = 1, no wait, deadline met
  C->>A: tag 800 ms: in1 = 1
```

## Expected behaviour

The test scales the source times by 4: latency 140 ms, deadline 120 ms, tolerance 800 ms. The period is 1 s and the timeout is 2 s. It reads `main.a.log`.

| Tolerance | Tag (ms) | `a.log` |
| --- | --- | --- |
| 800 ms | 0 | `in2=1` |
| 800 ms | 800 | `in1=1` |
| 800 ms | 1000 | `in2=2` |
| 800 ms | 1800 | `in1=2` |
| 800 ms | 2000 | `in2=3` |
| None | 0, 1000, 2000 | `in1=k`, then `in2=k PANIC: deadline violated` (k = 1, 2, 3) |

L = 140 ms <= C + A = 800 ms + 120 ms, so the first run never misses. Without tolerance, C = 0 and 140 ms > 120 ms, so each tag misses.

## Why it is implemented this way

- `Cal` is a `Federation`. Each `federate` is a real federate with its own scheduler. `link` connects their ports through the RTI.
- `Run.federation` runs all federates and the RTI in one JVM, connected in memory. It starts 1 s after the last federate is ready, like reactor-c's `DELAY_START`. Without it, the first tag is late because of startup and JIT, and deadlines at tag 0 fail.
- The run is in real time. A deadline compares logical time with physical time, so fast mode cannot show it.
- The test multiplies all times by 4. On a cold JVM, the first real-time tag was measured about 31 ms late (3 ms warm). That is more than the original 30 ms deadline. With 120 ms, there is margin for jitter.
- `beforeAll` runs one short federation first. It takes the cost of class loading and JIT.
- `Actuate` writes to a `log` output port, also from the deadline handler. The test reads the trace with `RunResult.valuesOf("main.a.log")`.
- The body of `c1`'s reaction `process` is pure. Its latency is a cost of the platform, given with the run: `CalCosts.latency(140.ms)` (`BodyTime.Virtual`). The driver waits that long after the body.
- `deadline` and `tolerance` are parameters, and the latency is a cost of the run. The test changes them. `calMain` uses the source values.

## Deviations from the source

- The source uses separate processes and a TCP RTI. Here the federation runs in one JVM, in memory.
- The log text is `in2=1` and `in2=1 PANIC: deadline violated`. The source prints "Received on in2: 1" and "*** PANIC! Deadline violated!".
- The test times are 4 times the source times, and the timeout is 2 s (source: 5 s).
- `calMain` also runs the variant without `after`. The source has only the 200 ms variant and tells the reader to remove the delay.

## How to run

```sh
./mill literature-zio.runMain literature.cal.calMain
./mill literature-zio.test.testOnly literature.cal.CalSuite
```
