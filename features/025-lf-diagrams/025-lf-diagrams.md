# LF Diagrams

`lfs diagram` draws an elaborated LF program. It writes Graphviz `dot` source (default) or a
Mermaid `flowchart` (`--mermaid`). Reactors are clusters with their ports, timers, actions and
reactions. Each reaction shows its level. Arrows show connections, triggers and effects.
`--precedence` adds the edges of the precedence graph.

| Artefact | Path |
|---|---|
| Spec | [`features/025-lf-diagrams/025-lf-diagrams.allium`](025-lf-diagrams.allium) |
| Scenarios | [`features/025-lf-diagrams/lf-diagrams.feature`](lf-diagrams.feature) |
| Code | `modules/lf/src/reactors/tools/Diagram.scala` (`Diagram.dot`, `Diagram.mermaid`, `Options`) |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md), [Precedence Graph](../../wiki/reactors/precedence-graph.md) |

## Example

```lf
target Scala
reactor Src { output out: int  timer t(0, 10 ms)  reaction(t) -> out {= (s, _) => (s, out := 1) =} }
reactor Echo { input in: int  output out: int  reaction(in) -> out {= (s, v) => (s, out := v.get(in)) =} }
reactor Dst { input in: int  reaction(in) {= (s, _) => (s, Effects.none) =} }
main reactor {
  s = new Src()
  e = new[2] Echo()
  d = new Dst()
  @allow("width-mismatch")   // 1 into 2: e[1].in stays unconnected
  s.out -> e.in after 1 ms
  @allow("width-mismatch")   // 2 into 1: e[1].out stays unconnected
  e.out -> d.in
}
```

The widths do not match, which fails every tool unless allowed ([Warnings](../033-warnings/033-warnings.md)).

The Mermaid output, simplified (`lfs diagram --mermaid`):

```mermaid
flowchart LR
  subgraph main["main : Main"]
    subgraph s["s : Src"]
      s_t(("timer t"))
      s_r["r1 L0"]
      s_out(["out"])
    end
    subgraph e0["e[0] : Echo #0"]
      e0_in(["in"])
      e0_r["r1 L0"]
      e0_out(["out"])
    end
    subgraph e1["e[1] : Echo #1"]
      e1_in(["in"])
      e1_r["r1 L0"]
      e1_out(["out"])
    end
    subgraph d["d : Dst"]
      d_in(["in"])
      d_r["r1 L1"]
    end
  end
  s_t --> s_r --> s_out
  s_out -. "after 1 ms" .-> e0_in
  e0_in --> e0_r --> e0_out --> d_in --> d_r
  e1_in --> e1_r --> e1_out
```

## What each diagram contains

```mermaid
flowchart TB
  asm["Assembly"] --> dot["Diagram.dot<br/>digraph reactors { ... }"]
  asm --> mmd["Diagram.mermaid<br/>flowchart LR ..."]
  opt["Options(precedence, levels)"] --> dot
  opt --> mmd
  dot --> el["clusters per reactor and mode,<br/>ports, timers, actions,<br/>reactions with levels"]
  mmd --> el
  el --> ed["connections: solid, dashed (after),<br/>dotted (physical); triggers; effects"]
  opt -->|precedence = true| pr["precedence edges:<br/>gray, constraint=false (dot)<br/>~~~ (Mermaid)"]
```

## Rules

- **GraphvizDiagramIsDigraph**: Graphviz source starts with `digraph`.
- **MermaidDiagramIsFlowchart**: Mermaid source starts with `flowchart`.
- **PrecedenceEdgesAreDrawn**: with the precedence option, each precedence edge of the assembly
  is drawn once.
- **ConnectionDelayIsLabelled**: a delayed connection carries `after <delay>`; an undelayed one
  has no label (`~>` marks a physical connection). Graphviz writes `label=""`; Mermaid draws a
  plain `-->` (a delayed one is `-. "after 1 ms" .->`). Both formats are checked.
- **ReactionLevelIsLabelled**: with the levels option (`Diagram.Options.levels`, on by default),
  each reaction carries its level: `r1 L0`. Without the option there is no level.

Invariants:

- **EveryInstanceIsDrawn**: every reactor instance, each bank member too, appears with its label
  `name : Class` (`#i` for bank member i). Checked on the example program and, in both formats,
  on 200 random networks (with the level of every reaction).
- **NoPrecedenceEdgesByDefault**: without the option, no precedence edge is drawn.

## Deviations from upstream

Upstream LF draws diagrams with KLighD (VS Code extension, Epoch). It has no Graphviz or Mermaid
export. These diagrams are own work. They follow the LF diagram conventions (reactors as boxes,
reactions with triggers and effects, `after` on connections). Reaction levels and precedence
edges come from the runtime's `Assembly`, which follows the precedence graph of the thesis.
