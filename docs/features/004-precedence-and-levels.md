# Precedence and levels

At one tag, many reactions can be triggered. The **precedence graph** says which reaction must
finish before another starts. The assembly computes it before the first tag, gives every reaction
a **level** (the longest path from a root), and rejects a cycle as a **causality loop**. At run
time, reactions of one level are independent, so workers can run them in parallel. The trace is
the same for any number of workers: this is the determinism of the reactor model.

| Artefact | Path |
|---|---|
| Spec | [`specs/004-precedence-and-levels.allium`](../../specs/004-precedence-and-levels.allium) |
| Scenarios | [`features/004-precedence-and-levels/`](../../features/004-precedence-and-levels/) |
| Code | `modules/core/src/reactors/Assembly.scala` (`Assembly.of`, `contribution`, `precedence`, `ReactionInfo.level`, causality-loop error), `Dag.scala` (Kahn levels, incremental update), `Engine.scala` (`nextBatch`, `commit`); test helper `modules/core/test/src/reactors/RandomNetworks.scala` (generator, graph oracle, reference simulator) |
| Wiki | [Precedence Graph](../../wiki/reactors/precedence-graph.md), [Reactor Model](../../wiki/reactors/reactor-model.md), [Skill: Property-Based Testing](../../wiki/skills/property-based-testing.md) |

## Edges

```mermaid
flowchart LR
  subgraph c["main.c"]
    c1["reaction_1<br/>level 0"]
  end
  subgraph d["main.d"]
    d1["reaction_1<br/>level 1"]
    d2["reaction_2<br/>level 2"]
  end
  subgraph s["main.s"]
    s1["reaction_1<br/>level 2"]
  end
  c1 -- "data: c.out -> d.in" --> d1
  d1 -- "declaration order" --> d2
  d1 -- "data: d.out -> s.in" --> s1
```

- **DeclarationOrderEdge**: in one reactor, each reaction precedes every later one, except
  between two reactions in different modes of the reactor: they are mutually exclusive
  ([Modes](010-modes.md); lfc `addNodesAndEdges` does the same).
- **DataDependencyEdge**: a reaction precedes every reaction that has, as a trigger **or as a
  source**, a port that it writes, directly or through connections without a logical delay. The
  path may pass up and down through the ports of composites at any depth.
- A logical delay (`after d`, `after 0`, an action, a timer) makes no edge: the value arrives at a
  later tag. A physical connection (`~>`) makes no edge either: its tag comes from the physical
  clock, always later than the sending tag.

## Levels

```mermaid
flowchart TD
  k0["roots: no predecessor → level 0"] --> k1["remove them and their edges"]
  k1 --> k2["next roots → level = max(level of predecessors) + 1"]
  k2 --> k3{"nodes left?"}
  k3 -- "yes, and some have no predecessor" --> k1
  k3 -- "yes, all have predecessors" --> loop["causality loop:<br/>report one cycle"]
  k3 -- no --> done["sort reactions by (level, declaration)"]
```

- **LevelsAssigned**: the level of a reaction is the longest path to it from a root (Kahn's
  algorithm).
- **LevelsRespectPrecedence**: every edge goes from a lower to a higher level.
- **ReactionsSortedByLevel**: reaction ids follow the levels. Without deadlines the runtime runs
  one level after the other, and commits the writes of a level in reaction order. With deadlines,
  deadline priority can run an independent reaction of a later level first
  ([009-deadlines](009-deadlines.md#deadline-priority)).

## Causality loops

```lf
reactor Echo { input in: int; output out: int; reaction(in) -> out {= ... =} }
main reactor {
  a = new Echo(); b = new Echo()
  a.out -> b.in
  b.out -> a.in            // cycle: rejected
  // b.out -> a.in after 0 // a logical delay breaks it
}
```

- **CausalityLoopRejected**: a cycle of precedence edges is rejected before the first tag. The
  error lists the cycle, for example `causality loop: main.e.reaction_1` for a reaction that feeds
  its own trigger. A logical delay or a physical connection (`a.out ~> b.in`, LF
  `PhysicalConnectionCycle.lf`) on one connection of the ring breaks the loop.

The loop is on reactions, not on reactors. A composite `m` with two independent paths, whose
first output feeds its second input through a sibling `e`, is a loop of reactors (`m → e → m`) but
no loop of reactions:

```mermaid
flowchart LR
  w["main.w"] --> in1
  subgraph m["main.m (composite)"]
    in1["in1"] --> p["p.reaction_1<br/>level 1"] --> out1["out1"]
    in2["in2"] --> q["q.reaction_1<br/>level 3"] --> out2["out2"]
  end
  out1 --> e["main.e.reaction_1<br/>level 2"] --> in2
```

A composite with one path, `in -> p -> out`, and `m.out -> m.in` outside, is a true loop:
`causality loop: main.m.p.reaction_1`.

## Determinism

```mermaid
sequenceDiagram
  participant E as engine (tag g)
  participant W1 as worker 1
  participant W2 as worker 2
  E->>W1: level 0: reaction a
  E->>W2: level 0: reaction b
  W1-->>E: writes of a (buffered)
  W2-->>E: writes of b (buffered)
  E->>E: commit a, then b (reaction order)
  E->>W1: level 1: reaction c
  W1-->>E: writes of c
  E->>E: commit c; next tag
```

- **WorkersDoNotChangeTheTrace**: 1, 2, 4 or 8 workers give the same trace (reactions, tags,
  values, in the same order).
- **RuntimeEqualsReferenceSimulator**: on random networks (timers, actions, delayed and undelayed
  connections, pure and imperative reactions), the runtime equals a reference simulator, a direct
  implementation of the semantics in the test code.

The "for any" scenarios run 150 random networks of up to 8 nodes on each family. Nodes may sit in
up to two composites, one inside the other; an edge between composites passes through their
ports (`modules/core/test/src/reactors/RandomNetworks.scala` `genNet`, `RScope`). So the
properties also cover hierarchy and false loops through composites. The `LevelsAssigned`
scenario also checks that the shrinker of the generator keeps the generator's invariants, so a
failing case shrinks to a valid, smaller network.

## Deviations from upstream

- **Edges for declaration order.** lfc adds an edge only from the previous reaction of the same
  reactor (`ReactionInstanceGraph.addNodesAndEdges`). This project adds an edge from each reaction
  to every later reaction of the reactor, except between different modes. The transitive closure
  is the same, so the order and the levels are the same. With modes, the full set keeps the order
  of two reactions of one mode when a reaction of another mode is between them.
- **Ports are graph nodes.** The Scala graph has ports as zero-weight nodes; a connection is one
  edge. The levels equal those of the reaction-only graph of lfc. `Assembly.precedence` gives the
  reaction-only edges.
- **Data edges between modes.** lfc (`addDownstreamReactions`) also drops a data edge between two
  reactions of one reactor in different modes. This project keeps it, because its graph has ports
  as nodes, which a data edge passes through. The extra edge can only add a level, or reject a
  loop through two exclusive modes of one reactor that lfc accepts (one mode writes `out`, fed back
  to an input that triggers the other mode, and back). Open: implement on the reaction graph.
  (Also a comment in the spec.)
- **Cycle report.** lfc keeps all nodes left after Kahn's algorithm (all cycles) and shows them in
  the diagram; this project reports one cycle, as a path of reaction names.
- **Level barrier.** As in the C schedulers, the runtime finishes a level before it starts the
  next. The semantics needs less; see [Precedence Graph](../../wiki/reactors/precedence-graph.md).
