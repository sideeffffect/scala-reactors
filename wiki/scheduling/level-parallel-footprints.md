# Level-Parallel Assembly from Declared Footprints

> Sources: first-hand implementation in scala-reactors (phase 2b of the capability redesign), Scala nightly 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY, 2026-12-19; System Capybara (arXiv 2607.09383), theorem 5.7
> Raw: [Phase 2b probes and compiler findings](../../raw/scala/2026-12-19-phase2b-cap-dsl.md); [Phase 3 port](../../raw/scala/2026-12-19-phase3-port.md); [System Capybara](../../raw/scala/2026-12-19-arxiv-2607-09383-system-capybara.md)

## Overview

> **Status 2026-12-29:** the implementation was removed with `reactors.cap` in the merge of `main`. Decision E4 ([Functional DSL with a Capability Layer](../project/functional-capability-layer.md)) brings it back on state-field footprints (`.state[F]`) of the functional DSL.

The engine runs one level (a batch of reactions without dependencies between them) on
`workers` threads (`LevelPool`) and commits the results in priority order, so the result does not
depend on the number of workers. Upstream LF puts all reactions of one reactor in a total order
(priority edges), so they never share a level. Phase 2b relaxes this when the declarations prove
that two reactions of one reactor touch disjoint state and ports. The compiler checks the
declarations (capture checking), the user can ask for a checked guarantee (`par`), and the
assembly proves each level separate before the run.

## Footprint

`modules/core/src/reactors/Footprint.scala`, `Footprint.of(reaction)`: reads and writes as sets
of resources.

| Declaration | Reads | Writes |
|---|---|---|
| trigger, source (port channel, action, watchdog) | the element | |
| effect (port channel, action) | | the element |
| mode transition effect | | `ModeOf(owner)` |
| declared `reads(s)` / `writes(s)` (cap DSL) | `s`, `AllState(owner)` | `s` |
| no state declaration (old DSL) | | `AllState(owner)` |
| `uses[Io]` | | `Outside` |

`Footprint.mayReorder(a, b)` is true when `a` and `b` are in one `par` group, or both are
"plain" (static, declared state, not a mutation, no `throws`, no deadline, not physical), and
their footprints are separate (no write of one in the reads or writes of the other).

## Assembly

`modules/core/src/reactors/Assembly.scala`:

1. `contribution`: the order edge between two reactions of one reactor is added only if they are
   in the same mode and `!Footprint.mayReorder(a, b)`. A left-out edge goes into
   `Contribution.relaxed`: causality loops are checked on the graph with these edges (the full LF
   priority order, as lfc), levels on the graph without them (phase 3: the handbook's causality
   loop was accepted before this fix; see the
   [phase 3 raw file](../../raw/scala/2026-12-19-phase3-port.md)).
   `Assembly.priorityOrder` lists the precedence edges plus the relaxed ones (the full LF order);
   `Assembly.precedence` lists only the edges that levels use.
2. `par` groups: each overlapping pair inside one `(owner, parGroup)` is an error "par: a and b
   are not separate (both use ...); compile with separationChecking". This is the backstop when
   the user file has no separation checking.
3. `proveLevelsSeparate`: for each level, no two reactions write one resource and no reaction
   writes what another reads (reactions in different modes of one reactor are exempt). A
   violation is an internal `AssemblyError`. It runs for every program, old DSL too.

## Why the result stays deterministic

- Separate footprints: the two reactions commute; the order inside a level only affects
  `commit`, which applies buffers in priority order.
- Capture checking proves that a cap body touches only what it declares (the explicit capture
  set `C`), so the footprint is sound for cap reactions. Old-DSL reactions without state
  declarations write `AllState`, so they keep the total order.
- `par` is the Capybara `par` rule (theorem 5.7): its parameters are `Reaction[?, ?]^`, so
  separation checking demands that the arguments' capture sets do not interfere (exclusive vs
  the same capability or its `.rd`).

## Evidence

- `CapDsl2bSuite`: `Fan` (3 split channels, `par`) and `Quad` (4 independent reactions, no `par`)
  each have all reactions on one level; `Shared` (one state) keeps 2 levels.
- `CapDslRuntimeSuite` (crosscheck): `FanIn`, `Farm`, `Quad`, `Spawner` give the same port values
  on Typelevel, zio-blocks and `CapRun`, with 1 and 4 workers.
- Perf smoke, 16 cores, `Quad(2_000_000)`, 201 tags: workers=1 ≈ 2550 ms, workers=4 ≈ 655 ms on
  both runtimes (3.9x). Command in the [raw file](../../raw/scala/2026-12-19-phase2b-cap-dsl.md).
- JMH `QuadBench` (2026-12-20, 4 reactions of ~20 µs in one reactor, 100 tags): 4 workers 3.0×
  (Typelevel) and 2.9× (zio) faster than 1; origin/main gave no speed-up (4 levels). Details:
  [Capability Redesign Benchmarks](capability-redesign-benchmarks.md).

## Limits

- `par` over ports of two children (`w0.in`, `w1.in`) is rejected by the compiler (F5: the field
  root is per class). Without `par` the assembly still relaxes such reactions if they are plain.
- Reactions with deadlines, `throws`, physical triggers or mutations keep the total order: their
  ordering has observable effects (deadline handlers, fault order, structure changes).

## See Also

- [Capability Redesign Benchmarks](capability-redesign-benchmarks.md)
- [LF Schedulers](lf-schedulers.md)
- [The Capability DSL](../scala/capability-dsl.md)
- [Separation Checking in the Engine](../scala/engine-separation-checking.md)
- [Capability Redesign](../project/capability-redesign.md)
