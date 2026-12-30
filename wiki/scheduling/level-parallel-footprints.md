# Level-Parallel Assembly from Declared Footprints

> Sources: first-hand implementation in scala-reactors (phase 2b of the capability redesign), Scala nightly 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY, 2026-12-19; re-implementation on `.state[F]` footprints (step 3a, E4), 2026-12-30; System Capybara (arXiv 2607.09383), theorem 5.7
> Raw: [Phase 2b probes and compiler findings](../../raw/scala/2026-12-19-phase2b-cap-dsl.md); [Phase 3 port](../../raw/scala/2026-12-19-phase3-port.md); [System Capybara](../../raw/scala/2026-12-19-arxiv-2607-09383-system-capybara.md)

## Overview

Decision record: ADR [0006 Run separate footprints in parallel](../../docs/adr/0006-run-separate-footprints-in-parallel.md).

> **Status 2026-12-29:** the implementation was removed with `reactors.cap` in the merge of `main`. Decision E4 ([Functional DSL with a Capability Layer](../project/functional-capability-layer.md)) brings it back on state-field footprints (`.state[F]`) of the functional DSL.
>
> **Status 2026-12-30:** back, on the functional DSL (section "Functional DSL (E4)" below). The sections after it describe the phase 2b implementation (`reactors.cap`, `par`); the rules are the same, the resources and the merge are new.

The engine runs one level (a batch of reactions without dependencies between them) on
`workers` threads (`LevelPool`) and commits the results in priority order, so the result does not
depend on the number of workers. Upstream LF puts all reactions of one reactor in a total order
(priority edges), so they never share a level. Phase 2b relaxes this when the declarations prove
that two reactions of one reactor touch disjoint state and ports. The compiler checks the
declarations (capture checking), the user can ask for a checked guarantee (`par`), and the
assembly proves each level separate before the run.

## Functional DSL (E4, 2026-12-30)

`modules/core/src/reactors/Access.scala`, `Access.of(reaction)`: what a reaction reads and
writes, from its declarations.

| Declaration | Reads | Writes |
|---|---|---|
| trigger, `uses` source (port channel, action, watchdog, timer) | the element | |
| effect (port channel, action, watchdog) | | the element |
| mode transition effect | | `ModeOf` |
| `.state[F]`: `val x` of `F` | `Field(x)`, `AllState` | |
| `.state[F]`: `def withX` of `F` | | `Field(x)` |
| no `.state` (builder without it, or `Reaction.of`) | | `AllState` |

- `Access.mayReorder(a, b)`: both declare a footprint, neither is a mutation or has a deadline,
  a tardy handler or `.throws`, and their accesses are separate. Deadline and tardy handlers see
  all of `S`; a declared fault may end the reactor; a mutation changes the structure.
- `Assembly.contribution` leaves out the priority edge of such a pair (`Contribution.relaxed`).
  Causality loops are checked on the graph with the relaxed edges (the full LF order: lfc rejects
  a loop through a priority edge); levels use the graph without them.
- `Assembly.proveLevelsSeparate` (only when an edge was relaxed): no two reactions of one reactor
  on one level interfere, except reactions of different modes. Reactions of other reactors
  cannot share state, and ports between them are DAG edges.
- `Scheduler.runOne`: a reaction with a footprint commits its state with
  `Rec.merge(current, result, footprint.writes)` under one small lock (`merging`): reactions of
  one level all start from the same state and keep each other's writes. A deadline or tardy
  handler replaces the whole state (it sees all of `S`). A reaction without a footprint replaces
  the state, as before.
- Port writes, schedules and mode requests still commit in priority order after the level
  (`commit`), so outputs do not depend on the worker count.

Why the result equals the serial (LF) order: in the serial order, the later reaction reads only
fields that the earlier one does not write (separate accesses), so it computes the same values;
the merge then gives the same final record. The compiler checks the reads (the body sees the
state as `F`).

The compiler checks the writes too (since 2026-12-30, the review of PR 8). The body sees
`Focused[F]`, an abstract type with the only bound `F[Focused[F]]`:

