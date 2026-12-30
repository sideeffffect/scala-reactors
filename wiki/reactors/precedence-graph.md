# Precedence Graph

> Sources: lf-lang/lingua-franca ReactionInstanceGraph.java and DelayedConnectionTransformation.java, commit f98cfbe, 2026-11-25; Lingua Franca handbook (Causality Loops, Reactions, Deadlines, C target), snapshot 2026-11-13; lf-lang/reactor-c commit cce628a and LF tests, 2026-12-05
> Raw: [lfc ReactionInstanceGraph](../../raw/lingua-franca/lfc-reaction-instance-graph.md); [Causality loops](../../raw/lingua-franca/lf-handbook-causality-loops.md); [Reactions](../../raw/lingua-franca/lf-handbook-reactions.md); [Deadlines](../../raw/lingua-franca/lf-handbook-deadlines.md); [C target details](../../raw/lingua-franca/lf-handbook-target-language-details.md); [reactor-c deadline priority](../../raw/runtimes/2026-12-06-reactor-c-deadline-priority.md); [lfc declaration order across modes](../../raw/lingua-franca/2026-12-06-lfc-declaration-order-across-modes.md)

## Overview

The precedence graph (in LF code: `ReactionInstanceGraph`, a "reaction graph" or APG, acyclic
precedence graph) is a directed graph over runtime reaction instances. An edge r1 → r2 means: if
both run at the same tag, r1 must finish before r2 starts. The compiler builds it from reaction
declaration order and from port connections. It must be acyclic. A cycle is a **causality loop**
and the compiler refuses to generate code. From the graph the compiler computes a **level** for
every reaction (longest path from a root) and an **inferred deadline**. The runtime uses levels to
order and parallelize reactions at each tag. Logical delays (`after`, actions) do not create edges,
so they break cycles.

## Edges

Built in `addNodesAndEdges` and `addDownstreamReactions`:

1. **Declaration order**: within one reactor instance, reaction i → reaction i+1. A chain is
   enough; transitivity gives the full order. With inheritance, base-class reactions come first.
2. **Data dependency**: if reaction r has port p as an effect, then r → every reaction that has
   an *eventual destination* of p as a trigger **or as a source (uses)**. Eventual destination
   follows connections through hierarchy levels (output → parent output → sibling input ...).
