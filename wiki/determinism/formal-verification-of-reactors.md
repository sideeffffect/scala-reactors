# Formal Verification of Reactors (Lean Semantics, LF Verifier)

> Sources: Rossel, Lin, Lohstroh, Castrillon, Goens (VSTTE), 2023-10; Lin, Manerkar, Lohstroh, Polgreen, Yu, Jerad, Lee, Seshia (TECS/EMSOFT), 2023-09-09; lf-lang/reactor-model repository, collected 2026-12-02; first-hand tests (feature 029), 2026-12-06
> Raw: [Rossel VSTTE 2023](../../raw/papers/2023-10-01-rossel-provable-determinism-software-cps-vstte.md); [LF Verifier paper](../../raw/papers/2023-09-09-lin-towards-building-verifiable-cps-lingua-franca.md)

## Overview

Two lines of formal work exist for reactors. (1) **Mechanized semantics**: Rossel et al. give the
first small-step operational semantics of the reactor model in the Lean theorem prover and prove
**progress** and **determinism** (repo `lf-lang/reactor-model`). (2) **Model checking of
programs**: the LF Verifier (Lin et al.) turns an LF program with `@property` annotations into
an axiomatic model for the UCLID5 engine (Z3 backend) and checks Safety MTL properties by bounded
model checking, with a computed bound on the completeness threshold. Both rely on the same fact:
the reactor semantics is deterministic, so the model can be derived from the program itself.

## Lean mechanization (Rossel et al. 2023)

Repository: <https://github.com/lf-lang/reactor-model> (Lean 4; `lean-toolchain` is
`leanprover/lean4:v4.24.0-rc1` as of 2026-12-02; last push 2025-10-08). Earlier version:
Rossel's bachelor thesis "Provable Determinism in Reactors", TU Dresden, 2021.

**Objects** as a hierarchy of Lean type classes, each adding axioms:

1. `Reactor`: a partial accessor `get?` for components (ports, state, actions, reactions,
   nested reactors) by kind and ID.
2. `Hierarchical`: IDs are unique; every component has exactly one membership path from the
   root, so nesting is a tree.
3. `Proper` reactors add:
   - **Unique inputs**: no two reactions write the same input port.
   - **Ordered priorities**: reactions in one reactor are totally ordered if they share an
     effect, or share a state variable that at least one of them writes.
   - **Valid dependencies**: sources/effects only within the scopes listed in
     [Reactor Formalization](reactor-formalization.md).
- A reaction is `(sources, effects, triggers ⊆ sources, priority, body)`. The body maps source
  values to a list of **changes** (port writes, state writes, action schedules), a form of
  algebraic effects. State variables are explicit sources/effects.
- Connections are relay reactions with a priority incomparable to all others.
- Physical actions are omitted: their tags are inputs, so they do not affect determinism.
- Mutations exist as objects but are ignored by the execution relation.

**Execution state**: `State(α) = { rtr : α, tag : Tag, progress : Set ID, events : ID → Tag → Option Value }`.

**Rules** (small-step relation `↓`):

- `skip-step`: if reaction `n` is **allowed** (all its dependencies are in `progress`, `n` is
  not) and not triggered, add `n` to `progress`.
- `exec-step`: if `n` is allowed and triggered, apply its changes, then add it to `progress`.
- `time-step`: if all reactions are processed (state **closed**), move to the next tag with
  an event, clear `progress`, clear ports, load action values for that tag, keep state.
- The choice among allowed reactions is nondeterministic. This models concurrency.

**Dependency relation** `n1 <r n2`: same reactor and higher priority; or an effect of `n1` is a
source of `n2` (not via state variable); or transitive closure.

**Theorems**:

- *Progress*: a **finite** proper reactor can always take a step from any non-terminal state
  **iff** its dependency graph is acyclic. So rejecting causality loops is necessary, not only
  sufficient.
- *Determinism*: `s ↓* s1`, `s ↓* s2`, `tag(s1) = tag(s2)`, `progress(s1) = progress(s2)`
  implies `s1 = s2`. Finiteness is not needed here.
- Proof idea: executions alternate "all instantaneous steps of a tag" and one time step. Time
  steps are deterministic. Instantaneous determinism follows from the **independent reaction
  swap** lemma: two adjacent steps of independent reactions can be swapped with the same end state.
- Corollary: executions synchronize at every time step (diamond shape). Open problem stated by
  the authors: allow reordering across tag barriers while keeping determinism.

Findings reported: the earlier denotational definitions were imprecise about priority ordering
of reactions with shared effects and about state variables as dependencies. Most proof effort
went into the frame problem (what does not change when a reaction applies its changes).

## LF Verifier (Lin et al. 2023)

