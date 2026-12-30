# Startup, Shutdown and Stop

A run starts at the tag (0, 0), where `startup` is present. It ends at its **final tag**, where
`shutdown` is present. The final tag comes from the **timeout**, a **stop request** or
**starvation** (an empty event queue), whichever is first. **keepalive** lets a run wait for
outside events. In **real time** the runtime waits for the physical clock; in **fast mode** it
does not. Both modes give the same tags and values.

| Artefact | Path |
|---|---|
| Spec | [`features/008-startup-shutdown-stop/008-startup-shutdown-stop.allium`](008-startup-shutdown-stop.allium) |
| Scenarios | [`features/008-startup-shutdown-stop/startup-shutdown-stop.feature`](startup-shutdown-stop.feature) |
| Steps | `modules/features/test/src/reactors/features/steps/LifecycleSteps.scala`, `VirtualClockSteps.scala` |
| Code | `modules/core/src/reactors/Engine.scala` (`RunConfig`, `Scheduler.next`, `finalTag`, `afterStop`, `beginTag`, `Coordinator.requestStop`), the driver loops `Runtime.Driver` in `runtime-typelevel` and `runtime-zio` (`waitUntil`), `LfOptions.scala` (command-line options) |
| Wiki | [Reactor Model](../../wiki/reactors/reactor-model.md) (termination), [Runtime Implementation](../../wiki/project/runtime-implementation.md) |

## Run options

```scala
final case class RunConfig(
    fast: Boolean = false,          // LF target property `fast`
    timeout: Option[Duration] = None, // LF `timeout`
    keepalive: Boolean = false,     // LF `keepalive`
    workers: Int = 1,               // LF `workers` (see 004-precedence-and-levels)
    trace: Boolean = true           // record each reaction run in RunResult.trace
)
Runtime.run(Main(), RunConfig(fast = true, timeout = Some(1.sec)))
```

```lf
target C { fast: true, timeout: 1 sec, keepalive: false }
main reactor {
  reaction(startup) {= printf("start\n"); =}
  reaction(shutdown) {= printf("bye\n"); =}
}
```

Generated `main` objects accept the same options on the command line (`--fast`, `--timeout`,
`--keepalive`, `--workers`; `LfOptions`).

## The life of a run

```mermaid
stateDiagram-v2
  [*] --> Startup: ProgramStarts\ntag (0, 0), startup present
  Startup --> Running
  Running --> Running: next tag (wait for the physical clock in real time)
  Running --> Waiting: queue empty and keepalive
  Waiting --> Running: physical action from outside
  Running --> Shutdown: timeout reached: (timeout, 0)
  Running --> Shutdown: stop request: (t, m + 1)
  Running --> Shutdown: queue empty, no keepalive: (t, m + 1)
  Waiting --> Shutdown: timeout or stop from outside
  Shutdown --> [*]: shutdown reactions run at the final tag
```

| End | Final tag | Rule |
|---|---|---|
| timeout `T` | at most (T, 0); reactions at T still run | TimeoutSetsFinalTag |
| `requestStop()` at (t, m) | (t, m + 1), unless the final tag is already earlier | StopRequested |
| stop from outside | next microstep of the current tag | OutsideRequestsStop (007) |
| empty queue, no keepalive | (t, m + 1) after the last tag | Starvation |

Events scheduled after the final tag are discarded. One consequence: with a timer of period
10 ms and a timeout of 25 ms, the event at 30 ms is discarded, the queue is empty after 20 ms,
and the run **starves** at (20 ms, 1), before the timeout. With a timeout of 30 ms it ends at
(30 ms, 0). reactor-c does the same (`lf_schedule_trigger` rejects events after the stop tag;
`_lf_next_locked` then stops on the empty queue). A timer whose offset is after the timeout
arms no event at all (reactor-c `_lf_initialize_timer`): with only that timer, the run starves
at (0, 1).

The timeout is an upper bound, and the final tag itself never starves one microstep further.
Two LF tests are ported:

- `TimeoutZero.lf`: timeout 0. A sender schedules itself at (0, 1); that event is after the
  final tag and is dropped. The consumer receives one value, at (0, 0); shutdown runs at (0, 0),
  not (0, 1).
- `StopZero.lf`: a sender and a receiver both call `requestStop()` at (0, 0). The final tag is
  (0, 1); the action the sender scheduled for (0, 1) still runs there, the timer event at 1 µs
  does not; both shutdown reactions run at (0, 1).

```mermaid
gantt
  title timer(0, 10 ms): timeout 30 ms vs. timeout 25 ms
  dateFormat x
  axisFormat %L ms
  section timeout 30 ms
  events 0, 10, 20 :milestone, 0, 0
  event 30 + shutdown (30, 0) :milestone, 30, 0
  section timeout 25 ms
  events 0, 10 :milestone, 0, 0
  event 20, shutdown (20, 1) :milestone, 20, 0
```

## Real time and fast mode

In real time a tag (t, m) starts only when the physical clock has reached t; an outside event
wakes the wait early. In fast mode the next tag starts at once. The tags and port values are the
same in both modes, unless the program reads physical time, has physical actions, or has
deadline handlers.

Under a virtual clock (see [Physical Actions](../007-physical-actions/007-physical-actions.md)) this is exact: the
pipeline program with a timeout of 2 s ends with the clock at 2 s in real time and at 0 in fast
mode, with the same three values. A property checks the same trace for any random network,
worker count and scheduler seed (150 cases per family). A scenario with the real clock checks
it too.

## Rules and invariants

- **StartupAtStartTag**: the first tag is (0, 0); `startup` is present there.
- **TimeoutSetsFinalTag**: with a timeout, the final tag is at most (timeout, 0); a stop
  request or starvation can end the run earlier.
- **StopRequested**: a stop request gives the next microstep; the earliest final tag wins.
- **Starvation**: an empty queue without keepalive ends the run one microstep after the last tag,
  unless that tag is already the final tag.
- **KeepaliveWaits**: with keepalive, an empty queue waits for outside events.
- **RealTimeWaits** / **FastModeDoesNotWait**: the wait for the physical clock.
- **ShutdownAtFinalTag**: `shutdown` is present at the final tag; then the run ends.
- **TraceRecorded**: with the trace option, each reaction run is recorded.
- **NothingAfterFinalTag**, **ShutdownOnlyAtFinalTag** (invariants): checked for any timer, stop
  time and timeout against a model of the three end rules (100 cases per family).
- **RealTimeMatchesFastMode** (invariant): same tags and values in both modes.

## Deviations from upstream

- **Keepalive with physical actions.** The handbook says that a program with physical actions
  does not starve. lfc makes this true for C, Python and TS: it sets `keepalive` when the
  property is not set and the program has a physical action, with a warning. The reactor-c
  runtime itself stops on an empty queue whenever keepalive is false. Here the runtime DSL is
  explicit (as reactor-cpp and reactor-rs): set `RunConfig(keepalive = true)`. The LF to Scala
  generator follows lfc ([023](../023-lf-scala-generator/023-lf-scala-generator.md), PhysicalActionImpliesKeepalive).
- **Stop from outside** uses the same rule as `lf_request_stop` called outside a reaction: the
  next microstep of the last tag, even if physical time has moved on.
- Federations negotiate the stop tag (see 017-federation-centralized); not covered here.