3. **Modes**: *data* edges are omitted between reactions in different modes of the same reactor.
   Modes are mutually exclusive, so this lets modes break apparent cycles. *Declaration-order*
   edges are not omitted: the mode test in `addNodesAndEdges` compares the mode of the current
   reaction with itself (`runtime.getReaction()` is `reaction`), so it is always true, although
   its comment says "only if previous reaction is outside of a mode or both are in the same mode".
   lfc 0.13.0 gives levels 1, 2, 3, 4 to reactions outside / mode A / mode B / outside, and
   rejects a loop that only the order across modes closes
   ([raw](../../raw/lingua-franca/2026-12-06-lfc-declaration-order-across-modes.md);
   `ModalCycleBreaker.lf` still assembles because its loop is a data edge). The data test uses the
   *direct* mode (`getMode(true)`: the mode of the reaction's own reactor, not of an ancestor) and
   the same parent `ReactorInstance`. Reactions of two reactors in different modes of their parent
   stay ordered. A `ReactorInstance` stands for a whole bank, so lfc also drops the data edge
   between two different bank members in different modes, although members switch modes
   independently.
4. **Banks and multiports**: edges are per runtime instance and per channel. The compiler walks
   the channel ranges with mixed-radix counters (`MixedRadixInt`, `RuntimeRange`), so a bank of
   1000 reactors does not create a quadratic number of AST nodes.
5. Federation-specific "TPO levels" (total port order) add extra edges in federated programs.

No edge is created by:

- actions (logical or physical), timers, `startup`/`shutdown`: their events are at a later tag
  or come from the event queue;
- connections with `after d` (including `after 0`): the AST transformation
  `DelayedConnectionTransformation` replaces them with a generated delay reactor that uses a
  logical action;
- physical connections `~>`: also transformed into an action-based delay;
- enclave connections (`@enclave`): enclaves have their own scheduler and time.

## Levels

`assignLevels` is Kahn's topological sort, used to compute a partial order:

- roots get level 0;
- each node gets level = max(level of upstream nodes) + 1 (longest path);
- each processed node and its outgoing edges are removed;
- the number of reactions per level is recorded per enclave (used to size runtime queues).

At run time, all triggered reactions with the same level are independent at that tag and can run
in parallel. The C schedulers execute level by level. The handbook notes that this barrier is
stricter than the semantics requires. A finer scheme would start a reaction when all of its own
upstream reactions are done ("dominating reaction" info is computed for that purpose).
See [LF Schedulers](../scheduling/lf-schedulers.md).

## Causality loops

- Nodes that remain after Kahn's algorithm are exactly those on cycles. The graph object then
  contains only the cycles. The IDE diagram highlights them in red.
- Typical loop: A.reaction(x) → y; B has reaction(x) declared before reaction(startup) → y;
  connections a.y → b.x and b.y → a.x. Declaration order gives B.r1 → B.r2, data gives
  B.r2 → A.r → B.r1. Cycle.
- Two fixes:
  1. add a logical delay on one connection: `a.y -> b.x after 0` (one microstep), or a positive
     delay;
  2. reorder reactions in B so the startup reaction comes first. Then no cycle exists.
- A cycle through a reaction's *source* (uses) list is still a cycle. Removing an unnecessary
  `uses` declaration can fix a loop.

## Deadline inference

- A reaction with a deadline passes it upstream: every reaction it depends on (without logical
  delay) gets the minimum of its own and the downstream deadline.
- `assignInferredDeadlines` walks from leaf nodes upstream without destroying the graph.
- The single-threaded reactor-c scheduler and GEDF_NP use the inferred deadline as priority,
  before the level (`(deadline << 16) | level`), so also across levels. Inference makes this
  safe: an upstream reaction has a deadline no longer than, and a level lower than, its
  downstream reactions. A logical delay stops inheritance (`DeadlineWithAfterDelay.lf`: the
  source has no inferred deadline). Scala: `Assembly.scala` `inferDeadlines`, used by
  `Engine.scala` `Scheduler.Priority` ([LF Schedulers](../scheduling/lf-schedulers.md)).
  See [LF Advanced Features](lf-advanced-features.md) for deadline semantics.

## Notes for a Scala 3 embedded DSL

Design observations, not LF facts.

- An embedded DSL can build this graph at assembly time, from reaction declarations that list
  triggers, sources and effects as values. Kahn's algorithm with level assignment is about 30
  lines of Scala. Cycle reporting should list the cycle path, as LF's diagram does.
- Doing this at Scala compile time would need macros or match types over the whole topology.
  Assumption: a runtime check at assembly (before the first tag) is enough and much simpler; it
  still fails before any reaction runs. See [Scala Design Options](../project/scala-design-options.md).
- If effects are declared but a body does not write them, the graph is conservative. That is
  allowed; it only reduces parallelism.
- Level-based execution is a simple first scheduler. A later version can use per-reaction
  dependency counters for finer parallelism.

## Scala implementation

- `Assembly` builds the graph with ports as zero-weight nodes, so a connection is one edge and
  levels are the same as on the reaction-only graph. Mutations add the thesis edges "mutations
  first" and "nearest ancestor mutation before contained reactions", and recompute levels only
  downstream of a change. See [Mutations](mutations.md).
- Declaration order: `Assembly.contribution` adds an edge from each reaction to **every** later
  reaction of its reactor (except between different modes), not only to the next one as lfc
  `addNodesAndEdges` does. The transitive closure is the same, so the order and the levels are
  the same; `Assembly.precedence` therefore lists `r1 -> r3` too. With modes, the full set keeps
  `r1 -> r3` when `r2` is in another mode. Found while specifying feature 004 (2026-12-06);
  recorded as a deviation in
  [features/004-precedence-and-levels/004-precedence-and-levels.md](../../features/004-precedence-and-levels/004-precedence-and-levels.md).
- Declaration order and modes (checked 2026-12-06 with lfc 0.13.0): lfc orders reactions of
  different modes (chain), this project does not (deviation, argued in 004: they never run at one
  tag; levels differ and a loop closed only by that order assembles here). A reaction in a mode
  and a later reaction outside modes stay ordered in both. Dropping that edge, as the lfc comment
  suggests, would let them share a level and run in parallel on the reactor's state, which is not
  deterministic. Scenarios in `features/004-precedence-and-levels`.
- Data edges between modes: as lfc `addDownstreamReactions`, no data edge joins two reactions of
  one reactor in different modes of it, so a loop through two exclusive modes assembles. Ports are
  shared nodes, so one reaction-to-reaction edge cannot be removed by deleting a graph edge.
  `Assembly.exclusiveModeEdges` therefore replaces each `port -> reader` edge of an affected reader
  with direct edges from the writers that reach the port through ports only (except the exclusive
  writers). Weight-0 ports keep all other levels. A mutation then rebuilds the whole graph, since
  contributions do not hold the replaced edges. Deviation kept: the edge between two different
  bank members stays (each member is its own `Reactor`). Done 2026-12-06 (was an open deviation).
- Physical connections (`~>`) make no edge (`ChannelEdge.isDelayed`), as in lfc where `~>` becomes
  an action. LF `PhysicalConnectionCycle.lf` is a scenario of feature 004.
- The engine runs one level at a time (`nextBatch`), possibly in parallel, buffers the writes and
  commits them in reaction-id order (`commit`), so the trace does not depend on the number of
  workers. Feature scenarios: `features/004-precedence-and-levels/`.

## See Also

- [Mutations in the Scala Runtime](mutations.md)

- [Runtime Implementation](../project/runtime-implementation.md): levels and loop detection in the Scala runtime
- [Reactor Model](reactor-model.md)
- [Actions and Timers](actions-and-timers.md)
- [LF Advanced Features](lf-advanced-features.md)
- [LF Schedulers](../scheduling/lf-schedulers.md)
- [Reactor Runtimes](../scheduling/reactor-runtimes.md)
- [Deterministic Concurrency](../determinism/deterministic-concurrency.md)
- [Reactors as a Deterministic Coordination Layer](deterministic-coordination-layer.md)
- [Reactor Formalization](../determinism/reactor-formalization.md)
