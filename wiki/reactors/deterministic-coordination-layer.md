# Reactors as a Deterministic Coordination Layer (Lohstroh, 2020)

> Sources: Marten Lohstroh, PhD dissertation talk "Reactors: A Deterministic Model of Concurrent Computation for Reactive Systems", UC Berkeley, 2020-12-04
> Raw: [dissertation talk transcript](../../raw/talks/2020-12-04-lohstroh-reactors-dissertation-talk.md)

## Overview

Marten Lohstroh's dissertation talk (73 min, video <https://www.youtube.com/watch?v=SebmjYDu86U>,
thesis: UC Berkeley tech report EECS-2020-235,
<https://www2.eecs.berkeley.edu/Pubs/TechRpts/2020/EECS-2020-235.html>) presents reactors as a
**deterministic coordination layer** that lives beside existing languages instead of replacing
them. Reactors mix ideas from synchronous languages, actors, OO, discrete-event systems,
distributed systems and HDLs. The key novelty is relating events across **two kinds of
timelines**: logical and physical. The talk covers the execution semantics, logical and physical
actions, deadlines, EDF scheduling, a bit-vector encoding of the dependency graph, early Savina
benchmark results against Akka, federated execution (centralized and PTIDES-style), and mutations.
Timestamps refer to the video. Committee: Edward Lee (advisor), Gul Agha, Sanjit Seshia, Alberto
Sangiovanni-Vincentelli; Carl Hewitt asked questions.

## Motivation [04:33–12:18]

