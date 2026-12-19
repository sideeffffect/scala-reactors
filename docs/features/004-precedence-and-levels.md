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
| Code | `modules/core/src/reactors/Assembly.scala` (`Assembly.of`, `contribution` (relaxed priority edges), `precedence`, `priorityOrder`, `proveLevelsSeparate`, `ReactionInfo.level`, causality-loop error), `Footprint.scala` (`Footprint.of`, `mayReorder`), `cap/Reactor.scala` (`par`), `Dag.scala` (Kahn levels, incremental update), `Engine.scala` (`nextBatch`, `commit`); test helper `modules/core/test/src/reactors/RandomNetworks.scala` (generator, graph oracle, reference simulator) |
| Wiki | [Precedence Graph](../../wiki/reactors/precedence-graph.md), [Level-Parallel Assembly](../../wiki/scheduling/level-parallel-footprints.md), [Reactor Model](../../wiki/reactors/reactor-model.md), [Skill: Property-Based Testing](../../wiki/skills/property-based-testing.md) |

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
  ([Modes](010-modes.md); lfc orders them, see the deviations). A reaction in a mode precedes a
  later reaction outside modes, as in lfc: both can run at one tag and share the reactor's state.
- **DataDependencyEdge**: a reaction precedes every reaction that has, as a trigger **or as a
  source**, a port that it writes, directly or through connections without a logical delay. The
  path may pass up and down through the ports of composites at any depth. Exception, as in lfc
  (`addDownstreamReactions`): no data edge joins two reactions of one reactor in different modes
  of that reactor. Only one of the two modes is active at a tag, so the two reactions never run
  at the same tag. Only the direct mode counts (lfc `getMode(true)`): reactions of two reactors
  in different modes of their parent stay ordered.
- A logical delay (`after d`, `after 0`, an action, a timer) makes no edge: the value arrives at a
  later tag. A physical connection (`~>`) makes no edge either: its tag comes from the physical
  clock, always later than the sending tag.

## Relaxed priority edges and `par`

LF orders all reactions of one reactor by declaration. This project keeps that order as the
**priority order**, but the assembly may **relax** an edge of it: the edge then gives no level, so
the two reactions can share a level and run in parallel.

```scala
import language.experimental.captureChecking
import reactors.cap.*

final class TwoSeparate extends Reactor:
  val a: State.Of[Int, this.type]^ = state(0)
  val b: State.Of[Int, this.type]^ = state(0)
  val x: Output[Int]^ = output[Int]
  val y: Output[Int]^ = output[Int]
  reaction(startup).effects(x).writes(a) { a.update(_ + 1); x.set(a.get) }   // level 0
  reaction(startup).effects(y).writes(b) { b.update(_ + 2); y.set(b.get) }   // level 0 too
```

```mermaid
flowchart TD
  pair["reactions a before b, one reactor,<br/>not in different modes"] --> par{"same par group?"}
  par -- yes --> sep{"footprints separate?"}
  par -- no --> plain{"both plain?<br/>static, state declared,<br/>no mutation, throws,<br/>deadline, physical time"}
  plain -- no --> kept["DeclarationOrderEdge:<br/>edge kept, a level apart"]
  plain -- yes --> sep
  sep -- no --> kept
  sep -- yes --> relaxed["PriorityEdgeRelaxed:<br/>relaxed edge, may share a level"]
  relaxed --> loop["still counts for causality loops"]
```

- **Footprint** (`Footprint.of`): triggers and sources are read; effects are written;
  `reads(s)` reads `s` and `writes(s)` writes `s`; a mode transition writes the reactor's mode;
  `uses[Io]` writes the outside world. Two footprints are separate when no write of one meets a
  read or a write of the other.
- **PriorityEdgeRelaxed**: two plain reactions with separate footprints get a relaxed edge.
  Not plain: a dynamic reaction (it writes all state of its reactor), a mutation, a reaction with
  `throws`, a deadline or physical time. Their order is observable (structure changes, fault
  order, deadline handlers, the physical clock), so they keep the edge.
- **CausalityLoopRejected** counts relaxed edges: the LF handbook's loop (`a.y -> b.x`,
  `b.y -> a.x`, b's input reaction before its startup reaction) is rejected as by lfc, although
  b's two reactions are separate. Declared the other way round, the cycle is open.
- **ParOverlapRejected**: `par(r1, ..., r4)` asks for the guarantee. With separation checking
  the compiler rejects arguments that interfere ("The two sets overlap at"). Without it, the
  assembly rejects the group (**ParOverlapRejectedAtAssembly**, "are not separate"). A `par`
  group relaxes its edges even for reactions that are not plain (deadlines).

```scala
import language.experimental.separationChecking

par(reaction(t).effects(x)(x.set(1)), reaction(t).effects(x)(x.set(2)))
// error: The two sets overlap at : {R.this.x}
```

