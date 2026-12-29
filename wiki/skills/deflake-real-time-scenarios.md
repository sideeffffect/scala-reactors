# Skill: Deflake Real-Time Scenarios

> Sources: first-hand, deflaking features 003, 007, 013, 014, 015 and 023 (2026-12-06), 016, 017
> and 019 (2026-12-07), 019 stop consensus (2026-12-29)
> Raw: none (first-hand procedure)

## Overview

A real-time scenario (one that runs on the physical clock) can pass alone and fail under machine
load. Do not widen a margin first. Find which physical race decides the outcome, then remove the
race: make the outcome follow from logical order or from a latch. Keep a margin only when the
property is about physical time by nature; then derive it in a comment.

Since the functional DSL (2026-12-29, D6) a latch must not be in a reaction or handler body:
bodies are pure. Use instead (a) the virtual clock (`... under a virtual clock ...`), where a body
cost (`BodyTime.Virtual`) fixes the order exactly; it sees maxwait wakes (since 2026-12-29,
`Platform.wakeAfter`) but not real-time watchdogs or federates; (b) on the real clock, a large body cost plus a recorded-time oracle: the bodies write
their physical times (`v.physicalNow - v.startTime`, `v.physicalTime - v.startTime`) to output
ports and the step checks the order it needs, so a too-loaded machine fails with that message;
(c) for a test thread outside the program, the driver's watch of port writes
(`Family.startSync(main, cfg, watch)`). A latch in a test driver (outside bodies) is still fine. Applied to the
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
     the real clock;
   - a progress oracle instead of a lag bound: run without a timeout and let the program stop
     itself, so a missing mechanism blocks the run (the time limit fails it) and a slow machine
     only makes it longer;
   - an oracle on recorded times instead of a fixed margin: record when the transport delivered
     each frame (`FederationSupport.Delivered`, clock read after the handler returns) and check
     the rule against those times ("delivered before the deadline ⇒ on time");
   - anchor a test transport to logical time (`msgAtTag`: deliver at the tag's time + d) so the
     sender's lag does not move the delivery.
5. **If a margin stays**, the property must be physical (a deadline, a restart "in time", CPU
   use). Write the derivation in the scenario comment (for example "the loop may lag at most
   200 - 10 = 190 ms").
6. **Prove it.** Loop the fixed scenarios under 4× load on both families (40 runs each), then run
   the full feature suites under load, then `./mill __.checkFormat && ./mill __.test`.

## Cases (2026-12-06)

| Scenario | Race | Fix |
|---|---|---|
| 013 TardyMessageIsFault (supervised) | The gate made the 50 ms message late, but the sender also sent at 0, 100, 150, 200 ms; under load those were late too (2 or 3 `Tardy` faults; 2 of 20 runs, ZIO) | Sender sends only at 50 ms; receiver waits at 100 ms on a second latch that the sender opens at (50 ms, 1) |
| 014 a slow reaction elsewhere delays the restart | Restarts at 100 and 200 ms had 50 ms of slack; a loop lag above it fired at 150 ms (1 of 30 runs, 64 burners, Typelevel) | The reaction elsewhere blocks at 50 ms until the handler ran (latch); expiry at 150 ms on any machine. Since 2026-12-29: its body costs 300 ms; the loop claims a passed expiry before it begins tag 100, so the tag holds without the handler thread |
| 014 in real time the expiry is at the tag of fast mode | 25 ms watchdog, 10 ms kicks: 15 ms slack | Physical by nature: 200 ms watchdog, 190 ms slack, derived in a comment |
| 015 MessageCrosses (dropped after the last tag) | Receiver had to end (140 ms) before the sender's message (250 ms): 110 ms slack | Sender holds its only message until the receiver's shutdown reaction opens a latch. Since 2026-12-29: sender body cost 500 ms, both physical times checked (400 ms slack) |
| 014 blocked watchdog timer thread | A start whose arming (`platform.submit`) runs after its expiration fires at once, without the timer thread: 15 ms slack again (fired at 35 ms) | 200 ms watchdog, 190 ms slack |
| 007 OutsideRequestsStop (another thread) | An outside stop ends one microstep after the loop's *current* tag; a loop lagging more than 60 ms dropped both payloads | The thread waits on a semaphore before it schedules the next payload and before it stops; since 2026-12-29 the driver's watch of `main.out` releases it, not the body |
| 003 physical connection | Timeout 300 ms: a cold, loaded JVM sent after 300 ms, so the value was dropped | Timeout 5 s: without keepalive the run ends when the queue is empty, so it costs nothing |
| 023 PhysicalLinkAfter, StpFallback (LF examples) | Arrival bound 300 ms (seen 315); STAA(0) receiver had 50 ms to pass tag 0 (got "on time") | Physical by nature: timeout 1 s (900 ms slack); busy-wait 300 ms, STP 2 s; golden hashes regenerated (`CONFORMANCE_REFERENCE_UPDATE=1 ./mill features-typelevel.test`) |
| 013 SwitchToFallbackMode (lag oracle) | The kick lag was read in the kicking body; a real-time `wd.start()` runs in `buf.after`, after the body, so the oracle understated the lag | Lag read with `physicalNow` in a second reaction of the same timer |

## Cases (2026-12-07, load average 30 to 120 on 16 CPUs, often +32 burners)

Baseline: Typelevel 1 of 20 loaded runs failed, ZIO 6 of 40; all on the 016 maxwait scenario.

| Scenario | Race | Fix |
|---|---|---|
| 016 TagStartsAfterMaxwait, UnknownInputAssumedAbsent (maxwait 0, absent_after 60 ms, after 60 ms) | Two 45 ms hops: arrival 30 ms before the deadline; src, relay and transport lag ate it (1 to 6 tardy messages; cold JVM: all six) | Times ×5 (after and absent_after 300 ms); `msgAtTag(150 ms)` delivers 150 ms into the tag; oracle on delivery times; start delay 100 ms. The first try (225 ms per hop, latency-based) still failed in a cold ZIO JVM: delivery at 639 ms for a 600 ms deadline |
| 016 PhysicalLinkTagsAtArrival (LF DistributedCountPhysical, centralized) | The one value (sent 20 ms, tagged at arrival) had to arrive before the 100 ms timeout; a cold loaded JVM lost it | LF's own 1 s timeout (next value at 1020 ms): 970 ms of slack |
| 016 HorizonOnDemand, 017 NetOnDemand | "Each tick within 40 ms of its physical time" measured the receiver's own lag | No timeout; the receiver requests stop at its 100 ms tick; the idle sender never ends, so without pulls the run blocks |
| 019 TardyMessageIsFault (guarded pipeline, 60 ms latency) | Tardiness needs the sink to be ahead of the message; a sink lagging 60 ms got every value on time | Sender holds its only value (50 ms) until the sink's 60 ms tick opens a latch; the sink waits at 100 ms for `posted`; 400 ms of slack for a 0-latency delivery. Since 2026-12-29: sender body cost 400 ms, both physical times checked (340 ms slack), timeout 1 s |

Loaded proof: see [Log](../log.md) 2026-12-07 for the commands and counts.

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
- A loop's first run is a cold JVM; under load it lagged every message of a pipeline by more than
  150 ms. A start delay (`... and start delay 100 ms`) covers the build, not the first message
  path; anchoring deliveries to tags does.
- A scenario name in a `.feature` file can move: select by line, but check the summary line, and
  an Examples row line selects one example (a blank line selects nothing).
- `wait` is a member of every object: a lambda parameter named `wait` next to an import is
  "ambiguous" in Scala 3.
- `pkill -f <pattern>` matches the shell that runs it if the pattern is in its command line.
- After editing a nested `class Worker` next to a top-level `class Worker`, incremental compile
  can fail with "Reference to constructor proxy ... shadows outer reference"; `./mill clean
  core.test` fixes it (a clean build compiles).

## Closed: flaky real-time scenarios of 016, 017 and 019 (2026-12-06, closed 2026-12-07)

Found 2026-12-06 under 16 burners: 016 `DistributedLoopedPhysicalAction` (centralized),
016 `TagStartsAfterMaxwait` and 019 `UnhandledFederateFaultStopsFederation`. 9ab32ae fixed the
019 stop (it checks the stop-consensus bound) and 818d291 / `Runtime.onOwnThreads` the Typelevel
real-time bodies. On 2026-12-07 `./mill __.test` under a load average of 50 to 100 still failed
016 `TagStartsAfterMaxwait`, 016 DistributedCountPhysical (centralized), 019
`TardyMessageIsFault` (ZIO) and the new 016 `HorizonOnDemand` (13a7c5f); the table above has the
causes and fixes. `DistributedLoopedPhysicalAction` passed in the loaded full-suite run below.

## Closed: 019 stop consensus in fast mode (2026-12-29)

019 `UnhandledFederateFaultStopsFederation` (decentralized, fast mode, ZIO) failed with
`final tag (100000000, 0)`: 3 of 55 isolated runs after the functional DSL migration, 1 of 100
before (commit 57bb71e). Loop: the Cucumber CLI on the test classpath
(`./mill show features-zio.test.runClasspath`, expand `$WORKSPACE`/`$MILL_OUT`/`$HOME`, then
`java -cp ... io.cucumber.core.cli.Main --glue reactors.features.zio feature-file:LINE`).
Cause: in fast mode `src` runs free to the timeout. If it is still live at (100 ms, 0) when the
RTI's stop query comes, it answers its next tag (100 ms, 1); the RTI grants the largest answer, so
relay and sink run to the timeout. A resigned `src` is not asked (the case the old comment
named). Fix: the scenario runs in real time (relay fails at 30 ms, 70 ms of slack); 50 of 50
runs passed. Doc 019 explains the fast-mode race. Review round 2 (2026-12-29): the fast-mode
example is back with the assertion that holds in both cases (relay and sink end at one tag no
later than the timeout), and spec 019 states that the fast-mode stop tag follows the free-running
federates. Review round 3 (2026-12-29): root cause confirmed in reactor-c
(`handle_stop_request_message` counteroffers `current_tag` + 1 microstep; the RTI takes the
largest reply), so the race is upstream semantics, not an engine bug. Recorded as rule
`StopTagFollowsSourceProgress` (spec 019) with two fast-mode scenarios that fix each case by
platform costs (300 ms margins): src live at the timeout tag (end at (100 ms, 0)) and src ended
before the fault (end at one tag before 100 ms, the old strict check).

## Loaded loop 2026-12-29 (013, 014, 015, 019 after the maxwait wake fix)

See [Log](../log.md) 2026-12-29 "deflake loop" for the command, the load and the counts. 013
Tardy (both) and 015 MessageCrosses run under the virtual clock now (exact tags); the loop
covered the real-clock ones: 014 restarted in time and slow reaction elsewhere, 019 real-time
stop, the four StopTagFollowsSourceProgress examples, 019 tardy (slow guarded pipeline, 100 ms
latency).

Loop without a test file: the Cucumber CLI on `./mill show features-<family>.test.runClasspath`
(strip the `ref:<hash>:` prefixes, expand `$WORKSPACE`, `$MILL_OUT`, `$HOME`), several
`file:LINE:LINE` targets per JVM, one JVM per iteration (every iteration a cold JVM). A test file
in the repo would be picked up by other agents' `./mill __.test` in a shared worktree.

## Open (2026-12-08)

- 031 `CommandLineOverride` ("time overrides of an action and of a deadline", upstream CCliTest)
  failed once on ZIO in `./mill features-typelevel.test + features-zio.test` with 32 burners
  (load average about 45): `Expected expect_violation=0 but got 1`, so a deadline was missed
  under load. Not yet looped or analysed.

## See Also

- [Property-Based Testing](property-based-testing.md)
- [Deterministic Supervision](../project/deterministic-supervision.md)
- [Federation Implementation](../project/federation-implementation.md) (timing margins of 016)
- [Implementation Gotchas](../scala/implementation-gotchas.md)
