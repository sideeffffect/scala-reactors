# Skill: Deflake Real-Time Scenarios

> Sources: first-hand, deflaking features 003, 007, 013, 014, 015 and 023, 2026-12-06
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
| 014 blocked watchdog timer thread | A start whose arming (`platform.submit`) runs after its expiration fires at once, without the timer thread: 15 ms slack again (fired at 35 ms) | 200 ms watchdog, 190 ms slack |
| 007 OutsideRequestsStop (another thread) | An outside stop ends one microstep after the loop's *current* tag; a loop lagging more than 60 ms dropped both payloads | The thread waits on a semaphore that the reaction releases before it schedules the next payload and before it stops |
| 003 physical connection | Timeout 300 ms: a cold, loaded JVM sent after 300 ms, so the value was dropped | Timeout 5 s: without keepalive the run ends when the queue is empty, so it costs nothing |
| 023 PhysicalLinkAfter, StpFallback (LF examples) | Arrival bound 300 ms (seen 315); STAA(0) receiver had 50 ms to pass tag 0 (got "on time") | Physical by nature: timeout 1 s (900 ms slack); busy-wait 300 ms, STP 2 s; golden hashes regenerated (`CONFORMANCE_REFERENCE_UPDATE=1 ./mill features-typelevel.test`) |
| 013 SwitchToFallbackMode (lag oracle) | The kick lag was read in the kicking body; a real-time `wd.start()` runs in `buf.after`, after the body, so the oracle understated the lag | Lag read with `physicalNow` in a second reaction of the same timer |

## Gotchas

- `physicalTime` in a reaction is the `now` of the batch, read before the body; `physicalNow`
  reads the clock at the call.
- Real-time watchdog start/stop and physical schedules run in `Buffer.after`, after the body,
  under the owner's lock.
- An oracle that infers the outcome from a proxy (a measured lag) must measure the proxy after the
  event it stands for. See the Tardy gotcha in
  [Deterministic Supervision](../project/deterministic-supervision.md).
- The first iteration of a loop runs in a cold JVM (class loading, JIT): it is the slowest run.
  The 003 and 023 races showed only there. Count it; do not drop it as warm-up.
- Two Mill commands in one checkout wait for each other, but a loop started in the background
  and a test run then add their load: keep one Mill command at a time when you measure.
- `pkill -f <pattern>` matches the shell that runs it if the pattern is in its command line.
- After editing a nested `class Worker` next to a top-level `class Worker`, incremental compile
  can fail with "Reference to constructor proxy ... shadows outer reference"; `./mill clean
  core.test` fixes it (a clean build compiles).

## Open: flaky real-time scenarios of 016 and 019 (2026-12-06)

Seen in `./mill features-typelevel.test + features-zio.test` with 16 burners on top of a load
average of about 25 (branch `test/deflake-realtime-scenarios`, after f135aea), Typelevel only,
in 3 of 3 loaded runs; not in scope of this work:

- 016 `DistributedLoopedPhysicalAction` (centralized): "1 breaks 11 messages" instead of
  "2 breaks 20 messages".
- 016 `TagStartsAfterMaxwait` (maxwait 0, absent_after 60 ms): one tardy message (70 ms, 1)
  for 60 ms.
- 019 `UnhandledFederateFaultStopsFederation` (decentralized and centralized, over TCP): final
  tags 40, 50 or 110 ms instead of 20 to 30 ms; the "connection across federates" case ended
  at 30 ms instead of 0 to 10 ms.

Without added load both suites passed.

Update (2026-12-06, federation parity merge b82bcda): 9ab32ae fixed the 019 escalation stop
(the step checks the stop-consensus bound, not a one-period window); 818d291 runs Typelevel
real-time bodies with `IO.blocking` (016 `SlowAtRequestedStop`: 0 of 30 loaded runs fail;
replaced the same day by own worker threads per real-time enclave, `Runtime.onOwnThreads`).
[Feature Review 2026-12](../project/feature-review-2026-12.md) counts 016/019 as resolved; the
two 016 scenarios above were not named in those commits. 017 `StpViolation` cold-start lag was
fixed later the same day (hello after the build, start delay).

## See Also

- [Property-Based Testing](property-based-testing.md)
- [Deterministic Supervision](../project/deterministic-supervision.md)
- [Federation Implementation](../project/federation-implementation.md) (timing margins of 016)
- [Implementation Gotchas](../scala/implementation-gotchas.md)
