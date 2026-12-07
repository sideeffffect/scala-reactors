# Reactor Theory: Gaps, Inconsistencies and Contradictions

> Sources: [Reactor Formalization](reactor-formalization.md); [Formal Verification of Reactors](formal-verification-of-reactors.md); [Fixed-Point Semantics of Reactors](fixed-point-semantics.md); [Logical Time](logical-time.md); [Determinate vs Deterministic](determinate-vs-deterministic.md); [Action Collision Semantics](../reactors/action-collision-semantics.md); [Actions and Timers](../reactors/actions-and-timers.md); [Precedence Graph](../reactors/precedence-graph.md); [LF Advanced Features](../reactors/lf-advanced-features.md); [Mutations in the Scala Runtime](../reactors/mutations.md); [Dynamism, Location Transparency and Supervision](../concurrency/dynamism-location-supervision.md); [Federated Execution](../scheduling/federated-execution.md); [Federation Implementation](../project/federation-implementation.md); [Feature Review 2026-12](../project/feature-review-2026-12.md); "Deviations from upstream" sections of `docs/features/001`–`032`
> Raw: [lfc keepalive source](../../raw/lingua-franca/2026-12-06-lfc-keepalive-accommodation.md) (keepalive rows); otherwise compiled from the wiki articles and feature documents listed in Sources
> Archived: 2026-12-06

## Overview

Question: where is the Reactor theory incomplete, inconsistent or vague, and where do the
implementations contradict each other or the theory? Short answer: the core (tags, one-tag
execution, precedence, levels, determinism of the fixed point) is consistent and agreed. The
problems are at the edges. (1) No single formal definition covers the whole language: each
formalization drops a different part. (2) Action scheduling with `min_spacing` and same-tag
collisions has no agreed semantics; the thesis, the handbook, reactor-c and the other runtimes
all differ. (3) Modes, physical time, watchdogs, enclaves, federation defaults and mutations
are defined by code, not by theory, and the code disagrees with its own comments and docs.
The tables below list each point, its sources and this project's choice.

```mermaid
flowchart LR
  T["Theory<br/>(thesis 2020, CyPhy 2019,<br/>Lean 2023, fixed point)"]
  H["LF handbook"]
  C["reactor-c / lfc<br/>(reference target)"]
  O["reactor-cpp / -ts / -rs / -uc"]
  T -- "A: incomplete<br/>(deadlines, physical, mutations,<br/>modes, federation)" --> H
  T -- "B: Algorithm 2 vs merge" --> C
  H -- "C: doc vs code<br/>(modes, keepalive, defer)" --> C
  C -- "D: pile-up vs overwrite,<br/>deadline priority, modes" --> O
```

## A. The theory is incomplete

No formalization covers the full language. Each one drops a different part.

