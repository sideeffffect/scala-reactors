# Classic Determinacy Theory

> Sources: Karp & Miller, 1966-11 (secondary: Linderman 1973); Van Horn, MIT thesis, 1966; Patil, MIT TR-72, 1970-06; Kahn, IFIP, 1974; Kahn & MacQueen, IRIA RR-202, 1976-11; Brock, MIT thesis, 1983-08; Milner, Communication and Concurrency, 1989 (secondary: Liquori & Mendler 2025, 2026); Hoare, CSP, 1985; Roscoe, CSP, 1997; Dennis, Gao, Sarkar, 2012-09 (abstract only)
> Raw: [Karp & Miller](../../raw/determinism/karp-miller-1966-computation-graphs-determinacy.md); [Van Horn](../../raw/determinism/van-horn-1966-asynchronously-reproducible-multiprocessing.md); [Patil](../../raw/determinism/patil-1970-determinate-systems-interconnection.md); [Kahn 1974](../../raw/determinism/kahn-1974-semantics-simple-language-parallel-programming.md); [Kahn & MacQueen](../../raw/determinism/kahn-macqueen-1976-coroutines-networks-parallel-processes.md); [Brock](../../raw/determinism/brock-1983-nondeterminate-dataflow-history-relations.md); [Liquori & Mendler](../../raw/determinism/2025-08-06-liquori-mendler-strong-priority-determinacy-tccs.md); [Liquori, Mendler, Stolze](../../raw/determinism/2026-04-08-liquori-mendler-stolze-determinacy-priorities-clocks.md); [Hoare](../../raw/determinism/hoare-1985-csp-deterministic-processes-refusals.md); [Roscoe](../../raw/determinism/roscoe-1997-csp-deterministic-processes-failures.md); [Dennis, Gao, Sarkar](../../raw/determinism/dennis-gao-sarkar-determinacy-repeatability-program-schemata.md); [Wikipedia: KPN](../../raw/determinism/2026-09-15-wikipedia-kahn-process-networks.md); [Wikipedia: unbounded nondeterminism](../../raw/determinism/2026-10-14-wikipedia-unbounded-nondeterminism.md)

## Overview

"Determinacy" started in the 1960s at MIT and in IBM-style parallel schemata: the order of steps
is free, but the result is unique. Karp & Miller (1966) proved it for computation graphs. Van
Horn (1966) separated "arbitrarily-timed" execution from "output-functional" results. Patil
(1970) showed that determinate systems do not compose in general. Kahn (1974) gave the
denotational answer: processes as continuous functions on channel histories give a unique least
fixed point, so every network of them is determinate. Brock & Ackerman (1981) showed that once a
non-determinate merge is allowed, I/O history relations do not compose. Milner (1989) separated
determinacy (observable) from determinism (structural) and used confluence to regain
compositionality. CSP (Hoare, Roscoe) defines "deterministic" by refusals, an observable notion
close to determinacy. See [Determinate vs Deterministic](determinate-vs-deterministic.md) for
the terminology synthesis.

## Timeline

