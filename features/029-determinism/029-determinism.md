# Determinism

The reactor model promises that a program and its inputs fix what the program does. This feature
says what "what it does" means (the **observer**), states the promise as invariants over the ways a
run can be executed, and checks that the tests of the promise **can fail**: a mutant scheduler that
ignores the precedence graph must be caught.

| Artefact | Path |
|---|---|
| Spec | [`features/029-determinism/029-determinism.allium`](029-determinism.allium) |
| Scenarios | [`features/029-determinism/determinism.feature`](determinism.feature) |
| Code | `modules/features/test/src/reactors/features/Determinism.scala` (`Observer`, `ScheduleExplorer`, `SchedulePolicy`, `RandomFederation`), `modules/core/test/src/reactors/RandomNetworks.scala` (generator, reference simulator, `RNode` body `delay`), `modules/crosscheck/test/src/crosscheck/DeterminismCross.scala` (`@cross`), `modules/examples-common/lf/LogicalExecutionTime.lf`; engine: `Engine.scala` `nextBatch`, `commit` |
| Wiki | [Deterministic Concurrency](../../wiki/determinism/deterministic-concurrency.md), [Formal Verification of Reactors](../../wiki/determinism/formal-verification-of-reactors.md), [Precedence Graph](../../wiki/reactors/precedence-graph.md), [Logical Execution Time](../../wiki/concurrency/logical-execution-time.md) |

## The observer

```mermaid
flowchart LR
  run["RunResult<br/>trace in commit order"] --> group["group by tag<br/>(tags in order)"]
  group --> sort["inside a tag: sort reactions by name;<br/>sort each reaction's writes by port"]
  sort --> obs["observation =<br/>lines + final tag + unhandled faults"]
  run --> raw["raw trace<br/>(commit order)"]
```

- **RunObserved**: a run is observed as its **canonical trace**: for each tag in tag order, the
  set of executed reactions, each with the values it wrote to ports (compared by their text);
  then the final tag and the faults without a supervisor.
- Order inside a tag is not observed. Two reactions of one tag are either ordered by the
  precedence graph (the program fixes the order, so it carries no information) or independent
  (their order is free). This is the notion of "same" of the Lean proof: two executions that reach
  the same tag with the same progress are in the same state (Rossel et al. 2023, Theorem 2).
- The **raw trace** (commit order) is kept to show that it can differ while the observation does
  not.

## How a run can be executed

```mermaid
flowchart TD
  prog["program + inputs"] --> ex{"execution"}
  ex --> w["workers 1..8"]
  ex --> s["schedule seed:<br/>order in which workers take ready reactions"]
  ex --> d["body durations<br/>(virtual or real)"]
  ex --> f["runtime family<br/>Typelevel / ZIO"]
  ex --> t["transport latency and jitter<br/>(federations)"]
  w & s & d & f & t --> obs["observation"]
  obs --> same{"same for every execution?"}
```

The **schedule explorer** (`ScheduleExplorer`) is a test-only driver of the shared engine. It
models a pool of `workers` workers in virtual time: each reaction body takes a random duration, and
a seed chooses durations and the order in which workers take ready reactions. It runs one of three
policies:

| Policy | What it does | Expected |
|---|---|---|
| `LevelBarrier` | the runtime's own: one level at a time; writes commit after the level | same observation |
| `AnyTopologicalOrder` | one reaction at a time, in a random order that respects the precedence graph (not the levels), each committed at once: the execution of the Lean semantics | same observation, other raw trace |
| `IgnorePrecedence` (mutant) | every triggered reaction at once, whatever its level; each reads at its start and commits at its end | must be caught |

```mermaid
sequenceDiagram
  participant W1 as worker 1
  participant W2 as worker 2
  participant E as engine
  Note over W1,E: IgnorePrecedence, 2 workers, tag g
  E->>W1: writer (level 0) starts
  E->>W2: reader (level 1, uses writer's port) starts
  W2-->>E: reader reads: absent
  W1-->>E: writer commits 1 (too late)
  Note over E: observation differs from the reference
```

## Rules

