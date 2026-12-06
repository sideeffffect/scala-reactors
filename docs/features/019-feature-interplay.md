# Feature Interplay

Mutations, supervision, enclaves, watchdogs and federation were built one by one. This feature
says how they compose. A mutation may run in an enclave, next to watchdogs, and inside a
federate. A reactor created by a mutation can be supervised. A restart restores the declared
structure. A fault that no supervisor handles stops the whole federation. Connections between
enclaves and between federates stay static.

| Artefact | Path |
|---|---|
| Spec | [`specs/019-feature-interplay.allium`](../../specs/019-feature-interplay.allium) |
| Scenarios | [`features/019-feature-interplay/`](../../features/019-feature-interplay/) |
| Code | `modules/core/src/reactors/Engine.scala` (`Scheduler.commit`, `restructure`, `startTree`, `raise`, `fireWatchdog`, `claimExpired`), `Model.scala` (`Reactor.restoreDeclared`, `Supervisor.supervised`), `Mutation.scala` (`Change.Supervise`, `Mutation.supervise`, `StructureLog`), `Assembly.scala` (`supervisorChildren`, `edgeBetween`) |
| Programs | `modules/core/test/src/reactors/InterplayPrograms.scala`, `FedPrograms.scala`; example `modules/examples-common/lf/ResilientFederation.lf` and its DSL twin `modules/examples-common/test/src/examples/ResilientDsl.scala` |
| Steps | `modules/features/test/src/reactors/features/steps/InterplaySteps.scala` |
| Wiki | [Feature Interplay](../../wiki/project/feature-interplay.md), [Deterministic Supervision](../../wiki/project/deterministic-supervision.md), [Mutations](../../wiki/reactors/mutations.md), [Federation Implementation](../../wiki/project/federation-implementation.md) |

Related features: [012 Mutations](012-mutations.md), [013 Supervision](013-supervision.md),
[014 Watchdogs](014-watchdogs.md), [015 Enclaves](015-enclaves.md),
[016](016-federation-decentralized.md) and [017](017-federation-centralized.md) Federation.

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
  Stopped --> Declared: restoreDeclared + reassemble + start fresh\n(dynamic children dropped without shutdown,\ndeleted declared children back)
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
- **UnhandledFederateFaultStopsFederation**: a fault no supervisor handles stops the federation.
- **TardyMessageIsFault**: a tardy link message is a `Tardy` fault of a supervised receiver,
  with the intended tag; the supervisor decides, and may escalate beyond the federate. A message
  on time is no fault; nor is a tardy message to an unsupervised receiver (its `tardy` handler or
  body runs, [016](016-federation-decentralized.md)).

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
- **Faults in a federate are faults even without a supervisor.** Throwing in one federate process
  would leave the others waiting; a stop request ends all of them at one tag.
- **Static boundaries.** Coordinators keep upstream sets, link ids and maxwait per enclave from
  the initial assembly; dynamic cross-enclave edges would need a protocol to add links at a tag.