| Year | Work | Contribution |
|---|---|---|
| 1966 | Karp & Miller, computation graphs; parallel program schemata | Each computation graph "represents a unique computation, determined independently of operation times". Later schema definition (Linderman 1973): "A schema S is determinate if, for all interpretations I, all I-computations are equivalent sequences." Conflict-freeness is necessary and sufficient for a class of schemata. |
| 1966 | Van Horn, MIT thesis (supervisor Dennis) | "Output-functional": each output symbol is a function only of the initial state. "Asynchronous reproducibility": the sequence of words written into each cell is reproducible, the relative timing is not. |
| 1970 | Patil, determinate systems | "A determinate system is one whose input-output relation is a many to one mapping ... a determinate computation is also referred to as a reproducible computation." "An interconnection of a number of determinate systems need not result in a determinate system"; necessary and sufficient link conditions. A rotating drum is a useful non-determinate system. |
| 1974 | Kahn, semantics of a simple language for parallel programming | Processes = continuous (hence monotone) functions on channel histories. "Monotonicity means that receiving more input ... can only provoke it to send more output." The scheme "can produce only determinate programs". He rejects the view of a system "making nondeterministic transitions from state to state". |
| 1976/77 | Kahn & MacQueen, coroutines and networks | "If the history of every communication variable is determined by the value of the program's parameters, a parallel program is called determinate." All scheduling strategies (coroutine to fully parallel) "yield the same input/output behavior". No test for an empty input: "a deliberate decision to exclude time-dependent input/output behaviour". |
| 1981/83 | Brock & Ackerman anomaly (Brock thesis) | Two networks S1, S2 with the same history relation behave differently in context. "No semantic theory for non-determinate dataflow computation can be as abstract as history relations." Fix: **scenarios** = history relations plus causality. |
| 1981 | Clinger thesis (via Wikipedia) | "A fair merge cannot be written as a nondeterministic data flow program." Basis of Hewitt's unbounded nondeterminism. |
| 1985 | Hoare, CSP | "A process is said to be deterministic if it can never refuse any event in which it can engage." Nondeterminism "arises from a deliberate decision to ignore the factor which influence the selection". |
| 1989 | Milner, CCS ch. 11 | Determinacy tied to repeatable experiments: "if we perform the same experiment twice on a determinate system ... we expect to get the same result". Confluence implies determinacy and is closed under composition with disjoint sorts. Quoted only via Liquori & Mendler. |
| 1997 | Roscoe, CSP | P is deterministic iff no divergences and `s⌢⟨a⟩ ∈ traces(P) ⇒ (s,{a}) ∉ failures(P)`. Deterministic processes are the maximal ones under failures-divergences refinement. Any deterministic transition system gives a deterministic process, "though the reverse is not true". Hiding and interleaving can add nondeterminism. |
| 2012 | Dennis, Gao, Sarkar, "Determinacy and repeatability of parallel program schemata" | Revisits schemata for extreme-scale dataflow. Full text not accessed. |

## Lessons

1. **Determinacy is an observable property; the schedule is free.** This is the core idea from
   1966 on. Reactors inherit it: the scheduler is free inside a level.
2. **Composition is the hard part.** Patil (no closure in general), Brock–Ackerman (history
   relations are not compositional with merge), Milner (determinism not closed, confluence is).
   Kahn's continuity is the classic sufficient condition. Reactors use tags plus an acyclic
   precedence graph and a fixed-point argument ([Fixed-Point Semantics](fixed-point-semantics.md)).
3. **No "test for empty" is the price.** Kahn & MacQueen forbid checking whether input is
   available. Reactors relax this: absence is defined *per tag*, so a reaction can test whether
   an input is present at the current tag and stay determinate. This is the main extension of
   Kahn semantics by logical time.
4. **Merge is the boundary.** A nondeterministic merge (or arbiter) breaks determinacy and
   compositional semantics. In reactors, merge of two streams is determinate because events carry
   tags; true arrival-order merge exists only at physical actions.
5. **CSP's "deterministic" is not the automata sense.** It is defined by refusals (observable), so
   it is closer to determinacy, but it is per event and has no input/output split.

## Access notes

- Karp & Miller: original not accessed (SIAM, JSTOR blocked). Linderman 1973 and the abstract used.
- Patil 1970 conference paper blocked; his thesis (same month) used.
- Kahn 1974: hand transcription from page images; small errors possible.
- Brock & Ackerman 1981 LNCS paper not accessed; Brock's 1983 thesis (partial scan) used.
- Milner 1989: book not online; only secondary quotes.

## See Also

- [Determinate vs Deterministic](determinate-vs-deterministic.md)
- [Deterministic Concurrency](deterministic-concurrency.md)
- [Fixed-Point Semantics of Reactors](fixed-point-semantics.md)
- [Models of Computation Compared with Reactors](../concurrency/models-of-computation.md)
- [Tagged Signal Model](../concurrency/tagged-signal-model.md)
- [Actors vs Reactors](../concurrency/actors-vs-reactors.md)
- [Kahn Process Networks](../concurrency/kahn-process-networks.md)