- **MutantIsDetected**: on random networks of up to 30 nodes, with 2 to 8 modelled workers and
  random body durations, the determinism check (each node fires as in the reference simulator)
  **fails** for `IgnorePrecedence`; the failure is a wrong trace, not an exception. The same check
  **passes** for `LevelBarrier`. With one worker the mutant is right on the writer/reader program
  and wrong with two workers: so the worker-count tests can fail.
- **IndependentReactionsCommute** (Lean Lemma 2, "Independent Reaction Swap"): any order that
  respects the precedence graph gives the reference trace and the runtime's observation, for any
  network and seed; on two independent writers, some seed gives another raw trace. An order that
  breaks the graph can read an absent value.
- **LetOutputAtFixedDelay**: logical execution time needs no construct. In
  `LogicalExecutionTime.lf` a task takes 3 ms of real time per 10 ms period (`@wcet(work)`: a cost
  the platform waits after the pure body, see [LF to Scala Generator](../023-lf-scala-generator/023-lf-scala-generator.md));
  its output goes through
  `after 10 ms`, so the actuator sees it at exactly 10, 20, 30, 40 ms (real-time run).

## Invariants

| Invariant | Scenario of this feature | Also proven by |
|---|---|---|
| **RepeatedRunsAgree** | 3 runs with 4 workers (random real delays before bodies): one observation; 3 runs with 1 worker: one raw trace | 015 `OneTracePerProgram` |
| **WorkerCountIrrelevant** | networks of up to 30 nodes, 1–8 workers, before a quarter of the bodies the worker parks up to 200 µs of real time (`BodyTime.Jitter`, seeded per run; bodies stay pure), so parallel bodies start and end in a random order | 004 `WorkersDoNotChangeTheTrace` (8 nodes), 028 `RuntimesAgree` (conformance programs, 1 and 4 workers) |
| **ScheduleAndBodyDelaysIrrelevant** | explorer `LevelBarrier`, 1–8 modelled workers, any seed, bodies of 0–5 µs virtual | 007/009 virtual-clock scenarios (seeded `TestControl` / `VirtualClock`) |
| **FamiliesAgree** | `@cross`: Typelevel and ZIO in one JVM, networks of up to 30 nodes, 1–8 workers | 028 `RunMatchesReference` (golden traces), `MixedFederationMatchesTwin` |
| **TransportJitterIrrelevant** | one federate per node (up to 6), 0–500 µs random latency per frame, decentralized and centralized | 016 `DecentralizedEqualsTwin`, 017 `CentralizedEqualsTwin`, 018 `TcpEqualsInMemory`, `InOrderPerPair` |
| **TraceEqualsReferenceSemantics** | networks of up to 30 nodes, 4 workers, vs the reference simulator | 004 `RuntimeEqualsReferenceSimulator` (8 nodes), 008 `RealTimeMatchesFastMode` |
| **PlacementIrrelevant** | an enclave per node (up to 12 nodes, 1–4 workers, random real delays before bodies); a federation whose link `after 11 ms` maps two sender microsteps to one receiver tag, 20 runs per coordination with 0–500 µs latency | 015 `OneTracePerProgram`, 016 `DecentralizedEqualsTwin`, 017 `CentralizedEqualsTwin` |

### A bug this feature found

With `after d` (d > 0) a link drops the microstep: the sender's `(t, 0)` and `(t, 1)` both land at
`(t + d, 0)` at the receiver. In one program the engine piles them up (the second goes to
`(t + d, 1)`). Federated, the receiver could process `(t + d, 0)` after the first message and
before the second, so the second message was tardy and the trace differed from the reference (2–4
of 20 runs, decentralized and centralized). Two fixes in the shared engine:

- **Safe to process is strict** (reactor-c `lf_delay_strict`): with upstream completed tag `l` and
  link delay `d`, a tag `g` is safe only when `g < (l + 1 microstep) + d`; it was `g <= l + d`.
  The same in the RTI grant (`Rti.scala`, `byLtc`) and in the decentralized coordinator
  (`Engine.scala`, `Coordinator.canProcess`).