| Topic | Gap | Evidence |
|---|---|---|
| Scope of the proofs | The Lean proof (Rossel 2023) covers reactions, ports, logical actions, priorities. It omits deadlines, physical actions (tags are inputs), mutations (present as objects, ignored), federation, modes. The thesis has mutations and deadlines, but only as algorithms, not proofs. | [Reactor Formalization](reactor-formalization.md) "Differences"; [Formal Verification](formal-verification-of-reactors.md) open questions |
| Three formalizations disagree in shape | Connections are a graph `G` (CyPhy 2019), relay reactions (thesis), relays with incomparable priority (Lean). State is `S ⊆ Σ` vs `S ⊆ Σ × V` vs explicit sources/effects. Acyclicity is assumed (CyPhy, thesis) vs proven equivalent to progress (Lean). | [Reactor Formalization](reactor-formalization.md) |
| Earlier definitions are imprecise | Rossel et al. say the denotational definitions are "imprecise" on priority between reactions with shared effects, and on state variables as implicit dependencies. | [Reactor Formalization](reactor-formalization.md) |
| Fixed point and superdense time | The fixed-point theorem (generalized ultrametric) is stated for tags in general; how microsteps map into the metric is not written down in the sources read. Mutations (dynamic topology) are outside it; Lee says they need re-analysis. | [Fixed-Point Semantics](fixed-point-semantics.md) open questions |
| What "determinism" observes | LF promises determinacy of values at tags. No LF document fixes the observer (Lu & Scott terms). Lean compares whole states at equal tag and progress. Lee uses "deterministic" for a property of the model, others for unique internal execution. This project had to pick its own observer (feature 029). | [Determinate vs Deterministic](determinate-vs-deterministic.md); `docs/features/029-determinism.md` |
| `update` policy | Not in the thesis (only Defer, Drop, Replace). Defined by reactor-c code. Breaks `min_spacing`. Proposed fix (fall back to defer, lsk567) was implemented nowhere upstream; this project does it since 2026-12-07 (006). | [Action Collision Semantics](../reactors/action-collision-semantics.md) |
| Physical time | The model treats physical actions as external inputs. How to timestamp them (monotonic vs epoch clock), and what happens to a physical tag at or before the current tag, is runtime detail. reactor-c checks it only in debug builds. | [Logical Time](logical-time.md); `docs/features/007-physical-actions.md` |
| Fast mode | Undefined in theory. With physical connections, watchdogs, `maxwait`, enclaves, fast mode has no physical clock, so each runtime improvises. reactor-c's enclave stop tag in fast mode depends on thread timing (a determinism hole upstream). | `docs/features/003`, `014`, `015`, `016` deviations |
| Federation | Theory: PTIDES safe-to-process and the CAL theorem (worst-case bounds only, no distributions). The exact RTI algorithm with zero-delay cycles and PTAG exists only in `rti_common.c`; the Xronos paper predates PTAG. Starvation without `keepalive` is a FIXME in reactor-c (lfc's `FedGenerator` sets `keepalive` for every federate, so it does not arise from LF). | [Federated Execution](../scheduling/federated-execution.md); [CAL Theorem](cal-theorem.md) |
| Supervision, failure | No theory upstream. An exception ends the program; "node failure is a timing property" (Lee & Li 2026) covers only lateness. This project's supervision is an extension. | [Dynamism, Location Transparency and Supervision](../concurrency/dynamism-location-supervision.md); [Deterministic Supervision](../project/deterministic-supervision.md) |

## B. The theory and the docs are inconsistent with themselves

| Topic | Inconsistency | Evidence |
|---|---|---|
| `min_spacing` 0 vs none | Handbook 0.5–0.9: no min_spacing "is equivalent to" min_spacing 0 with defer. Lee's PR #536 (2025-07) removed this ("not quite the same"). Lee's review of PR #327 (2026-02) proposes the old sentence again. | [Action Collision Semantics](../reactors/action-collision-semantics.md) |
| `defer` on one handbook page | The page says defer gives "t_prev + min_spacing" and also "monotonically increasing tags". With min_spacing 0 the first rule gives t_prev itself, so not increasing. | same |
| Default policy | lingua-franca #1464: "everybody agrees replace should be the default" (2023). reactor-c #318: Lee refuses replace ("time travel"). Never settled; defer stays. | same |
| C test comment | `DelayedActionDuplicate.lf` says the default "should be the same as a(0, 0, "defer")" and "Receiver should get both"; explicit defer loses a value in reactor-c. | same |
| Modes and declaration order | lfc comment: no order edge across modes. lfc code: the test compares a reaction's mode with itself, so it always adds the edge. Handbook: modes "are always mutually exclusive". lfc therefore rejects loops that only this edge closes. | [Precedence Graph](../reactors/precedence-graph.md); `docs/features/004` |
| Default `maxwait` | Older papers say 0; reactor-c since PR #583 (2026-06) uses forever. | `docs/features/016` |
| Keepalive | Handbook: a program with physical actions does not starve. The runtime stops on an empty queue; lfc sets `keepalive` for every target except C++ and Rust (C, CCpp, Python, TS, uC; `Target.setsKeepAliveOptionAutomatically`), and not for an enclave connection although it holds a physical action. | `docs/features/007`, `008`, `015` |

## C. Implementations contradict the theory

| Topic | Theory | Implementation | Evidence |
|---|---|---|---|
| Deferred event, min_spacing | Thesis Alg. 2 l. 26: `max((L.t + s, 0), L + (0,1))`, never collides | reactor-c, reactor-uc: `(earliest, 0)`, no check; two events merge, one value lost (cases B, F, H). With s = 0 the tag can land before the current tag and stop the program. | [Action Collision Semantics](../reactors/action-collision-semantics.md); `docs/features/006` |
| Logical actions without min_spacing | Pile-up to the next free microstep | reactor-cpp, -ts, -rs: overwrite, last writer wins; reactor-uc keeps the first value. | same |
| `min_spacing` support | Part of the action definition | reactor-cpp rejects it on logical actions; reactor-ts and -rs accept and ignore it (`defaultMIT` 1 ns, "FIXME"). | same |
| Mutations | Thesis: mutations change contained reactors; Alg. 6 deletes recursively; declared ports only (rule L7) | reactor-ts: changes the program while the body runs, `delete` takes any reactor, recursion commented out; reactor-cpp only on a branch; reactor-c none. Rule L7 itself forbids wiring static children. | [Mutations](../reactors/mutations.md); `docs/features/012` |
| Mode history | Resume keeps the remaining delay | reactor-c resets the microstep to 0 (same tag only for timers and positive-delay actions). | `docs/features/010` |
| Watchdogs | Defined against physical time | reactor-c fires from a watchdog thread, so a starved thread makes expiry late (+1 microstep); expiry tag depends on load. | `docs/features/014` |
| Chain IDs | Thesis Alg. 17–19 | No runtime uses them (reactor-c HEAD 2026-11). | [Reactor Formalization](reactor-formalization.md) |

## D. Implementations contradict each other

| Topic | reactor-c | reactor-cpp | reactor-ts | reactor-rs | reactor-uc |
|---|---|---|---|---|---|
| Same-tag action collision | pile-up (no min_spacing); merge (with) | overwrite | overwrite | overwrite | keep first / overwrite, warn |
| Deadline priority (EDF in a level) | yes (ties: heap order) | no | no | no | no |
| Mutations | no | branch only | yes (unchecked, no re-sort of priorities) | no | no |
| Modes | yes | no | no | no | no |
| Keepalive with physical action | set by lfc | explicit | set by lfc | explicit | set by lfc |

reactor-c also disagrees with itself: `_lf_schedule_at_tag` (federated input, mode history)
piles up, `lf_schedule` with `min_spacing` merges. Row sources:
[Action Collision Semantics](../reactors/action-collision-semantics.md), `docs/features/009`,
[Reactor Runtimes Overview](../scheduling/reactor-runtimes.md), `docs/features/010`, `007`. The
handbook lists modes for C and Python only. reactor-c inputs keep their last value (persistent);
the other runtimes were not checked for this (`docs/features/002`).

## What this project decided

| Point | Choice | Why |
|---|---|---|
| Collisions, defer | Thesis Algorithm 2 (pile-up) | Only formal definition; defer must not lose events |
| `update` | remove the queued event, then defer against the one before it (since 2026-12-07; was reactor-c, min_spacing not kept) | No definition exists; keeps `min_spacing` and loses nothing |
| Order across modes | Follow the lfc comment, not its code | Exclusive modes never run at one tag |
| Bank members in modes | Keep the data edge | Members switch modes independently |
| Physical tag in the past | Always next microstep of the current tag | reactor-c checks only in debug builds |
| Fast mode | `maxwait` = forever; watchdog = logical event | No physical clock; keeps runs exact |
| Deadline ties | Reaction order | Heap order is not deterministic |
| Determinism observer | Per tag: set of reactions run and their writes | Upstream gives none |

Full arguments: each feature's "Deviations from upstream" section in `docs/features/`.

## Why these choices (and where they are not the best)

One ordered rule set explains every choice:

1. **Determinism first.** Equal inputs give an equal observation for any worker count, on both
   families, in fast and real time.
2. **No silent loss.** A value scheduled with `defer` reaches a reaction.
3. **A formal source wins over code.** Where the thesis defines a rule, follow it.
4. **Otherwise follow reactor-c**, the reference target, so that LF programs port unchanged.
5. **A deviation must not change an lfc-valid program's behaviour**, only accept more programs or
   close a hole. The LF→Scala generator restores lfc defaults (keepalive, `coordination` key).

| Choice | Rules | Cost / weak point |
|---|---|---|
| Pile-up (Alg. 2) | 2, 3; equal to reactor-c when no collision | A tag depends on queue state (cmnrd, #1464); the queue can grow |
| Comment, not code, for order across modes | 1 holds (exclusive modes never share a tag); 5: accepts more, fewer levels | lfc rejects some programs this accepts (one-way portability) |
| Data edge between bank members in modes | 1: lfc's dropped edge allows a race | None found |
| Past physical tag → next microstep | 1: tags must not go back | Tags in fast mode carry little meaning |
| Fast mode: `maxwait` forever, logical watchdog | 1: a finite value would depend on host speed; fast mode becomes exact simulation | Tardiness needs real time or latches to test |
| Deadline ties by reaction order | 1: heap order is arbitrary | None |
| Observer: per tag, reactions run + writes | Matches Lean Theorem 2; sees a wrong reaction with no visible write; allows legal parallel order | Ignores physical timing |
| Pure mutations at one point | 1: reactor-ts sandbox order is racy with workers | Less expressive than a sandbox |
| Faults at next microstep, logical restart window | 1: OTP's wall-clock window is not deterministic | Extension, no upstream |
| Explicit keepalive in the DSL | Clear termination; 5 via generator; federates always keep alive, as lfc (016 `FederateKeepsAlive`) | DSL users must set it for a single program with physical actions |

Not the best (yet): `update` copies reactor-c and breaks `min_spacing` (fall back to `defer`
would satisfy rule 2 and the invariant); decentralized default `coordination` surprises LF users
(mitigated by always writing the key); the enclave stop tag in fast mode stays timing-dependent
as in reactor-c (breaks rule 1); the 5 ms horizon heartbeat has no derived bound.

Status 2026-12-07 (after this snapshot): all four changed. `update` removes the queued event and
defers against the one before it (006); coordination defaults to centralized, as LF (023); a fast
stop takes effect at the request tag delayed by `stopLookahead` (015); horizons and NETs are
pulled on demand instead of a heartbeat (016, 017). See [Federation
Implementation](../project/federation-implementation.md) and [Runtime
Implementation](../project/runtime-implementation.md).

## Still open

1. `update` and `min_spacing`: should `update` fall back to `defer`? No upstream decision.
2. Default policy: pile-up (C) vs last writer wins (C++, Rust, TS, #1464). A language decision.
3. A formal semantics that covers deadlines, physical actions, modes, mutations and federation
   together; the Lean proof covers none of them.
4. Superdense time in the fixed-point (ultrametric) theorem.
5. Clock error that `maxwait` can absorb before results differ (CAL gives only worst cases).

## See Also

- [Reactor Formalization](reactor-formalization.md)
- [Formal Verification of Reactors](formal-verification-of-reactors.md)
- [Determinate vs Deterministic](determinate-vs-deterministic.md)
- [Action Collision Semantics](../reactors/action-collision-semantics.md)
- [Precedence Graph](../reactors/precedence-graph.md)
- [Reactor Runtimes Overview](../scheduling/reactor-runtimes.md)
- [Feature Review 2026-12](../project/feature-review-2026-12.md)
