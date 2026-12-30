# Watchdog: react to an input that does not come in time

A watcher forwards a stream of values. When a value is late, a watchdog sends a backup value at a
predictable logical time.

## Source

- Asch, Jellum, Lohstroh, Lee: "Software-Defined Watchdog Timers for Cyber-Physical Systems", IEEE Embedded
  Systems Letters 17(2), 2025, <https://doi.org/10.1109/LES.2024.3467332>
  (manuscript: <https://par.nsf.gov/servlets/purl/10554367>). Fig. 1 (program) and Fig. 3 (`Watcher`).
  Local copy: [raw/papers/2025-04-01-asch-et-al-software-defined-watchdog-timers.md](../../../../../raw/papers/2025-04-01-asch-et-al-software-defined-watchdog-timers.md)
- LF playground `watchdog/Watchdog.lf` (Benjamin Asch, Edward A. Lee): the source and the checker.
  Its watcher differs (see "Deviations").
  <https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/watchdog>.
  Local copy: [raw/lingua-franca/2026-12-19-playground-watchdog.md](../../../../../raw/lingua-franca/2026-12-19-playground-watchdog.md)
- Code: [Watchdog.scala](Watchdog.scala), test: [WatchdogSuite.scala](../../../test/src/literature/watchdog/WatchdogSuite.scala)

## What it teaches

- A deadline handler runs only when the late input comes. It does not react to an input that never comes.
- A watchdog reacts to the absence of an input. A reaction starts it; a new start restarts it.
  If nothing restarts it in time, it expires.
- The expiration is a logical time: start tag + timeout + extra. The reaction to the watchdog runs
  at the tag `(expiration, 0)`. So the backup value has a predictable tag.
- Here: each good input restarts the watchdog for 500 + 250 ms. The next input is due in 500 ms.
  If it is more than 250 ms late, the watchdog sends the backup value instead.

## Structure

```mermaid
flowchart LR
  subgraph WatchdogDemo ["WatchdogDemo (centralized federation)"]
    subgraph s ["s: SometimesSlowSource"]
      t(("timer t (500 ms, 500 ms)"))
      sR["reaction produce: out = count (every 4th: 300 ms)"]
      t --> sR
    end
    subgraph w ["w: Watcher"]
      su(("startup"))
      dog{{"watchdog dog (500 ms)"}}
      w1["reaction 1: start dog (+250 ms)"]
      w2["reaction 2: forward in, restart dog (+250 ms); deadline 250 ms"]
      w3["reaction 3: backup output, restart dog"]
      w4["reaction 4: stop dog at shutdown"]
      su --> w1
      w1 -. "start" .-> dog
      w2 -. "start" .-> dog
      dog --> w3
      w3 -. "start" .-> dog
    end
    subgraph c ["c: Checker"]
      cR["reaction: is it the next value?"]
    end
    sR -- "out to in" --> w2
    w2 -- "out to in" --> cR
    w3 -- "out to in" --> cR
    w2 -- "log" --> wlog(["w.log"])
    w3 -- "log" --> wlog
    cR -- "log" --> clog(["c.log"])
  end
```

## Execution over logical time (first gap)

```mermaid
sequenceDiagram
  participant S as Source
  participant W as Watcher
  participant C as Checker
  S->>W: 3 at 1500 ms (on time)
  W->>C: 3
  Note over W: restart dog: expiration 1500 + 500 + 250 = 2250 ms
  Note over S: value 4: takes 300 ms
  S->>W: 4 at 2000 ms, lag at least 300 ms
  Note over W: deadline 250 ms missed: "late input 4, ignored"
  Note over W: tag (2250 ms, 0): dog expired
  W->>C: backup 4 at 2250 ms
  Note over W: restart dog: expiration 2750 ms
  S->>W: 5 at 2500 ms (on time)
  W->>C: 5
```

## Expected behaviour

The test runs `WatchdogDemo` for 5 s in real time.

| Log | Entries (tag, value) |
|---|---|
| `w.log`, late inputs | `(2000 ms, "late input 4, ignored")`, `(4000 ms, "late input 8, ignored")` |
| `w.log`, watchdog | `(2250 ms, "watchdog expired: backup output 4")`, `(4250 ms, "watchdog expired: backup output 8")` |
| `c.log` | 1 to 10 in order, all `true`. Value `v` at `v × 500 ms`; 4 and 8 at `(v − 1) × 500 + 750 ms` |

All tags have microstep 0. The late inputs are 300 ms late: 50 ms of slack over the 250 ms deadline.

## Why it is implemented this way

- Three federates, as in the paper: the source's slow values must not block the watcher's clock.
- The source's body is pure. The 300 ms of every fourth value is a cost of the platform, given with
  the run: `WatchdogDemoCosts.slowSource` (`BodyTime.Virtual`, by reaction and tag: every 2 s).
- `Run.federation`: real time. Deadlines and watchdogs depend on physical time, so fast mode would
  hide the problem.
- `watchdog(500.ms)(())`: the handler is empty. In the paper the handler cannot produce outputs, so a
  normal reaction to `dog` produces the backup.
- The backup value comes from `next`: the last good input + 1. This is the paper's "prediction".
- The deadline handler does not restart the watchdog. A late input does not count as a good input.
- `log` output ports instead of `println`. The test reads them with `RunResult.valuesOf`.
  The checker logs `(value, isNext)`, so the test checks the order, not only the values.

## Deviations from the source

This code follows the paper's Fig. 3, not the playground watcher. The playground watcher has a
deadline of 200 ms and a watchdog of 750 ms. Its reaction to `dog` schedules a logical action
`a(500 ms)`, and the reaction to `a` sends the backup value.

On this runtime the watchdog reaction runs at `(expiration, 0)`. reactor-c's generated code also
uses this tag (`CWatchdogGenerator`, see
[raw/runtimes/2026-12-02-reactor-c-watchdog.md](../../../../../raw/runtimes/2026-12-02-reactor-c-watchdog.md)).
With the playground watcher, the backup 4 then comes at 2250 + 500 = 2750 ms. Input 5 comes at
2500 ms. So the checker sees 5 before 4 and fails. The playground README expects the event one
microstep after the current tag, so that version assumes a different expiry tag.

The paper produces the backup directly in the reaction to `dog`, at the expiration tag. This keeps
the order 3, 4, 5. So this code follows the paper.

## How to run

```sh
./mill literature-zio.runMain literature.watchdog.watchdogMain
./mill literature-zio.test.testOnly literature.watchdog.WatchdogSuite
```
