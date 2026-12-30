# Feature Interplay

Mutations, supervision, enclaves, watchdogs and federation were built one by one. This feature
says how they compose. A mutation may run in an enclave, next to watchdogs, and inside a
federate. A reactor created by a mutation can be supervised. A restart restores the declared
structure. A fault that no supervisor handles stops the whole federation, unless the federate
fails alone (`OnUnhandledFault.FailFederate`, as reactor-c). Connections between
enclaves and between federates stay static.

| Artefact | Path |
|---|---|
| Spec | [`features/019-feature-interplay/019-feature-interplay.allium`](019-feature-interplay.allium) |
| Scenarios | [`features/019-feature-interplay/feature-interplay.feature`](feature-interplay.feature) |
| Code | `modules/core/src/reactors/Engine.scala` (`Scheduler.commit`, `restructure`, `startTree`, `raise`, `fireWatchdog`, `claimExpired`), `Instance.scala` (the immutable instance tree), `Mutation.scala` (`Change.Supervise`, `Mutation.supervise`, `StructureLog`), `Assembly.scala` (`supervisorChildren`, `edgeBetween`) |
| Programs | `modules/core/test/src/reactors/InterplayPrograms.scala`, `FedPrograms.scala`; example `modules/examples-common/lf/ResilientFederation.lf` and its DSL twin `modules/examples-common/test/src/examples/ResilientDsl.scala` |
| Steps | `modules/features/test/src/reactors/features/steps/InterplaySteps.scala` |
| Wiki | [Feature Interplay](../../wiki/project/feature-interplay.md), [Deterministic Supervision](../../wiki/project/deterministic-supervision.md), [Mutations](../../wiki/reactors/mutations.md), [Federation Implementation](../../wiki/project/federation-implementation.md) |

Related features: [012 Mutations](../012-mutations/012-mutations.md), [013 Supervision](../013-supervision/013-supervision.md),
[014 Watchdogs](../014-watchdogs/014-watchdogs.md), [015 Enclaves](../015-enclaves/015-enclaves.md),
[016](../016-federation-decentralized/016-federation-decentralized.md) and [017](../017-federation-centralized/017-federation-centralized.md) Federation.

## Interaction matrix

| Pair | Behaviour | Scenarios (program) |
|---|---|---|
| Mutation × watchdog | Armed watchdogs survive a reassembly; created ones fire; deleted ones never; real time gives the fast-mode tags | watchdog nursery (fast, real time, blocked timer thread) |
| Mutation × enclave | Mutations inside an enclave give the trace without enclaves | enclave bank |
| Mutation × enclave edges | Connecting across enclaves, deleting a reactor connected to another enclave, creating a reactor that contains an enclave: rejected | connect across enclaves, … |
| Mutation × supervision | A created reactor can be supervised; a deleted child is not restarted; a failed mutation is a fault; a restart restores the declared structure; rest-for-one follows start order | supervised created child, one-for-all …, fickle host, pool host, crew, supervised bank |
| Mutation × federation | Mutations and supervision inside federates give the trace without federates (in memory and TCP, both coordinations) | federated supervised bank |
| … cross-federate connect | A fault; the federation stops | thief federation |
| Supervision × federation | A tardy link message is a `Tardy` fault of a supervised receiver; an escalation beyond a federate stops the federation | guarded pipeline, escalating federation |
| Deadline × federation | A reaction with a deadline runs before an independent one of a lower level in a federate, after the links read up to its level are known; both coordinations (scenarios in 016 and 017) | DeadlinePriorityFederation |
| All together | ResilientFederation example | ResilientFederation |

## Restart restores the declared structure

```mermaid
stateDiagram-v2
  [*] --> Declared: constructor (snapshot at first seal)
  Declared --> Mutated: mutations create / delete / connect
  Mutated --> Mutated: more mutations
  Mutated --> Stopped: fault, supervisor restarts the subtree
  Stopped --> Declared: re-elaborate the definition + reassemble + start fresh\n(dynamic children dropped without shutdown,\ndeleted declared children back)
```

Example (`pool host`): `Pool` declares `fixed`, creates `w0`, `w1`, … every 10 ms, and deletes
`fixed` at 10 ms. Its timer reaction throws at 30 ms. The restart at (30 ms, 1) brings `fixed`
back, drops `w1`, `w2`, `w3`, and starts again from `w0`.

