# Feature Interplay: Mutations, Supervision, Enclaves, Watchdogs, Federation

> Sources: First-hand implementation and tests, 2026-12-06; Erlang/OTP docs (living); Lohstroh, 2020; Schulz-Rosengarten et al., 2023-01-23
> Raw: [OTP supervisor](../../raw/concurrency/2026-12-06-erlang-otp-supervisor-behaviour.md); [Modal reactors](../../raw/papers/2023-01-23-schulz-rosengarten-et-al-modal-reactors.md)

## Overview

Mutations, supervision, enclaves (with watchdogs) and federation were built separately and
first excluded each other. Since 2026-12-06 they compose. A mutation may run in an enclave, next
to watchdogs, and inside a federate. A reactor created by a mutation can be supervised. A
restart restores the declared structure. A fault without a supervisor in a federate stops the
whole federation through stop consensus (default), or fails only that federate
(`OnUnhandledFault.FailFederate`, reactor-c behaviour). Connections between enclaves and federates stay
static. Code: `modules/core/src/reactors/Engine.scala` (`Scheduler.commit`, `restructure`,
`applyChanges`, `finishMutations`, `rebuild`, `remap`, `startTree`, `raise`, `fireWatchdog`),
`Mutation.scala` (`Restructure.restore`, `Change.Supervise`, `Mutation.supervise`,
`StructureLog`), `Instance.scala` (`Instance`, `Elaborate.tree`), `Assembly.scala`
(`supervisorChildren`, `edgeBetween`, `findWatchdog`).

## Interaction matrix

| Pair | Behaviour | Tests (`features/019-feature-interplay/` scenarios, both families, formerly `InterplayContract`; `crosscheck`) |
|------|-----------|-----------------------------------------------------------|
| Mutation × watchdog | Armed watchdogs survive a reassembly; created reactors' watchdogs work; a deleted reactor's watchdog never fires; real time gives the fast-mode tags | "a reassembly keeps armed watchdogs…", "(real time): watchdog handler threads across reassemblies", "(real time): a blocked watchdog timer thread neither loses nor moves expiries"; crosscheck `watchdog-nursery` |
| Mutation × enclave | Mutations inside an enclave; trace equals the program without enclaves (workers 1 and 4) | "mutations inside an enclave give the trace…"; crosscheck `enclave-bank` |
| Mutation × enclave edges | Connect/disconnect across enclaves, deleting a reactor with a cross-enclave connection, creating a reactor that contains an enclave: rejected | "connections between enclaves are static" |
| Mutation × supervision: created child | `Mutation.supervise(sup, child)` (OTP `start_child`) | "a reactor created by a mutation can be supervised"; crosscheck `supervise-created` |
| … deleted child | No longer in the supervisor's children; not restarted by one-for-all | "one-for-all restarts dynamic children; a deleted child is not restarted"; `delete-supervised`, `one-for-all-dynamic` |
| … mutation fails | Exception in the body or a rejected change → `Crashed` fault; changes rolled back | "an exception or a rejected change in a mutation is a fault"; `mutation-fault` |
| … restart of a subtree | Declared structure restored: dynamic children dropped without shutdown, deleted declared children back, connections as declared | "restart restores the declared structure"; `restart-restores` |
| … rest-for-one | Order = start order: declared children, then dynamic ones in `supervise` order | "rest-for-one follows start order…"; `rest-for-one-dynamic` |
| … DynamicBank | A crashing responder restarts the bank empty | "a dynamic bank under a supervisor restarts empty…"; `supervised-bank` |
| Mutation × federation | Mutations inside federates (in memory, TCP, mixed runtimes) | "(c): mutations and supervision inside federates give the twin's trace" (+ tcp); `@cross` scenario of feature 028 (bank federation split over both runtimes; was `CrossFederationSuite`) |
| … cross-federate connect | Rejected: "crosses federates (A, B)"; the federation stops | "a connection across federates is rejected; the federation stops" |
| Supervision × federation: tardy | A tardy link message is `Fault.Tardy` of the supervised receiver | "(real time): a tardy link message is a Tardy fault of the receiver" |
| … local handling | Faults handled inside the federate; trace equals the twin | FedBank tests above |
| … escalation beyond the top | `RunResult.unhandled`, stop consensus, all federates end at one tag; `runFederation` fails | "(c): an escalation beyond a federate stops the federation" (+ tcp) |

## Example: all features together

`modules/examples-common/lf/ResilientFederation.lf` (decentralized, fast, timeout 90 ms):

