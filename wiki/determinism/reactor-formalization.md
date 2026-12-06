# Reactor Formalization (Tuples, Algorithms, Precedence)

> Sources: Lohstroh et al. (CyPhy), 2019-10-17; Lohstroh, PhD thesis, 2020-12-21; Rossel et al. (VSTTE), 2023-10
> Raw: [CyPhy 2019](../../raw/papers/2019-10-17-lohstroh-reactors-deterministic-model-cyphy.md); [PhD thesis](../../raw/papers/2020-12-21-lohstroh-phd-thesis-reactors.md); [Rossel VSTTE 2023](../../raw/papers/2023-10-01-rossel-provable-determinism-software-cps-vstte.md)

## Overview

The papers define a reactor as a tuple of identifier sets (ports, actions, state, reactions,
mutations, contained reactors) plus a priority function. Reactions are tuples of sources,
triggers, body, effects, schedulable actions and an optional deadline. The runtime is given as
reference algorithms: `set` (write a port), `schedule` (create a future event), building the
reaction graph, and `next` (advance to the next tag and run triggered reactions in precedence
order). This article collects the formal definitions in one place, with differences between
the 2019 paper, the 2020 thesis and the 2023 Lean model. The informal model is in
[Reactor Model](../reactors/reactor-model.md).

## Base sets and notation

- `Σ`: identifiers (no structure). `V`: values, untyped; `ε ∈ V` is the **absent** value.
- Tag set `G = T × ℕ`, lexicographic order. See [Logical Time](logical-time.md).
- Notation: for a list `x = (a, b)`, the symbol `a` is also the projection, so `a(x)`.
- `C(·)`: **container function**. Returns the reactor that contains a reactor, reaction,
  port or action; `⊤` for the top level. Well defined because all these sets are pairwise
  disjoint across reactors.

## Reactor

Thesis Definition 4 (CyPhy 2019 Definition 7 is similar):

`r = (I, O, A, S, N, M, R, P, {•, ⋄})`

| Element | Meaning |
|---------|--------|
| `I ⊆ Σ` | input ports |
| `O` | output ports |
| `A` | actions |
| `S ⊆ Σ × V` | state variables |
| `N` | reactions |
| `M ⊆ N` | mutations (reactions that may change structure) |
| `R` | contained reactors (hierarchy) |
| `P : N → 𝒫` | priority function |
| `•`, `⋄` | startup and shutdown triggers |

- Degree-0 (atomic) reactor: `R = ∅`. Degree-`n` reactor contains reactors of degree `< n`, at
  least one of degree `n−1`.
- CyPhy 2019 also had an explicit topology graph `G ⊆ ⋃O(r) × ⋃I(r)` (connections), with each
  input connected to at most one output. The thesis removes it: a connection is a **relay
  reaction** with priority `*`.
- Rule for relays: reactions in one reactor that share an effect port must be strictly ordered
  by priority.

## Priorities

- `𝒫 = ℤ⁻ ∪ ℤ⁺ ∪ {*}`. Order of `ℤ`, plus `p < *` for all `p ∈ ℤ⁻`, `* ≤ *`. `*` is
  incomparable with `ℤ⁺`.
- Mutations get negative priorities, ordinary reactions positive (or `*`). So all mutations of
  a reactor run before its reactions.
- `*` means "may run in any order, possibly in parallel": for reactions that touch no state
  (e.g. relays).
- In LF, priority = textual declaration order inside the reactor.
- Rossel 2023 makes priority an opaque partial order and requires a total order only between
  reactions that share an effect, or share a state variable that one of them writes.

## Ports and actions

- Port `p = (x, v)`. Helper maps: `N(p)` = reactions with `p` as a source; `N∨(p)` =
  reactions with `p` as an effect.
- Action (thesis Def. 8) `a = (x, v, o, d, s, p)`:
  - `o ∈ {Logical, Physical}`: origin. Logical actions are scheduled from reactions, relative to
    the current tag. Physical actions are scheduled asynchronously, relative to the physical clock.
  - `d ≥ 0`: minimum delay.
  - `s ≥ 0 or ⊥`: minimum spacing between successive events (`s = 0` means one microstep).
  - `p ∈ {Defer, Drop, Replace}`: spacing-violation policy (thesis 2020; current reactor-c also has `update`, see
    [Actions and Timers](../reactors/actions-and-timers.md)). Drop: ignore. Replace: update the
    pending event if not yet handled, else defer. Defer: move the tag so spacing holds.
  - `L(a)`: last scheduled event (bookkeeping).
- For a physical action, the **tag is an input** to the system, as well as the value.
- Minimum spacing exists to bound event rates, which schedulability analysis needs.

## Reaction

Thesis Definition 12: `n = (D, T, B, D∨, H, Δ, B_Δ)`

| Element | Meaning |
|---------|--------|
| `D ⊆ I(C(n)) ∪ ⋃_{r∈R(C(n))} O(r)` | **sources**: own inputs and outputs of contained reactors |
| `T ⊆ D ∪ A(C(n)) ∪ {•, ⋄}` | **triggers**: presence causes execution |
| `B` | body (target-language code) |
| `D∨ ⊆ O(C(n)) ∪ ⋃_{r∈R(C(n))} I(r)` | **effects** (antidependencies): own outputs and inputs of contained reactors |
| `H ⊆ A(C(n))` | schedulable actions |
| `Δ ≥ 0 or ⊥` | deadline on lag of logical behind physical time |
| `B_Δ` | deadline-miss handler body |

Runtime API available to a body: `currentTag`, `get`, `physicalTime`, `schedule`, `set`,
`requestStop`. These are the only ways to interact with other reactors.