```mermaid
gantt
  title pool host (fast mode, timeout 45 ms)
  dateFormat x
  axisFormat %L ms
  section fixed
  declared, deleted at 10 ms :0, 10
  restored at (30 ms, 1)     :30, 45
  section dynamic
  w0 w1 w2 w3 created       :0, 30
  crash at 30 ms, restart   :milestone, 30, 0
  w0 w1 again               :30, 45
```

## Rest-for-one and start order

Rest-for-one restarts the failed child and every child started after it. The start order is
declared children first, then dynamic children in `Mutation.supervise` order (Erlang/OTP).

```mermaid
flowchart LR
  a[a: declared] --> b[b: declared] --> d1[d1: supervised at startup] --> d2[d2: supervised at startup]
  b -. "b fails: restart b, d1, d2" .-> d2
```

## Faults in federates

A fault without a supervisor in a federate becomes `unhandled`, a trace entry, and a stop request
at the next microstep. Stop consensus then ends every federate at one tag;
`Engine.checkUnhandled` (and `runFederation`) fails with "unsupervised fault at". The stop tag is
the largest of the requested tag (the fault's tag plus one microstep) and, for each federate, the
tag it had begun when the stop query reached it plus one microstep (reactor-c counteroffer,
`handle_stop_request_message`). A federate without a logical upstream (here `src`; `sink` follows it)
runs free in real time, as far as physical time took it; the requester may lag physical time
without bound (CPU load, class loading in a cold JVM: a first run saw `esc` send its request
at 70 ms of physical time, while `src` was at 50 ms). So the scenarios check what the rules fix,
not a window of one period: every federate ends at one tag (t, 1), t on the 10 ms timer grid,
at or above the requested time, and no later than the physical time the run took (no
real-time federate begins a tag before physical time reaches it). A stop that is ignored ends at
the timeout, (500 ms, 0), and fails the microstep check.

```mermaid
sequenceDiagram
  participant Esc as federate esc
  participant RTI
  participant Src as federate src
  participant Sink as federate sink
  Note over Esc: worker fails at 20 ms,<br/>supervisor escalates beyond the top
  Esc->>RTI: StopRequest((20 ms, 1))
  RTI->>Src: StopQuery
  RTI->>Sink: StopQuery
  RTI->>Esc: StopQuery
  Src-->>RTI: StopReply
  Sink-->>RTI: StopReply
  Esc-->>RTI: StopReply
  RTI->>Src: StopGranted(max)
  RTI->>Sink: StopGranted(max)
  RTI->>Esc: StopGranted(max)
  Note over Src,Sink: all end at one tag; unhandled = [Escalated(main.esc, …)]
```

A federate that has already ended (reached its timeout and resigned) is not asked: the RTI waits
only for live federates. In fast mode a free-running source can so end at the timeout while the
others stop at the consensus tag. But a source that is still live at the timeout tag answers the
stop query with its next tag, so the consensus tag is then the timeout: in fast mode the stop tag
depends on how far the source has run (rule **StopTagFollowsSourceProgress**; reactor-c's
federate makes the same counteroffer and its RTI also takes the largest reply).

```mermaid
flowchart TD
  f["relay fails at 30 ms<br/>StopRequest((30 ms, 1))"] --> q{"src when the<br/>StopQuery reaches it"}
  q -- "resigned (ended at 100 ms)" --> a["not asked<br/>stop tag from relay and sink<br/>(before 100 ms)"]
  q -- "live at (100 ms, 0)" --> b["replies (100 ms, 1)<br/>stop tag = timeout<br/>relay and sink end at (100 ms, 0)"]
  q -- "live at (t, 0), t < 100 ms" --> c["replies (t, 1)<br/>stop tag before 100 ms"]
```

The scenarios check, in real time, that relay and sink stop at one tag before the timeout (the
query must reach src before the timeout tag: with timeout 1 s the stop round has 970 ms; with
100 ms it had 70 ms, and a loaded cold JVM gave the timeout tag in 1 of 14 loop runs, both examples), and in fast mode, that they stop at one tag no
later than the timeout. Two fast-mode scenarios fix each case with costs of the platform
(`BodyTime.Virtual` on the real clock, 300 ms margins): with src live at the timeout tag (its body
at 100 ms takes 600 ms, relay's body at 20 ms takes 300 ms) relay and sink end at (100 ms, 0);
with src ended before the fault (relay's body at 20 ms takes 300 ms) they end at one tag before the
timeout. An earlier fast-mode check "before the timeout" without these costs failed about 1 run in
20 (1 in 100 before the functional DSL): it raced src's end against the stop query.

### A federate that fails alone

Stopping the whole federation is this project's default (deterministic supervision). The upstream
behaviour is reachable per federate: `Federate(r, onUnhandledFault = OnUnhandledFault.FailFederate)`,
in LF `@on_unhandled_fault("fail_federate") r = new R()` (rule UnhandledFaultFailsOnlyItsFederate). Then an unhandled fault fails that federate's run, as
in a program without federates. reactor-c does the same on a fatal error: the federate exits and
sends `MSG_TYPE_FAILED` (`lf_terminate_execution`, `send_failed_signal`).

- The failing federate sends `Failed` to the RTI and closes its connections
  (`FederateLink.fail`).
- The RTI counts it as resigned and grants the others again
  ([018](../018-transports/018-transports.md) FailedFederateResigns). A decentralized peer gets the end of the
  connection (`Lost`) and assumes every input from it absent (018 LostConnectionResigns).
- Messages it sent before the failure arrive first (FIFO), so its inputs to the others are
  absent only after its last message.
- The other federates run to their own end. `runFederation`/`federationResults` no longer cancel
  them when one fails: they wait for all, then fail with `FederationFailed(failed, results)`,
  which holds the error of each failed federate and the results of the others (reactor-c's RTI
  exits with an error code).

```mermaid
sequenceDiagram
  participant Src as src (10 ms ticker)
  participant Relay as relay (FailFederate)
  participant RTI
  participant Sink as sink
  Src->>Relay: 0, 1, 2
  Relay->>Sink: 0, 10, 20
  Src->>Relay: 3 (30 ms)
  Note over Relay: reaction throws, no supervisor
  Relay->>RTI: Failed(relay)
  Relay--xSink: connection closes (Lost)
  Note over RTI: relay resigned, grants again
  Src->>Sink: 3 ... 10 (to the timeout)
  Note over Sink: input from relay absent after 20 ms;<br/>ends at (100 ms, 0) with src
```

Scenarios: the failing-relay federation, in memory and over TCP, fast mode and real time, both
coordinations; the same program with the default policy stops the federation instead (real time
and fast mode, see above).

## ResilientFederation

`modules/examples-common/lf/ResilientFederation.lf` (decentralized, fast, timeout 90 ms) uses all
features at once:

- `src` sends 3, 13, 2, 1, 0, 4, 5, 6 every 5 ms.
- `pool` (`@maxwait(10 ms)`): a bank that spawns a job per request with a `mutation`, under
  `@supervise`. Job 13 throws at startup: `Crashed(main.pool.bank.r1, …)` at (5 ms, 1). The bank
  restarts with its declared structure. Every other request is answered with 2 × req, 5 ms later.
- `ctl` (`@maxwait(forever)`): primary and backup with a watchdog. The primary hangs from 40 ms;
  the watchdog expires at (55 ms, 1); the backup's commands apply from 60 ms.

The Scala DSL twin (library `DynamicBank`) gives the same trace.

## Rules

- **WatchdogSurvivesReassembly**: a reassembly keeps armed watchdogs of reactors that still exist.
- **BoundaryChangeRejected**: a mutation that changes an enclave or federate boundary is rejected.
- **FailedMutationIsFault**: an exception or a rejected change in a mutation of a supervised
  reactor is a `Crashed` fault; without a supervisor the run fails.
- **CreatedChildSupervised**: `Mutation.supervise` adds a created reactor to a supervisor; a
  deleted child is not restarted.
- **RestartRestoresDeclared**: a restart restores the declared structure.
- **RestForOneFollowsStartOrder**: rest-for-one restarts only children started after the failed
  one, declared before dynamic.
- **UnhandledFederateFaultStopsFederation**: with the default policy, a fault no supervisor
  handles stops the federation.
- **StopTagFollowsSourceProgress**: in fast mode, a free-running federate that is live at the
  timeout tag when the stop query reaches it moves the stop tag to the timeout (reactor-c's
  counteroffer); one that has ended does not.
- **UnhandledFaultFailsOnlyItsFederate**: with `FailFederate`, such a fault fails only its
  federate (`Failed` to the RTI); the others run on, its inputs absent after its last message.
- **TardyMessageIsFault**: a tardy link message is a `Tardy` fault of a supervised receiver,
  with the intended tag; the supervisor decides, and may escalate beyond the federate. A message
  on time is no fault; nor is a tardy message to an unsupervised receiver (its `tardy` handler or
  body runs, [016](../016-federation-decentralized/016-federation-decentralized.md)). The scenario makes the message tardy with
  a body cost, not with latency: the sender's body for its only value (50 ms) takes 400 ms
  (`BodyTime.Virtual` on the real clock), so the value leaves at 450 ms, when the sink (maxwait 0)
  has passed 60 ms unless it lags its clock by 340 ms; the scenario checks both physical times. With
  60 ms of latency, a sink that lagged its clock by 60 ms on a loaded machine got every value on
  time (2026-12-07). An earlier version held the value with latches in the bodies; bodies are pure
  now. The scenario of an unsupervised receiver uses latency: every link message takes 300 ms
  (timeout 1 s), so a message is tardy unless the sink (maxwait 0) lags its clock by 300 ms; with
  100 ms of latency a loaded cold JVM got no tardy message (1 of 50 loop runs, 2026-12-29).

Invariant **CompositionEqualsTwin**: mutations in an enclave or in federates give the trace of the
program without enclaves or federates, for 1 and 4 workers and over any transport.

## Deviations from upstream

There is no upstream for this composition: LF has no supervision, and its enclaves and federates
are static. The decisions and their arguments:

- **Restart restores the declared structure.** Erlang/OTP restarts a child from its child spec;
  the dynamic children of a restarted supervisor are gone. Modal reactors' reset returns a region
  to its initial state. Keeping dynamic children would keep state from before the restart.
- **Rest-for-one order = start order**, as in OTP: declared children, then dynamic ones.
- **A rejected mutation of a supervised reactor is a crash**, rolled back like a crashed reaction.
- **Faults in a federate stop the federation by default.** reactor-c fails only the federate
  (`MSG_TYPE_FAILED`); the others run on. This project's default instead requests a stop, so all
  federates end at one tag, as one program with an unhandled fault ends (013). The reactor-c
  behaviour is the per-federate policy `OnUnhandledFault.FailFederate` (section above). LF has no
  syntax for it. This project writes it as the attribute `@on_unhandled_fault("fail_federate")` on
  a federate: the validator checks it ([022](../022-lf-validator/022-lf-validator.md)), the generator reads it
  ([023](../023-lf-scala-generator/023-lf-scala-generator.md)) and the exporter writes it ([024](../024-lf-exporter/024-lf-exporter.md)).
- **The fast-mode stop tag of a federation follows the free-running federates**
  (StopTagFollowsSourceProgress). This is reactor-c's stop consensus, unchanged: a federate past
  the proposed tag answers its current tag plus one microstep (`handle_stop_request_message`), and
  the RTI grants the largest reply. It is listed here because it is the one place where this
  project's fast mode is not deterministic, unlike enclaves: there a stop acts as a connection with
  the stop lookahead from every enclave to every other one (015 FastStopAfterLookahead, a
  deviation from reactor-c). Not extended to federates, because that would hold every federate
  back by the lookahead against every other one, a coordination (and a delay) that LF federations
  do not have, and it would change the stop tag of every federated program. A change that makes a
  federate at its timeout tag answer like a resigned one would remove the timeout outcome, but not
  the dependence on timing (a live src at (t, 0) still answers (t, 1)), and it would deviate from
  reactor-c in real time too.
- **Static boundaries.** Coordinators keep upstream sets, link ids and maxwait per enclave from
  the initial assembly; dynamic cross-enclave edges would need a protocol to add links at a tag.
