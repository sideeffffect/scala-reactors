# Fixed-Point Semantics of Reactors

> Sources: Edward A. Lee, ICFP 2026 talk "Deterministic Concurrency", 2026-09-22 (upload); Edward A. Lee, "Deterministic Concurrency" book draft v0.09, 2026-10-02 (Sections 7.3, 7.4)
> Raw: [ICFP'26 talk transcript](../../raw/talks/2026-09-22-lee-deterministic-concurrency-icfp26.md); [book excerpts](../../raw/determinism/2026-10-02-lee-deterministic-concurrency-book-excerpts.md)

## Overview

A reactor program is deterministic because its behavior is the **unique fixed point** of one
function. Signals are functions from tags to values (or *absent*). Each reactor is a function from
input signal tuples to output signal tuples. A closed network is one **endofunction** `F : S^N ->
S^N` on the tuple of all connection signals. Two theorems give existence, uniqueness and a
construction: Banach (with the Cantor metric; needs a positive delay in every cycle) and
Matsikoudis–Lee 2015 (with a generalized ultrametric; needs only "no causality loops"). Lee
presents this as a "functional programming interpretation" of reactors in his ICFP 2026 talk
[25:23–44:44]. Book references: Definitions 7.8–7.16, Propositions 7.1–7.9, Theorems 7.1–7.4.

## Signals and components

- **Tag set** `G`: totally ordered. Tags are more general than timestamps (for example superdense
  tags with microsteps, see [Logical Time](logical-time.md)).
- **Signal**: `s : G -> V ∪ {ε}` where `ε` means absent. A discrete-event signal has events (non-ε
  values) at discrete tags.
- **Component / reactor**: `F_i : S^m -> S^n`. m and n can be 0. `S^0` is a singleton set, so a
  source with no inputs (for example the keyboard reader `User` in the Reflex Game) is a constant
  function. Its "input" (key-press timestamps) is folded into the function's definition
  [27:06–28:42].
- **Inputs must be defined**: random numbers need the seed as input; physical events need their
  timestamps as input. Then each component is a mathematical function.

## Composition = one endofunction [29:30]

Stack all components into one box. The box maps the N-tuple of connection signals to the same
N-tuple. The behavior is a tuple `s` with `F(s) = s`. Determinism question: does a fixed point
exist, and is it unique?

## Cantor metric and causality [31:03]

- Cantor metric: `d(s1, s2) = 2^(-τ)`, where τ is the timestamp of the earliest event in which
  `s1` and `s2` differ. Identical signals: τ = ∞, d = 0. Differ at time 0: d = 1. So `d ∈ [0, 1]`.
  Lee learned it from Gérard Berry at INRIA in 1994 ("it changed my life") [31:03].
- Requires an order-preserving map from tags to non-negative reals. Discrete-event signals with
  this metric form a **complete metric space** (Proposition 7.1).
- **Causal** (Definition 7.8): `d(F(s1), F(s2)) <= d(s1, s2)`. Outputs cannot depend on future
  inputs: if inputs agree up to τ, outputs agree up to at least τ.
- **Strictly causal**: `<` for all `s1 != s2`.
- **Delta causal**: exists `δ < 1` with `d(F(s1), F(s2)) <= δ · d(s1, s2)`, i.e. a minimum delay
  from input to output.
- A causal *endofunction* is a contraction; "delta causal" for an endofunction = "delta
  contracting" [38:09].
- Background: Reed and Roscoe (timed CSP, 1988), Yates (1993, Kahn networks), Lee (1999, DE
  semantics), Naundorf (2000, strictly contracting functions) (book sidebar).

## Banach route [31:03–40:20]

- **Banach fixed-point theorem**: a delta-contracting endofunction on a complete metric space has
  a unique fixed point; iterate `s_{n+1} = F(s_n)` from any `s_0` and the sequence converges to it
  (Theorem 7.1).
- Reactors are causal by construction but **not** delta causal: a reaction can produce an output
  with the same tag as its input.
- **Eventually delta contracting** (Definition 7.9, Cataldo et al. 2006): `F^E` is delta contracting
  for some `E > 0`. If `s` is the unique fixed point of `F^E`, it is also the fixed point of `F`
  (Proposition 7.3).
- **Practical rule** (Proposition 7.2): build the dependency graph of per-output sub-functions. If
  every directed cycle contains at least one delta-causal component, the system is eventually delta
  contracting, with `E = p + 1` (p = number of components on the longest path without a
  delta-causal component).
- Reflex Game: `User` is delta causal (singleton input); `GetUserInput` is only causal (same-tag
  output); `RandomSource` is delta causal (delay ≥ 2 s). F is causal but not delta causal; `F ∘ F`
  is delta causal, because every input-to-output path of the composition passes a delay [38:09].
- Talk summary statement [40:20]: every reactor system in which every directed loop of reactions
  has at least one logical delay with a positive lower bound is deterministic, and Banach gives a
  constructive procedure.
- Limits: (1) requires a delay in loops, too strict for non-real-time programs; (2) every iteration
  works on whole, possibly infinite signals, so the procedure is not implementable [43:01];
  (3) Zeno signals (infinitely many events before some time, then more events) break completeness
  [34:30].

## Generalized ultrametric route [41:11–44:44]

- **Generalized distance** (Definition 7.10): `D(s1, s2)` = the largest **downset** of tags on which
  `s1` and `s2` are identical. It is a set, not a number, and needs no mapping to real time.
  Distances are ordered by reverse set inclusion.
- `(S, D, ΔD)` is a **generalized ultrametric space** (Proposition 7.4), and it is **spherically
  complete** (Theorem 7.2). The tuple space `S^N` is too (Proposition 7.7).
- **Prefix order** `⊑` on signals (Definition 7.12) and **longest common prefix** `⊓`
  (Definition 7.13).
- **Strictly contracting** (Definition 7.14): `D(F(s1), F(s2)) < D(s1, s2)` for `s1 != s2`.
  A strictly contracting F has a unique fixed point (Theorem 7.3). Proposition 7.8 = Proposition
  7.2 with "strictly causal" instead of "delta causal".
- **Matsikoudis–Lee theorem** (Theorem 7.4, 2015): let `G(s) = F(s) ⊓ F(F(s))`. Start from any
  post-fixed point `s_0 ⊑ G(s_0)` (for example the empty signal). Iterate `s_{i+1} = G(s_i)`. Take
  the least upper bound. If it is not a fixed point, restart from it. The possibly **transfinite**
  sequence of least upper bounds converges to the unique fixed point.
- Each step uses only finite prefixes, so this procedure is implementable. Transfinite steps handle
  Zeno behavior [43:47]. Conflict: the 2020 thesis proof instead assumes non-Zeno programs
  ([Deterministic Concurrency](deterministic-concurrency.md), [Logical Time](logical-time.md)).
- Talk statement [43:47]: every functional reactor system free of causality loops is eventually
  strictly contracting and has a unique fixed point found by this procedure.

## Causality loops [44:44]

A causality loop = a reaction whose execution depends on itself (a cycle of zero-delay
dependencies). The LF compiler rejects such programs and highlights the cycle in the diagram. Note
that the cycle is between **reactions**, not between reactors: reactor-level port cycles are
allowed if the reaction-level graph is acyclic (see
[Reactor Model](../reactors/reactor-model.md)).

## Relevance for the Scala 3 project

- Conjecture: the runtime's "execute one tag" step is a finite-prefix version of the
  Matsikoudis–Lee iteration. Executing reactions in topological order of the acyclic
  reaction graph computes the fixed point for that tag in one pass. A Scala implementation needs
  only (a) a compile-time or startup check that the reaction graph has no zero-delay cycles and
  (b) a topological scheduler.
- Conjecture: a reference interpreter in pure Scala could literally compute fixed points over
  finite signal prefixes (`Map[Tag, Option[V]]`). It would be a test oracle for a fast runtime.
- Typing idea (assumption): encode "delta causal" in the type of a connection (`after` delay) so
  that the cycle check is partly static.

## Open questions

- How do microsteps (superdense time) map to the generalized ultrametric? The book says tags need
  not map to reals; check Chapter 8 of the book for the exact tag set of reactors.
- Does the theorem cover mutations (dynamic topology)? Lee says mutations need re-analysis of
  dependencies (ICFP Q&A [1:02:07]).

## See Also

- [Determinism as a Property of Models](determinism-as-model-property.md)
- [Deterministic Concurrency](deterministic-concurrency.md)
- [Logical Time](logical-time.md)
- [Reactor Model](../reactors/reactor-model.md)
- [Models of Computation](../concurrency/models-of-computation.md)
- [Scala Design Options](../project/scala-design-options.md)