```scala
object Focused:
  sealed trait Focus { type Of[F[_]] <: F[Of[F]] }
  val focus: Focus = new Focus { type Of[F[_]] = Nothing }
type Focused[F[_]] = Focused.focus.Of[F]
```

`withX` returns `Focused[F]`, so `f.withA(1).withB(2)` with a footprint of `a` does not compile,
and the body must return a `Focused[F]`. `.state` therefore takes a type constructor:
`.state[Quad.A]` or `.state[[S] =>> Rec { val a: Int }]`. The untyped members of a record
(`selectDynamic("b")`, `applyDynamic`, `toMap`) are not in the types: `Rec.focused` hides the other
fields in the record that the body gets.

History: before, `withX` returned the whole `S`. `Rec.merge` first dropped a stray write silently
(`parameters/ArrayAsParameter` "Expected 1.", `ActorCreation` sum 9 instead of 45), then
`Rec.stray` failed the run. `Rec.stray` is removed.

The generator (`ScalaGenerator.footprint`) counts any `.withX(` in a body as a write of `x`. A body
that returns the state unchanged (`(s, o := s.n)`) gets a read-only footprint. Readers of one field
share a level.

Evidence: feature 035 (`features/035-footprint-parallelism/`, both runtime families; it replaced
`FootprintParallelSuite` on 2026-12-30; programs in `modules/core/test/src/reactors/FootprintPrograms.scala`
and `FootprintReactors.scala` of the feature steps): `Quad` on one level, without footprints on
four levels, with a deadline on the first reaction on two, `Shared` (one field) on two levels with the LF
values, `Quad` with 4 workers = 1 worker, a causality loop through a relaxed edge is rejected,
a write outside the footprint (`Stray`) is a `ReactorError`, and a property test: 60 random reactors from a menu of footprints (separate, overlapping,
none) give the same outputs with footprints on 4 workers, with footprints on 1 worker and
without footprints (LF order) on 1 worker. The feature also has the compile errors of
`.state[F]` ("Cannot prove", "value b is not a member of") and the levels of two connected
reactors. Without the merge (whole-state replace), the `Quad`
and property tests fail; without the full-graph loop check, the loop test fails.

### Deviation from LF

LF puts all reactions of one reactor in a total order (priority edges, Lohstroh et al.; reactor-c
`lf_reaction_t.index`). Here two reactions of one reactor with separate declared footprints may
run at the same level, in parallel. Argument: the order is not observable (no write meets a read
or write of the other; System Capybara, theorem 5.7), port effects commit in priority order, and
LF's loop check is kept. Programs without `.state[F]` keep LF's order. Also recorded in the
[design article](../project/functional-capability-layer.md) (E4).

## Footprint (phase 2b)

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
- JMH `QuadBench` on the functional DSL (E4, 2026-12-30; `modules/bench/src/reactors/bench/QuadBench.scala`,
  `QuadReactor.scala`: `Quad(20000, footprints)`, 100 tags; JDK 21.0.13.1, 16 cores, load ~4;
  `./mill bench.runJmh -f 2 -wi 3 -w 1 -i 5 -r 1 'QuadBench'`). ms/op:

  | runtime | serial (no `.state`, 4 workers) | quad (`.state`, 1 worker) | quadW4 (`.state`, 4 workers) | serial / quadW4 |
  |---|---|---|---|---|
  | typelevelReal | 15.17 ± 0.40 | 15.07 ± 0.46 | 5.15 ± 0.80 | 2.9× |
  | zio | 14.23 ± 0.31 | 14.14 ± 0.29 | 4.47 ± 0.41 | 3.2× |

  Without footprints, 4 workers give nothing (LF order: 4 levels). With footprints, the merge and
  the run-time write check (`Rec.stray`) cost nothing visible on 1 worker (`quad` = `serial`).
  Raw: [E4 QuadBench](../../raw/scala/2026-12-30-e4-quadbench-jmh.md).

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