Mutations (CyPhy 2019 Def. 10) have the same shape, but may only connect from their sources to
their effects, may schedule startup/shutdown of contained reactors, and may not read outputs of
contained reactors (that would create undetectable causality loops).

## Event, queues

- Event `e = (a, v, g)`: action (trigger), value, tag. Events are ordered by tag.
- `Q_E`: event queue of future events, popped by tag.
- `Q_R`: reaction queue for the current tag, popped by precedence.
- `S_D`: stack of defunct (deleted) reactors, removed after the tag completes.
- Implementations use priority queues for `Q_E` and `Q_R`.

## Algorithms (reference semantics)

`set(port, value)` (CyPhy Alg. 1, thesis Alg. 1): write the value, then add all reactions
triggered by the port, and by every port connected downstream of it, to `Q_R`.

`schedule(a, extraDelay, value)` (CyPhy Alg. 2, thesis Alg. 2), under one mutex shared with `next`:

```text
interval = d(a) + extraDelay
if origin(a) == Physical:      tag = (physicalTime() + interval, 0)
else if interval == 0:          tag = currentTag + (0, 1)          // one microstep
else:                           tag = (time(currentTag) + interval, 0)
replace an event of a with the same tag, else insert into Q_E    // 2019 version
```

(The current LF handbook instead bumps the microstep until the tag is free; see
[Logical Time](logical-time.md).)

`next()` (CyPhy Alg. 4): lock; wait until physical time `≥` time of the head of `Q_E` (a
timed wait that wakes up if `Q_E` changes); set the current tag to the head tag; clear all ports
and actions to `ε`; pop all events with that tag; unlock; write event values; put triggered
reactions in `Q_R`; then repeatedly run any reaction of `Q_R` that has no predecessor among the
pending or executing reactions, on any free worker thread, until `Q_R` and the executing set
are empty. A single global lock (only `t` and `Q_E` are shared) gives deadlock freedom.

## Reaction graph and precedence

Thesis Algorithm 9, `γ_N(r)`, built recursively over the hierarchy:

1. Union of the graphs of contained reactors.
2. Add the reactions of `r` as vertices.
3. Source edges: for each source port `p` of `n`, edges between `n` and the reactions that write `p`.
4. Effect edges: for each effect port `p` of `n`, edges between `n` and the reactions that read `p`.
5. Priority edges between reactions of the same reactor (`P(n') < P(n)`).
6. Mutation edges: the first reaction of each contained reactor depends on the last mutation up
   the hierarchy (`mut(r)`).

- Actions are **excluded** from the graph: they always schedule at least one microstep later.
- The graph must be **acyclic**; otherwise reject the program (causality loop). If acyclic, its
  reachability relation is a partial order.
- Definition 17 (precedence): `n' ≺ n` iff `(n, n') ∈ E⁺` (transitive closure). Edges point
  from dependent to dependency; precedence ("happens before") is the inverse view.
- A **port graph** `γ_P(r)` (thesis Alg. 10) gives a reactor's causality interface: which
  outputs depend on which inputs without delay. It lets a container check cycles without
  looking inside.
- The thesis proposes **levels** (topological depth) and **chain IDs** (Alg. 17-19) to test
  precedence cheaply at runtime. Current runtimes use only levels; reactor-c HEAD (2026-11) has no
  chain IDs. See [Precedence Graph](../reactors/precedence-graph.md) and [LF Schedulers](../scheduling/lf-schedulers.md).

## Differences between formalizations

| Aspect | CyPhy 2019 | Thesis 2020 | Lean (Rossel 2023) |
|--------|-----------|-------------|--------------------|
| Connections | topology graph `G` | relay reactions | relay reactions with incomparable priority |
| State | `S ⊆ Σ` | `S ⊆ Σ × V` | state variables are explicit sources/effects |
| Mutations | separate set `M` | `M ⊆ N` | present as objects, ignored in execution |
| Deadlines | not in reaction tuple | `Δ`, `B_Δ` | not modelled |
| Physical actions | yes | yes | omitted (tags are inputs) |
| Semantics | algorithms | algorithms + fixed point | small-step operational, mechanized |
| Acyclicity | assumed | assumed | not assumed; proven equivalent to progress |

Rossel et al. say the earlier denotational definitions are "imprecise" in places: priority
ordering between reactions with shared effects, and state variables as implicit dependencies.

## Notes for a Scala 3 implementation

- The reaction tuple maps directly to a Scala type:
  `Reaction(sources: Set[PortRef], triggers: Set[TriggerRef], effects: Set[PortRef], schedulable: Set[ActionRef], deadline: Option[Duration], body: Ctx => Unit)`.
  Typed ports could replace the untyped `V`.
- Build the reaction graph once at assembly time; reject cycles with a readable error.
- `*` priority (relays) can be removed by wiring connections directly, as the thesis remarks.

## Open questions

- Is the single global mutex of Algorithm 4 a bottleneck on the JVM? Compare with what the
  current runtimes do ([Reactor Runtimes](../scheduling/reactor-runtimes.md)).
- Do we need mutations at all for the first Scala version? They are outside the Lean proof.

## See Also

- [Reactor Theory: Gaps, Inconsistencies and Contradictions](reactor-theory-gaps.md)
- [Reactor Model](../reactors/reactor-model.md)
- [Precedence Graph](../reactors/precedence-graph.md)
- [Actions and Timers](../reactors/actions-and-timers.md)
- [Logical Time](logical-time.md)
- [Deterministic Concurrency](deterministic-concurrency.md)
- [Formal Verification of Reactors](formal-verification-of-reactors.md)
- [Scala Design Options](../project/scala-design-options.md)
