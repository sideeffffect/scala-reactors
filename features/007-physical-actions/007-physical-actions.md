# Physical Actions

A physical action brings an event from **outside** the program into logical time: another
thread, a callback, a socket reader. The tag of the event is a **measurement**: the physical
time of the call plus the delay. This is the main entry of nondeterminism: the tag depends on
when the call happens. Everything after it is deterministic again.

| Artefact | Path |
|---|---|
| Spec | [`features/007-physical-actions/007-physical-actions.allium`](007-physical-actions.allium) |
| Scenarios | [`features/007-physical-actions/physical-actions.feature`](physical-actions.feature) |
| Steps | `modules/features/test/src/reactors/features/steps/PhysicalActionSteps.scala`, `VirtualClockSteps.scala` |
| Code | `modules/core/src/reactors/Engine.scala` (`Program.schedule`, `Scheduler.enqueuePhysical`, `schedulePhysical`, `drainInbox`, `scheduleAction`), `runtime-typelevel` / `runtime-zio` `Running.schedule`, `Running.stop` |
| Wiki | [Actions and Timers](../../wiki/reactors/actions-and-timers.md), [Runtime Implementation](../../wiki/project/runtime-implementation.md) |

## Scheduling from outside

```scala
final class Sensor extends Stateless:
  val a: Action[Int] = PhysicalAction[Int](5.ms) // min_delay 5 ms; or `source = Some(Source.callback(...))`
  val out: Output[Int] = Output[Int]
  override def actions = Vector(a)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(a).effects(out)((s, v) => (s, out := v.get(a)))
  )

// Typelevel
val sensor = Sensor()
Runtime.start(sensor, RunConfig(keepalive = true)).use { run =>
  run.schedule(sensor.a, 42) *> IO.sleep(1.second) *> run.stop *> run.join
}
// ZIO family: run.schedule(sensor.a, 42); run.stop(); run.join.block
```

```lf
target C { keepalive: true }
physical action a(5 ms): int
reaction(a) -> out {= lf_set(out, a->value); =}
// another thread: lf_schedule_int(a, 0, 42);
```

An event source can feed the action from its own thread: `PhysicalAction[T](source =
Some(Source.callback(...)))` gets a thread-safe `PhysicalHandle` when its reactor starts. A
reaction can also schedule the physical action itself. The tag then comes from the physical time **of the call**
(as reactor-c, which reads `lf_time_physical()` in `lf_schedule_trigger`), not from the end of
the reaction. A pure body makes its call when it returns (the effect `a.scheduled(v)`), so the
call time is the start of the body plus its run time: a startup reaction that takes 10 ms and
schedules, followed by a second startup reaction that takes 20 ms, gives the tag (10 ms, 0).

```mermaid
sequenceDiagram
  participant T as Outside thread
  participant P as Program (engine)
  participant D as Driver loop
  T->>P: schedule(a, v) at physical time T
  P->>P: inbox += (a, v, T); wake
  D->>P: next(now): drain inbox
  P->>P: tag = (T + min_delay, 0), spacing, pile-up
  D->>D: wait until physical time reaches the tag (real time)
  D->>P: process the tag: reactions to a read v
```

## How the tag is chosen

1. Proposed time = physical time of the call + max(extra, 0) + min_delay.
2. With min_spacing, the policy rules of [logical actions](../006-logical-actions/006-logical-actions.md) apply. For a
   physical action, the last event L may already have run when the call comes; `replace` and
   `update` then depend on that race.
3. If (time, 0) is at or before the current tag, the event moves to the next microstep of the
   current tag. Example: a call at the start instant with min_delay 0 gives (0, 1), because the
   start tag (0, 0) has already run.
4. Pile-up: calls at one physical instant get the microsteps 0, 1, 2, … in call order.
5. An event after the final tag is discarded.

```mermaid
gantt
  title min_delay 5 ms; calls at 100 ms, then 2 calls at 200 ms
  dateFormat x
  axisFormat %L ms
  section calls
  call 0 :milestone, 100, 0
  calls 1, 2 :milestone, 200, 0
  section events
  0@(105, 0) :milestone, 105, 0
  1@(205, 0), 2@(205, 1) :milestone, 205, 0
```

A logical action cannot be scheduled from outside: `schedule` fails with "is not a physical
action".

## Stopping from outside

`Running.stop` asks the program to stop. The current tag completes; the final tag is its next
microstep, where shutdown reactions run (as `lf_request_stop`). If the program waits for a
physical event at physical time 60 ms and the last tag was (30 ms, 0), the run ends at
(30 ms, 1).

`stop` is an orderly end: shutdown reactions run and `join` gives the result. To cancel instead,
leave the `Resource` of `Runtime.start` before the end. This is the only way to cancel
([ADR 0007](../../docs/adr/0007-let-the-resource-own-running-work.md)):