- **The sender piles up**: the coordinator remembers the last tag it sent on each link and moves a
  colliding message one microstep later, as the single-program engine does; its absent horizon is
  never below that tag.

```mermaid
sequenceDiagram
  participant S as sender n3
  participant R as receiver n2
  S->>R: (3 ms, 0) value, after 11 ms -> (14 ms, 0)
  Note over R: old rule: LTC (3 ms, 0) + 11 ms = (14 ms, 0), safe: process
  S->>R: (3 ms, 1) value -> (14 ms, 0): tardy
  Note over S,R: fix: safe only below (3 ms, 1) + 11 ms; sender piles up to (14 ms, 1)
```

Random networks: up to 30 nodes (004 uses 8), timers, logical actions, delayed and undelayed
connections, backward edges with a positive delay, pure and imperative reactions, nodes inside
composites (up to two levels, pass-through ports). The federated and enclave placements put every
node at the top (a federate or an enclave per node), so they use networks without composites.

## Deviations from upstream

- **The observer is a choice.** LF defines determinism over the values of signals at tags (Lee
  2021; thesis ch. 2), not over a trace format. This project observes, per tag, the set of executed
  reactions with their writes. It is finer than port values (it sees which reactions ran) and
  coarser than commit order (it ignores the free order of independent reactions).
- **The explorer models parallelism; it does not create races.** Real threads are tested by the
  worker-count scenarios with random real delays before bodies (`BodyTime.Jitter`). A mutant on real threads would fail only with some
  probability; the explorer makes the mutant test deterministic.

## Not covered (deliberately)

These LF concepts have no feature. Each has an argument; none is needed for determinism of the
Scala runtime.

| Concept | Why not | Where it would go |
|---|---|---|
| `lf_async` / `lf_await` (C, Python, 2026) | It suspends a reaction across tags and lets other reactions of the reactor run meanwhile: reactions stop being atomic, by design. In the Scala runtime a reaction body is a plain function; a suspended body would need a continuation (a fiber per reaction) and a new rule for triggers that arrive while it is suspended (C drops them). The same effect is available deterministically with a feedback connection `after d` (the handbook's own explanation of `lf_await`). | 002-reactions + 008, if ever |
| Formal verification (UCLID5 LF Verifier, Lean proofs) | A model checker for C reaction bodies (an ANTLR C subset) does not apply to Scala bodies; the Lean semantics is a separate mechanization. This project tests the Lean lemmas instead: Lemma 2 (independent reaction swap) is the `AnyTopologicalOrder` property above, Theorem 2 is the observer equality. | 029 (property tests only) |
| Tracing (`tracing: true`, `trace_to_csv`, Chrome trace) | The runtime always records a logical trace (`RunResult.trace`, `RunConfig.trace`), which the features use as the observer. Binary LF trace files and physical-time trace points are tooling, not semantics. | — |
| Target properties `scheduler`, `single-threaded`, `logging` | `scheduler` (NP, GEDF_NP, adaptive) and `single-threaded` choose how reactor-c runs a level; they change only speed, which is the claim of this feature (`workers` is the Scala counterpart, 1 = single-threaded). Deadline priority (GEDF: a reaction with an earlier inferred deadline goes first; `DeadlinePriority.lf`, `DeadlineInherited.lf`) is in the engine for every value of `workers` (009 `DeadlinePriority`, `Scheduler.Priority`); it orders independent reactions, which this observer does not see. `logging` is diagnostic output. The validator accepts and ignores them. | 008 target options |
| Clock synchronization (`clock-sync`, PTP/NTP) | Federates of this project run in one JVM or on one host in the tests; they share the clock. Clock-sync error is one more term of the CAL latency (`L = O + X + N + E`), which `maxwait` and the transport tests already cover; decentralized coordination stays correct for any error that the safe-to-process offsets cover. | 016 |
| LET constructs | Not needed: `after` gives logical execution time (rule `LetOutputAtFixedDelay` and the example). The "generalized LET" runtime optimisation (a worker skips barriers until `t + LET`) is a speed-up, not semantics. | 029 (example) |