- **LevelsAreSeparate**: the assembly proves every level separate (`proveLevelsSeparate`); two
  reactions of one level never interfere, except reactions in different modes of one reactor.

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
  algorithm), over the edges that are not relaxed.
- **LevelsRespectPrecedence**: every edge that is not relaxed goes from a lower to a higher level.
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

Modes break loops. Below, mode `a` of `m` reads `inA` and writes `outB`; mode `b` reads `inB` and
writes `outA`; the parent connects `outA -> inA` and `outB -> inB`. Through the ports this is a
cycle, but the two reactions are in exclusive modes of one reactor, so there is no edge and both
have level 0. With both reactions in mode `a`, the same program is a causality loop.

```mermaid
flowchart LR
  subgraph m["main.m"]
    subgraph a["mode a (initial)"]
      ra["reaction_1<br/>level 0"]
    end
    subgraph b["mode b"]
      rb["reaction_2<br/>level 0"]
    end
    inA["inA"] --> ra --> outB["outB"]
    inB["inB"] --> rb --> outA["outA"]
  end
  outB -- "no edge: exclusive modes" --> inB
  outA -- "no edge: exclusive modes" --> inA
```

Implementation: ports are nodes of the graph, and other readers share them. So
`Assembly.exclusiveModeEdges` replaces each edge `port -> reader` of an affected reader by
edges from the writers that reach the port through ports only, except the exclusive writers.
Ports have weight 0, so the levels of all other pairs stay the same. A mutation in a program with
such replaced edges rebuilds the whole graph (no incremental update).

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
  values, in the same order), also when relaxed reactions of one reactor share a level: the
  engine commits a level in reaction order.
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

- **Level-parallel reactions of one reactor (relaxed priority edges).** reactor-c never runs two
  reactions of one reactor at once: lfc chains them, so they are on different levels. Here two
  plain reactions with separate declared footprints share a level. Argument: capture checking
  proves that a static body touches only what its builder declares (the explicit capture set),
  separate footprints commute (System Capybara, theorem 5.7), and the engine commits a level in
  reaction order. So ports and state get the values of the LF order, and the number of workers
  changes no trace. What can differ from lfc: the level of a reaction, so the order of two
  independent reactions in the trace (example: feature 028, `WatchdogAction.trace`). The relaxed
  edges still count for causality loops, so this project rejects the same loops as lfc. (Also a
  comment in the spec.)
- **`par`.** LF has no way to state that two reactions are independent. `par` is the Capybara
  `par` rule: separation checking proves the arguments separate at compile time; the assembly
  checks the same for sources without separation checking.

- **Edges for declaration order.** lfc adds an edge only from the previous reaction of the same
  reactor (`ReactionInstanceGraph.addNodesAndEdges`). This project adds an edge from each reaction
  to every later reaction of the reactor, except between different modes. The transitive closure
  is the same, so the order and the levels are the same. With modes, the full set keeps the order
  of two reactions of one mode when a reaction of another mode is between them.
- **No declaration order across modes.** The lfc comment in `addNodesAndEdges` says: add the
  order edge only if the previous reaction is outside modes or both are in one mode. The code
  adds it always: its test compares the mode of the reaction with itself. So lfc chains all
  reactions of a reactor, across modes too. lfc 0.13.0 gives the levels 1, 2, 3, 4 to reactions
  outside, in mode A, in mode B and outside again
  ([raw](../../raw/lingua-franca/2026-12-06-lfc-declaration-order-across-modes.md)). This project
  follows the comment for two different modes: no edge. They never run at one tag, so no run
  changes. Effects: both get one level, and a loop that only the order across modes closes
  assembles here; lfc rejects it as a causality loop (scenario "no declaration order across
  modes"). This project does not follow the other half of the comment (no edge from a reaction in
  a mode to a later reaction outside modes): both run at one tag and can touch the same state, so
  without the edge they could run in parallel at one level. That is not deterministic; lfc's code
  keeps the edge too.
- **Ports are graph nodes.** The Scala graph has ports as zero-weight nodes; a connection is one
  edge. The levels equal those of the reaction-only graph of lfc. `Assembly.precedence` gives the
  reaction-only edges.
- **Data edges between modes of bank members.** lfc has one `ReactorInstance` for a whole bank,
  so `addDownstreamReactions` also drops a data edge between reactions of two *different* members
  of one bank in different modes. The members switch modes independently, so both modes can be
  active at one tag. This project keeps that edge: each bank member is its own reactor. (Also a
  comment in the spec.)
- **Cycle report.** lfc keeps all nodes left after Kahn's algorithm (all cycles) and shows them in
  the diagram; this project reports one cycle, as a path of reaction names.
- **Level barrier.** As in the C schedulers, the runtime finishes a level before it starts the
  next. The semantics needs less; see [Precedence Graph](../../wiki/reactors/precedence-graph.md).