- a body that runs finishes, no other starts, and shutdown reactions do not run;
- the sources of physical actions stop;
- the release returns when nothing of the program runs any more, so a body that never returns blocks
  it;
- a `join` that somebody still waits for fails with `RunCancelled`.

A program that has ended keeps its result.

## Keepalive

A program that waits for physical events needs `keepalive = true`. Without it, an empty event
queue ends the run (starvation), see
[Startup, shutdown and stop](../008-startup-shutdown-stop/008-startup-shutdown-stop.md).

- **Scala DSL**: set `RunConfig(keepalive = true)` yourself. A physical action does not imply
  it. reactor-cpp and reactor-rs do the same; the reactor-c runtime also stops on an empty
  queue when keepalive is false (`_lf_next_locked`).
- **LF file** (`lfs gen-scala`): as lfc for the C, Python and TS targets, a physical action and
  no `keepalive` target property give `keepalive = true` with the warning
  `Setting keepalive to true because of the physical action a.`
  (see [LF to Scala generator](../023-lf-scala-generator/023-lf-scala-generator.md)). An explicit `keepalive: false` is
  kept.

## Testing under a virtual clock

Physical tags depend on the clock, so most scenarios run under a **virtual clock**
(`Family.runVirtual`): physical time starts at 0 and moves only when every task waits. The
outside world is a script of steps (`Outside.Sleep`, `Outside.Schedule`, `Outside.Stop`).

- Typelevel: the real runtime under cats-effect `TestControl`; the scenario seed permutes the
  tasks that are ready at one instant.
- ZIO: the driver blocks real threads and reads the system clock, so it has no virtual
  time. `VirtualClock` (features tests) drives the shared engine on one thread with the same
  rules; the seed permutes ready tasks, enclaves and the reactions of a batch.

Reaction bodies run under `BodyTime.Virtual(cost)` there: body code takes no virtual time
except its cost, which the scenario gives by reaction name and tag (this replaces LF `lf_sleep`,
which a pure body cannot call). The cost adds to the body's clock (`physicalNow`); the driver
then waits that long of virtual time after the body (Typelevel: `IO.sleep`; `VirtualClock`: the
clock moves on). So a slow reaction is exact under a virtual clock.

One scenario also feeds the action from a real thread with the real clock, then stops the run.

## Rules and invariants

- **OutsideSchedules**: a call from outside proposes physical time + delay; only for physical
  actions.
- **ReactionSchedulesPhysical**: a reaction's call proposes the physical time of the call +
  delay.
- **PhysicalWithoutSpacing** / **PhysicalWithSpacing**: the spacing rules of logical actions,
  only with min_spacing.
- **PhysicalTagInFuture** / **PhysicalTagNotInPast**: a tag at or before the current tag moves
  to the next microstep.
- **PhysicalEventQueued**: pile-up; an event after the final tag is discarded.
- **OutsideRequestsStop**: the final tag is one microstep after the current tag. So a stop
  from another thread drops events that the loop has not reached yet; the real-time scenario
  waits until each payload was handled before it stops (a loop lagging under CPU load once
  dropped both payloads). The thread learns it from the driver's watch of port writes
  (`Runtime.start(main, cfg, bodyTime, watch)`), not from the body, which stays pure.
- **ReleaseCancelsProgram**: a release before the end cancels the program, waits for the running
  body and stops the sources; `join` fails with `RunCancelled`.
- **TagNotBeforeCall** (invariant): an event is never before call time + min_delay.
- **SameInstantKeepsCallOrder** (invariant): calls at one instant keep their order in superdense
  time.

The invariants and the spacing rules are checked for any list of gaps between calls, min delay,
spacing, policy and scheduler seed (200 cases each per family).

## Deviations from upstream

- **Pile-up with min_spacing**: as for [logical actions](../006-logical-actions/006-logical-actions.md) (thesis
  Algorithm 2, not reactor-c's merge).
- **Keepalive in the Scala DSL is explicit.** The handbook says that a program with physical
  actions does not starve. That is a code-generator rule, not a runtime rule: lfc sets
  `keepalive` when it is not set and the program has a physical action (C, Python, TS), and
  the reactor-c runtime (`_lf_next_locked`) stops on an empty queue whenever keepalive is
  false. The Scala DSL has no generator step, so it is explicit, as in reactor-cpp and
  reactor-rs (lfc does not set it for them). The LF to Scala generator follows lfc.
- **Tag at or before the current tag.** Here such a tag always moves to the next microstep of
  the current tag (PhysicalTagNotInPast; with min_spacing, TagMovedAfterCurrent of 006), in real
  time and in fast mode. reactor-c revises a time behind the current time only in debug builds
  (`#ifndef NDEBUG`) and increments the microstep only of a tag equal to the current tag. In real
  time the rule matters for a call at the start instant ((0, 1)) and for a call from a reaction
  at the instant of its tag. In fast mode logical time runs ahead of physical time, so most
  physical tags move to the next microstep: such runs are safe, but their tags are not
  meaningful.