- `src` (Requests) sends 3, 13, 2, 1, 0, 4, 5, 6 every 5 ms.
- `pool` (`@maxwait(10 ms)`): a `Bank` that spawns a `Job` per request with a `mutation` (the LF
  form of `DynamicBank`) under `@supervise(children = "bank", max_restarts = 5, within = 1 sec)`.
  Job 13 throws at startup: `Crashed(main.pool.bank.r1, …)` at (5 ms, 1); the bank restarts
  with its declared structure and state (`spawned` back to 0, so the next job is `r0` again).
  All other requests are answered with 2 × req 5 ms later.
- `ctl` (`@maxwait(forever)`): Primary/Backup with a watchdog and a supervisor with
  `on_watchdog_expired = "reset(Degraded)"`. The primary hangs from 40 ms; the watchdog armed at
  30 ms expires at (55 ms, 1); the backup's commands are applied from 60 ms.

Tests (feature 027, `features/027-examples/`, on both families; was `ExamplesContract`): behaviour; the Scala DSL twin
`modules/examples-common/test/src/examples/ResilientDsl.scala` (library `DynamicBank`, same
names and reaction order) gives the same trace; LF → Scala → LF and formatter round trips;
validator. The `@cross` scenario "each federated example gives one trace on both families in memory"
(feature 028, run by `crosscheck`; was `CrossFederationSuite`) compares the two families.

Since 2026-12-06 the interplay tests are the scenarios of `features/019-feature-interplay/`
(spec `features/019-feature-interplay/019-feature-interplay.allium`, steps `InterplaySteps.scala`), which also run
ResilientFederation and its DSL twin. They keep every old case and add two: an exception in a
mutation without a supervisor fails the run, and a guarded pipeline in fast mode gets no `Tardy`
fault. The old enclave-bank test compared only milliseconds; the scenario pins the answer at
(5 ms, 1).

## Decisions

- **Restart restores the declared structure.** OTP restarts a child from its child spec (the
  `init` of a fresh process); dynamic children of a restarted supervisor are gone. Modal
  reactors' reset likewise returns a region to its initial state. So `startTree` first rebuilds
  the `Instance` tree with `Restructure.restore` (each declared child kept or elaborated again
  from its immutable definition with `Elaborate.tree`; dynamic children and mutation-added
  supervisors dropped), reassembles, then starts the subtree fresh (2026-12-29: no undo code, P5). Dropped dynamic children get no shutdown: they were already stopped
  one microstep earlier (as an OTP shutdown of a dying supervisor's children, without
  `terminate` callbacks guaranteed).
- **Rest-for-one order = start order** (OTP): declared children first, then dynamic ones.
- **Rejected mutation of a supervised reactor = crash.** Mutations are applied per reaction in
  rid order, each reassembled and rolled back on rejection, before any effect of the level
  commits (`restructure`). The failed reaction then has no effect, like any crashed reaction.
- **Faults in a federate are faults even without a supervisor** (`faultable`): an exception that
  would kill one federate process now becomes `unhandled`, a trace entry `unhandled -> fault`,
  and `requestStop(next microstep)`. Every federate ends at the consensus tag. The alternative
  (throw in one federate) left the others waiting or cancelled them in an undefined state.
  Since 2026-12-06 that alternative is reachable and sound, as the reactor-c behaviour, per
  federate: `OnUnhandledFault.FailFederate` throws, the federate sends `Failed`, the RTI resigns
  it, peers see `Lost`, and the runners wait for the others before they raise
  `FederationFailed` (spec 019 `UnhandledFaultFailsOnlyItsFederate`;
  [Federation Implementation](federation-implementation.md)).
- **Enclave and federate boundaries are static.** Coordinators keep upstream sets, link ids and
  maxwait per enclave from the initial assembly. Dynamic cross-enclave edges would need a
  protocol to add upstream links at a tag (open question).
- **Element identity, not ids, crosses threads.** Remote messages carry the source and
  destination `Port`; watchdog generations are keyed by `Watchdog`; supervision plans hold
  `Reactor`s. Only link edge ids travel in frames: they are stable because the federation's own
  connections are first in edge order (`Assembly.reassemble` checks it).

## Rejected alternatives

- Keep "no mutations with enclaves/watchdogs": blocks mutations in federates (federates are
  enclaves).
- Restart keeps dynamic children: they would hold state from before the restart; OTP and modal
  reset semantics both say "initial".
- Re-run all mutations up to the restart tag to rebuild the structure: needs a replay log, and
  the result equals the declared structure anyway for a fresh state.
- A global lock around every tag of every enclave: removes enclave parallelism.

## Concurrency design