- Goal: "design for verification". The model is generated from the implementation, so model and
  code cannot drift.
- User adds an `@property` annotation with three parameters: a name, the tactic (only `bmc`),
  and a Safety MTL formula. (Exact syntax is in the paper's Figure 1; the text extraction lost it.)
- Property types: state properties, dataflow properties (reaction invocations within time
  bounds), and mixed. Example: `G[0,10ms]((lidar_reaction && F[0](requestStop == 1)) ==> F[0,55ms](brakesApplied == 1))`.
- Translation: an **axiomatic** model over a trace of reaction invocations (event-based semantics
  from Sirjani et al.). Because it encodes the semantics rather than one runtime, results are
  sound for all valid LF runtime implementations.
- Completeness threshold: computed from a **state space diagram** (nodes = tag, reactions
  invoked, pending events). It bounds the number of reaction invocations in the property's time
  window. Checking up to that bound proves the property.
- Toolchain: Xtext LF parser, ANTLR4 C parser for reaction bodies (a subset of C), UCLID5, Z3.
- Evaluation: 22 LF programs sampled from real applications and from Erlang, Lustre, actor and
  RTOS benchmarks; 21 checked
  automatically. The failure (TrafficLight) used C outside the supported subset.
- Future work: slicing away irrelevant reactors; assume-guarantee compositional reasoning.
- Follow-up: Shaokai Lin's PhD thesis "Verifiable Cyber-Physical Systems" (UC Berkeley,
  EECS-2026-211); "Verify Engineering Models, not Scientific Models" (Lin & Lee, LNCS 15560, 2025). Not read here.

## Other verification work (listed, not read in depth)

- Hayeß, "Verifying the Rust Runtime of Lingua Franca", MSc thesis, TU Dresden, 2023.
- Sirjani, Lee, Khamespanah, "Verification of Cyberphysical Systems", Mathematics 2020 (Timed
  Rebeca and LF).
- Bateni et al., "Risk and Mitigation of Nondeterminism in Distributed CPS", MEMOCODE 2023.
- Kim & Kim, "Deterministic Modeling and Simulation of Fault-Tolerant Real-Time Software", ESL 2025.

See [Reactor Papers](reactor-papers.md) for links.

## Relevance for the Scala 3 project

- The Lean `State` and three rules are a compact executable spec. A Scala reference interpreter
  could follow them 1:1 and serve as a test oracle for an optimized scheduler.
- The swap lemma gives a property test: any linear extension of the precedence order must give
  the same state after each tag.
- Progress theorem: cycle detection at assembly time is not optional.
- Reaction bodies as functions returning a list of changes (not side-effecting) fit a pure-FP
  Scala design well, and they are exactly what the proof needs.

## How the project tests the Lean results (feature 029, 2026-12-06)

- **Observer = Theorem 2's notion of "same".** `Observer.canonical` (in
  `modules/features/test/src/reactors/features/Determinism.scala`) groups the trace by tag and
  sorts inside a tag (reactions by name, writes by port), then adds the final tag and unhandled
  faults. Order inside a tag is not observed: precedence fixes it or the reactions are independent.
- **Swap lemma as a property.** `ScheduleExplorer` drives the shared engine in virtual time with
  N workers and seeded body durations. Policy `AnyTopologicalOrder` runs one reaction at a time in
  a random linear extension of the precedence graph (the Lean execution); it gives the same
  observation as the runtime's `LevelBarrier`, with a different raw trace.
- **Mutant.** Policy `IgnorePrecedence` (every triggered reaction at once) must change the
  observation; the scenario fails if it does not, so the explorer can see a wrong schedule.
- The same observer compares workers 1..8, both runtime families, enclaves vs one program, and
  federations under transport jitter vs their single-program twin. That last comparison found the
  colliding-microstep bug ([Federation Implementation](../project/federation-implementation.md)).
- Spec, document, scenarios: `features/029-determinism/029-determinism.allium`, `features/029-determinism/029-determinism.md`,
  `features/029-determinism/` ([Allium Features](../project/allium-features.md)).

## Open questions

- Could the Scala runtime be specified in a way that reuses the Lean model (e.g. differential
  testing against an executable Lean semantics)?
- How to extend the proof to mutations, deadlines and federated execution?

## See Also

- [Deterministic Concurrency](deterministic-concurrency.md)
- [Reactor Formalization](reactor-formalization.md)
- [Fixed-Point Semantics of Reactors](fixed-point-semantics.md)
- [Precedence Graph](../reactors/precedence-graph.md)
- [Allium Features](../project/allium-features.md)
- [Scala Design Options](../project/scala-design-options.md)
- [Reactor Papers (bibliography)](reactor-papers.md)