- **Model of computation** = constraints that intentionally reduce the space of program behaviors
  so that a desired property holds by construction (Sangiovanni-Vincentelli's "freedom from
  choice"). Prefer this to "allow bad behaviors, then verify their absence". Lohstroh agrees with
  Lee's "The Problem with Threads".
- Determinism definition: given initial state and inputs, the model defines exactly one behavior
  (same as [Determinism as a Property of Models](../determinism/determinism-as-model-property.md)).
- **Computational vs reactive systems** [06:55]:

| | Computational (transformational) | Reactive |
|---|---|---|
| Goal | terminate with a result | maintain interaction forever; termination = fault |
| Correctness | input/output | traces of ongoing interaction |
| Composition | sequential or interleaved | true concurrency (not interruptible, not atomic) |
| Time | not semantic (slow = worse) | semantic (late = wrong, e.g. pedestrian detection) |

- Synchronous languages (Esterel, Lustre, Signal; SCADE in nuclear, aeronautics, rail) use semantic
  time to get determinism, but each is a full programming language. Reactors borrow from SCCharts
  (sequential constructiveness) and are a **sparse synchronous model** (Stephen Edwards' term)
  [09:13].
- Parallel and distributed computing "turned its back on determinism": actors, pub/sub, SOA are
  asynchronous. Example: a co-authored paper (with Christian Menard et al.) showed that an AUTOSAR
  Adaptive Platform demonstrator (automatic braking) is badly nondeterministic [10:29].
- **PL popularity contest** [13:03]: a new language rarely wins. So LF is a coordination layer;
  reaction bodies are verbatim target code (C, C++, TypeScript, Python in 2020).

## Toolchain [14:34]

LF source -> parse/validate (errors to the user) -> diagram synthesis in the IDE -> generate target
code + runtime -> target compiler (second validation step; its errors are also reported) ->
executable. See [Lingua Franca](lingua-franca.md).

## Logical vs physical time [15:45]

- Logical time advances in discrete ticks, and not before the work of the current tick completes.
  Simultaneity is absolute in logical time.
- Physical time increases continuously; simultaneity is relativistic and not useful for
  engineering.
- Reasons to relate the two: tag external stimuli, impose deadlines, distribute across locations,
  detect broken timing assumptions. See [Logical Time](../determinism/logical-time.md).

## Execution semantics in a nutshell [17:40]

- Values written to **ports** are events; events trigger **reactions**.
- Reactions in one reactor are **totally ordered**. If two are triggered at the same tag, the
  declaration order decides.
- Reactions must **declare** the ports they access; undeclared ports are not in scope (compile
  error). This is what makes dependencies explicit.
- Special triggers: **startup** (present only at the first instant) and **shutdown** (only at the
  last instant).
- One event can trigger several reactions. Not every reaction runs at every tag.
- If two reactions set the same port at the same tag, the **last written value wins**, and no
  downstream reaction runs before the value has settled (sequential constructiveness from SCCharts)
  [19:01].
- Hierarchy: reactors contain reactors; the container can have its own reactions.
- **Cycles in the port topology are allowed** if there is no cycle in the reaction dependencies.
- Reactions with no ordering or data dependency between them can run in parallel [20:17].
- To advance time you need a **logical action**: a reaction schedules it with an offset (example:
  20 ms); this creates a future event. A **timer** is shorthand for a periodic logical action
  (`timer t(0, 100 msec)`: offset, period) [21:42].
- `after` delays on connections are shorthand: an AST transformation inserts a delay reactor that
  uses a logical action [22:48].
- Demo: timeout 1 s, timer period 100 ms, delay 50 ms. `lfc` generates C plus runtime, then GCC.
  Printed logical times are exact; physical times are approximate, because **an event is not
  released until physical time has passed its tag**. Precision-timed hardware (FlexPRET, Patmos)
  would make them closer.
- Lohstroh's formal reactor tuple [57:00]: inputs, outputs, actions, state, reactions, mutations,
  contained reactors, a priority function, startup and shutdown triggers.

Full model: [Reactor Model](reactor-model.md).

## Physical actions [23:55]

- Example: Sensor -> Analysis -> Actuator. The sensor starts a thread that reads the keyboard and
  schedules a **physical action** `response` on each key press.
- An asynchronous thread has no well-defined logical time. So a physical action takes its tag
  **from the physical clock**.
- This does not break determinism: the tag is a measurement and therefore an **input**, like the
  value. The system reacts deterministically to these inputs (assuming reactions themselves are
  deterministic) [25:19].

## Deadlines [25:41]

- A deadline is a predicate checked when the reaction is triggered and ready to run.
- Rule: if `current logical time + deadline > current physical time`, the normal reaction runs;
  otherwise the **deadline handler** runs instead (deadline miss).
- Logical time does not advance during a chain of reactions at one tag, so the sensor's tag is
  still the current logical time at the actuator.
- Demo: analysis busy-waits 500 ms every other trigger, deadline 500 ms, so misses alternate.
- Interpretation: deadline handlers are **fault handlers**. Nondeterminism here comes from outside
  LF semantics (broken execution-time assumptions). To avoid misses you need WCET estimates
  [27:57].

## Scheduling and parallelism [28:53]

- The runtime's `select` step picks a ready reaction (not blocked by reactions it depends on).
  The C runtime uses **EDF**: the ready reaction with the earliest deadline first. Not preemptive:
  reactions run to completion [45:37]. (2020 state. Today EDF is the opt-in
  `GEDF_NP` scheduler and the default is NP; see [LF Schedulers](../scheduling/lf-schedulers.md).)
- A multi-threaded runtime maps independent reactions to different threads. This gives
  deterministic parallelism automatically.
- Weakness: a **barrier** at the end of each tick. If some reactions are much slower, threads idle.
- Escape: **physical connections** (`~>`) give the receiving event a physical-time tag. This
  creates asynchrony and nondeterminism "by choice". Implemented by an AST transformation with a
  physical action. Cost: scheduling a physical action takes the event-queue **mutex**; lock
  contention is a "performance killer" [30:01].

## Dependency checks at runtime: level + chain ID [31:24]

- Graph search at runtime to test "does reaction X depend on Y?" is too expensive.
- Each reaction gets a **level** = length of the longest directed path to a node with no
  dependencies (example: F reaches A in 3 steps, but via E in 4, so level 4).
- Each reaction gets a **chain ID** bit vector: one bit per chain (path) in the graph. A node on
  every chain has all bits set.
- Two reactions with different levels may still run concurrently if `idA & idB == 0` (they are on
  disjoint chains). So: same level -> independent; different level and disjoint chains ->
  independent; otherwise respect level order [32:59].
- Scala note (assumption): this maps to `Long` or `BitSet` IDs computed once at assembly time.
  See [LF Schedulers](../scheduling/lf-schedulers.md).

## Early performance results (preliminary, 2020) [33:07–37:29]

- Savina actor benchmarks (Rice University). Compared with **Akka** (Scala, JVM).
- **Ping-pong** (runtime overhead): LF C runtime about **30x faster than Akka**. No parallelism
  possible; the single-threaded runtime is fastest; multi-threaded overhead is minimal.
- **Trapezoid** (master/worker): LF **2–3x faster**. The C++ runtime (Christian Menard) beat the C
  runtime; unexplained. C++ benchmarks by Hannes Klein (master's thesis, TU Dresden).
- Scaling on a 6-core machine (chapter title says "24 hwt"): near-linear speedup up to the number
  of cores.
- Other benchmarks were less good and not yet analyzed. Lock contention on the event queue and
  reaction queue is a clear issue. Current numbers: [LF Performance](../scheduling/lf-performance.md).

## Mutations [35:30]

- Actors can pass references and change who they talk to. Reactors cannot: they write to ports
  and do not control who listens.
- **Mutations** = special reactions with a privileged API: create, delete, connect, disconnect
  contained reactors.
- Determinism is kept by **extra dependencies**: the contents of a reactor cannot react during or
  ahead of a mutation that might change that content.
- Status in 2020: experimental; needed for some Savina benchmarks. See
  [LF Advanced Features](lf-advanced-features.md).

## Federated execution [37:29–42:07]

- A federated program maps top-level reactors to hosts. An AST transformation replaces cross-host
  connections with network send/receive. The code generator emits one binary per federate plus a
  shell script that ships them via SSH and starts them.
- Many observers = many timelines. Discrete-event semantics still holds if every observer sees all
  events in tag order. TCP/IP ordering is only point-to-point, which fails at **merge points**.
- **Centralized coordination** (implemented in 2020): a generated central entity (the RTI) routes
  messages and grants time advances. Risk: bottleneck and single point of failure. Lee: it is
  modeled after **HLA** (distributed discrete-event simulation); the difference is that physical
  time forces progress [1:12:08].
- **Decentralized coordination** (PTIDES, similar to Google Spanner): each federate advances its
  own time. Question: given tag t, how long (physical time) to wait so that no message with a
  smaller tag can still arrive? Needs the topology (LF has it) plus bounds on **execution time,
  network latency and clock synchronization error**. Violations are detectable because messages
  carry tags.
- "Assumptions = determinism": determinism holds under quantifiable assumptions. Logical `after`
  delays can reduce or remove the wait and make the safe-to-process analysis more modular [41:22].
- Restriction: scheduling a logical action from an asynchronous thread is disallowed in federated
  execution (one federate could lag arbitrarily and stall the others) [1:09:36].
- Details: [Federated Execution](../scheduling/federated-execution.md).

## Future work listed in 2020 [42:07]

Thorough performance evaluation and tracing tools; robust distributed execution (federates can
disappear unnoticed in decentralized mode); built-in clock synchronization instead of relying on
PTP; security of federations; full mutations; precision-timed hardware (Patmos, FlexPRET with its
deadline instruction); **preemptive** EDF via more threads than cores plus priority changes;
integrated WCET analysis for early feedback.

## Q&A highlights [48:25]

- **Reaction order scope** (Chris Gill): declaration order matters only inside one reactor.
  Inheritance lets a reactor extend one from another file. Pain point: declaration order can create
  reaction cycles that need reordering; the diagram tool (Alexander Schulz-Rosengarten) shows and
  filters the cycle [50:39].
- **What is "state"?** (Sanjit Seshia): explicitly declared reactor state; state transitions are
  observed from the start to the end of a tick. Arbitrary C code can subvert the model; Rust would
  give stronger guard rails. Lee: you must define *behavior*; register-level transitions and
  reactor state variables are different levels [55:41].
- **Actors** (Carl Hewitt): the critique of actors is not fully correct; the train-doors example
  can be done with actors; modularity, robustness and performance are the real issues. But actor
  work has neglected time, especially the time of external inputs [1:00:46].
- **Granularity of determinism** (Gul Agha): a standard actor is deterministic per message; arrival
  order causes nondeterminism. Reactors raise the granularity: they fix the scheduling between
  groups of actors and push nondeterminism to external inputs. Lohstroh agrees; the gain is that
  you can define system boundaries and regression-test a whole subsystem [1:02:02].
- **Fault recovery**: deadline handlers allow a response, but recovery in federated settings is an
  open question. Unlike a database, you cannot undo a moving train; you need hard preemption of
  actuations [1:04:33].
- **Multiscale time** (Agha): hierarchies of time scales could extend the two-level model. Being
  tethered to physical time solves many problems [1:08:20].

## Relevance for the Scala 3 project

- Coordination layer idea: in Scala, reaction bodies could be ordinary Scala functions (or
  effects), while the reactor graph is the coordination layer. This mirrors LF's verbatim target
  code.
- Mandatory port declarations = explicit dependency sets. In Scala they could be typed parameters
  of the reaction (assumption), so undeclared access does not compile.
- "Event not released before physical time reaches its tag" needs a clock abstraction (for example
  cats-effect `Clock` / `Temporal.sleep`) to keep the runtime testable under `TestControl`. See
  [JVM Reactor Landscape](../scala/jvm-reactor-landscape.md) and
  [Scala Design Options](../project/scala-design-options.md).
- The 30x Akka result is from 2020, preliminary, and measured against the JVM; newer numbers are
  in [LF Performance](../scheduling/lf-performance.md).

## Open questions

- Partly resolved (2026-12-02): the current reactor-c HEAD uses levels only, with no chain IDs.
  It is not known if a released version ever used chain IDs. See
  [LF Schedulers](../scheduling/lf-schedulers.md).
- Resolved (2026-12-02): how did mutations end up in LF after 2020? Only reactor-ts has runtime
  mutations; other targets have none (lf-lang/lingua-franca#259 is open). See
  [LF Advanced Features](lf-advanced-features.md#mutations-typescript-only).

## See Also

- [Reactor Model](reactor-model.md)
- [Lingua Franca](lingua-franca.md)
- [LF Advanced Features](lf-advanced-features.md)
- [Determinism as a Property of Models](../determinism/determinism-as-model-property.md)
- [Fixed-Point Semantics of Reactors](../determinism/fixed-point-semantics.md)
- [Logical Time](../determinism/logical-time.md)
- [Reactor Papers](../determinism/reactor-papers.md)
- [LF Schedulers](../scheduling/lf-schedulers.md)
- [Federated Execution](../scheduling/federated-execution.md)
- [Models of Computation](../concurrency/models-of-computation.md)
