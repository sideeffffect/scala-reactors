# Tagged Signal Model

> Sources: Lee, Sangiovanni-Vincentelli, 1998-12; Lee et al. (CAL), 2023-02-15
> Raw: [A framework for comparing models of computation](../../raw/concurrency/lee-sangiovanni-tagged-signal-model-1998.md); [CAL in tiered heterogeneous systems](../../raw/distributed/2023-02-15-lee-cal-tiered-heterogeneous.md)

## Overview

The tagged signal model (TSM; Lee and Sangiovanni-Vincentelli, IEEE TCAD 1998) is a denotational
"meta model" for comparing models of computation. It is the origin of the word **tag** that LF
uses instead of "timestamp": a tag may be richer than a number (for example a (time, microstep)
pair, or an element of a partial order).

## Definitions

- **Event**: a pair (value, tag). Tags come from a set T with an order.
- **Signal**: a set of events. A **process**: a set of possible behaviors (tuples of signals).
- **Composition**: the intersection of the behaviors of the component processes.
- **Determinate** process: given the inputs, it has exactly one or exactly zero behaviors.
  Later Lee texts call this "deterministic"; see [Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md).
- **Timed** model: T is totally ordered. **Untimed**: T is only partially ordered (for example
  Kahn networks, where only the order of events on one signal matters).
- **Synchronous** events share the same tag; **synchronous signals** have events at the same tags;
  a **synchronous process** has only synchronous signals.
- Determinacy results: **strict causality** in timed systems and **(Scott) continuity** in untimed
  systems ensure determinacy under technical conditions.
- The paper compares Kahn process networks, dataflow, sequential processes, CSP-style rendezvous,
  Petri nets and discrete-event systems in these terms.

## Where reactors fit

- LF tag set: 𝔾 = 𝕋 × 𝕌 (64-bit time, 32-bit microstep), totally ordered lexicographically. So LF
  is a timed model in TSM terms. (Superdense time; see [Logical time](../determinism/logical-time.md).)
- The CAL paper uses the TSM vocabulary and a mapping τ: 𝔾 → 𝕋 from tag to timestamp.
- Reactors are synchronous at each tag (all reactions at one tag share the tag) and DE across tags.

## See Also

- [Models of computation](models-of-computation.md)
- [Determinate vs deterministic](../determinism/determinate-vs-deterministic.md)
- [Classic determinacy theory](../determinism/classic-determinacy-theory.md)
- [Synchronous languages](synchronous-languages.md)
- [CAL theorem](../determinism/cal-theorem.md)
- [Determinism as a model property](../determinism/determinism-as-model-property.md)
- [Kahn Process Networks](kahn-process-networks.md)
