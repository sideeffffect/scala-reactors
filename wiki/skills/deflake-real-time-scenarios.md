# Skill: Deflake Real-Time Scenarios

> Sources: first-hand, deflaking features 013, 014 and 015, 2026-12-06
> Raw: none (first-hand procedure)

## Overview

A real-time scenario (one that runs on the physical clock) can pass alone and fail under machine
load. Do not widen a margin first. Find which physical race decides the outcome, then remove the
race: make the outcome follow from logical order or from a latch. Keep a margin only when the
property is about physical time by nature; then derive it in a comment. Applied to the
[Allium Features](../project/allium-features.md) scenarios of
[Deterministic Supervision](../project/deterministic-supervision.md), watchdogs and enclaves.

## Procedure

1. **Loop one scenario under load.** Add a temporary munit suite (do not commit it) in
   `modules/features-<family>/test/src/reactors/features/<family>/` that calls
   `io.cucumber.core.cli.Main.run(Array("--glue", "reactors.features.<family>", "--plugin",
   "summary", "--monochrome", "<abs path>/features/NNN-x/x.feature:LINE"), classLoader)` N times
   and counts runs with status ≠ 0. Run it with
   `./mill features-<family>.test.testOnly reactors.features.<family>.ReproLoop`.
   Load: one `yes > /dev/null` per core, or 4× that (64 on 16 cores) to make a rare race show
   (`stress-ng` is not installed). Kill them after (`pkill -x yes`).
2. **Check the loop really ran the scenario.** The feature path is resolved against the test
   sandbox (`out/.../testOnly.dest/sandbox`): pass an absolute path (`REPO_ROOT`). A line that is
   not a `Scenario:` line selects nothing, and Cucumber then exits 0: match the summary line
   (`N scenario(s) (N passed)`, lower case) and fail when it is missing. Do not cut the output
   with `head` while Mill runs.
3. **Read the failure, then the program and the engine path.** Ask: which physical event must
   come before which, and how much slack does it have?
4. **Fix the cause.** In order of preference:
   - remove the competing events (a sender that sends only the one message under test);
   - order the events with a `CountDownLatch` between reactions (always `await(5, SECONDS)` and
     output whether it opened, so a broken run fails instead of hanging);
   - signal "after the engine did X" from a later tag: a zero-delay logical action runs at
     (t, 1), after the end of tag t (remote outputs are sent in `endOfTag`);
   - a run under a virtual clock (`BodyTime.Virtual`, `runVirtual`) when the scenario is not about
     the real clock.
5. **If a margin stays**, the property must be physical (a deadline, a restart "in time", CPU
   use). Write the derivation in the scenario comment (for example "the loop may lag at most
   200 - 10 = 190 ms").
6. **Prove it.** Loop the fixed scenarios under 4× load on both families (40 runs each), then run
   the full feature suites under load, then `./mill __.checkFormat && ./mill __.test`.

## Cases (2026-12-06)

| Scenario | Race | Fix |
|---|---|---|
| 013 TardyMessageIsFault (supervised) | The gate made the 50 ms message late, but the sender also sent at 0, 100, 150, 200 ms; under load those were late too (2 or 3 `Tardy` faults; 2 of 20 runs, ZIO) | Sender sends only at 50 ms; receiver waits at 100 ms on a second latch that the sender opens at (50 ms, 1) |
| 014 a slow reaction elsewhere delays the restart | Restarts at 100 and 200 ms had 50 ms of slack; a loop lag above it fired at 150 ms (1 of 30 runs, 64 burners, Typelevel) | The reaction elsewhere blocks at 50 ms until the handler ran (latch); expiry at 150 ms on any machine |
| 014 in real time the expiry is at the tag of fast mode | 25 ms watchdog, 10 ms kicks: 15 ms slack | Physical by nature: 200 ms watchdog, 190 ms slack, derived in a comment |
| 015 MessageCrosses (dropped after the last tag) | Receiver had to end (140 ms) before the sender's message (250 ms): 110 ms slack | Sender holds its only message until the receiver's shutdown reaction opens a latch |
| 013 SwitchToFallbackMode (lag oracle) | The kick lag was read in the kicking body; a real-time `wd.start()` runs in `buf.after`, after the body, so the oracle understated the lag | Lag read with `physicalNow` in a second reaction of the same timer |

## Gotchas

- `physicalTime` in a reaction is the `now` of the batch, read before the body; `physicalNow`
  reads the clock at the call.
- Real-time watchdog start/stop and physical schedules run in `Buffer.after`, after the body,
  under the owner's lock.
- An oracle that infers the outcome from a proxy (a measured lag) must measure the proxy after the
  event it stands for. See the Tardy gotcha in
  [Deterministic Supervision](../project/deterministic-supervision.md).
- `pkill -f <pattern>` matches the shell that runs it if the pattern is in its command line.
- After editing a nested `class Worker` next to a top-level `class Worker`, incremental compile
  can fail with "Reference to constructor proxy ... shadows outer reference"; `./mill clean
  core.test` fixes it (a clean build compiles).

## See Also

- [Property-Based Testing](property-based-testing.md)
- [Deterministic Supervision](../project/deterministic-supervision.md)
- [Federation Implementation](../project/federation-implementation.md) (timing margins of 016)
- [Implementation Gotchas](../scala/implementation-gotchas.md)