- `StructureLog` (one per top-level reactor, shared by all enclaves and, in one JVM, federates)
  serializes declaration changes and reassemblies. Each records the reactors it touched; a
  scheduler whose program is older reassembles `touched ∪ since(version)`, so incremental DAG
  contributions of other enclaves' reactors are refreshed. Entries all registered schedulers
  have seen are pruned.
- A `ReentrantReadWriteLock` per scheduler: real-time watchdog handlers hold the read lock,
  `remap` the write lock. Handler effects that can wake a driver (`requestStop`, schedules) run
  after the locks are released: a zio-blocks wake may drive the loop inline on the waker's
  thread, which would then deadlock on the write lock.
- `Coordinator.addPhysicalSource` when a created reactor brings a physical action or watchdog to
  an enclave; it republishes at once. `Assembly.hasMutations` makes every link pullable and every
  federate floor-bounded, because a mutation can add a physical source.

## Bugs found and fixed

- `Coordinator.sendLink` read the destination of a scheduler's edge with its own (static) port
  ids; after a mutation in a federate, port ids differ → `IndexOutOfBoundsException`. Fix: look
  the link up by its stable id.
- Real-time watchdog expiries depended on handler-thread lag: a starved thread lost an expiry at
  the end of the run (seen once in three full `./mill __.test` runs) or moved it to a later
  microstep. Fix: the loop claims expiries before it begins a later tag (`Scheduler.begin`,
  `claimExpired`; see [Runtime Implementation](runtime-implementation.md)). Test "(real time): a
  blocked watchdog timer thread neither loses nor moves expiries" blocks `Engine.watchdogTimer`
  for the whole run; it fails without the fix.
- `LfExporter` left out `coordination: decentralized` (the generator's default until 2026-12-07; now centralized) although
  upstream LF defaults to centralized. Now always explicit.

## Flakiness runs (2026-12-06, after 886b64a)

Each iteration runs, in order:
`./mill runtime-zio.test.testOnly reactors.zio.ZioTcpFederationSuite reactors.zio.ZioFederationSuite reactors.zio.ZioInterplaySuite reactors.zio.ZioSupervisionSuite`,
the same four `reactors.Typelevel*Suite` in `runtime-typelevel`, then `./mill crosscheck.test`.
(These suites are scenarios of features 013–019 now; today run `./mill features-typelevel.test +
features-zio.test + crosscheck.test`.)

- 5 iterations in a row: 63 + 63 + 125 tests each, 0 failed.
- `./mill __.test` (all 45 suites in parallel, the load that showed the watchdog flake) 5 times
  in a row: 777 tests each, 0 failed.
- Before the watchdog fix: 6 targeted iterations clean, but 1 of 3 full runs failed (see Bugs).
- Independent re-check on main 8ea3f21: 1 of 7 full runs failed in the supervision Tardy test
  (an unsound test oracle, not an engine bug; see
  [Deterministic Supervision](deterministic-supervision.md) Gotchas). After the oracle fix:
  `./mill __.checkFormat && ./mill __.test` green (779 tests) and both supervision suites 5×
  green.

## Gotchas

- Fast-mode decentralized stop lands at the largest tag reached; a federate that finished the
  whole run before the stop query keeps its own final tag. Escalation/rejection federation tests
  therefore run in real time. This follows reactor-c (a stop reply is the current tag + 1
  microstep; the RTI grants the largest): spec 019 rule `StopTagFollowsSourceProgress` (2026-12-29),
  see [Skill: Deflake Real-Time Scenarios](../skills/deflake-real-time-scenarios.md).
- Real-time watchdog of a reactor deleted soon after: before the loop claimed lagging expiries,
  whether it fired first depended on physical lag. Now the logical expiration decides; the
  real-time `WdNursery` test asserts the fast-mode tags exactly.
- A run with a timeout ends at `(last event, +1)` when nothing is left before the timeout; a
  restart test's shutdown tag is that tag, not the timeout.

## Open questions

- Dynamic connections between enclaves/federates (needs coordinator protocol changes).
- Restart of a dynamic child whose constructor arguments came from a request: today the same
  object restarts with its declared structure; OTP `temporary`/`transient` restart types are not
  modelled.
- Cost: every reassembly still rebuilds id tables in O(program); with many enclaves the shared
  lock serializes them.

## See Also

- [Mutations in the Scala Runtime](../reactors/mutations.md)
- [Deterministic Supervision](deterministic-supervision.md)
- [Federation Implementation](federation-implementation.md)
- [Runtime Implementation](runtime-implementation.md)
- [Dynamism, Location Transparency and Supervision](../concurrency/dynamism-location-supervision.md)
