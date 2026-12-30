# Footprint Parallelism

A reaction may declare the part of its reactor's state that it uses: its **footprint**,
`.state[F]`. Two reactions of one reactor whose footprints and other accesses are separate may
run at the **same level**, in parallel. The engine merges their field writes. The outputs are
the same as in the serial order of Lingua Franca. This is a deviation from LF, which orders all
reactions of one reactor by priority. See [Deviations from upstream](#deviations-from-upstream).

| Artefact | Path |
|---|---|
| Spec | [`specs/035-footprint-parallelism.allium`](../../specs/035-footprint-parallelism.allium) |
| Scenarios | [`features/035-footprint-parallelism/`](../../features/035-footprint-parallelism/) |
| Code | `modules/core/src/reactors/Builder.scala` (`.state[F]`, `Footprint.of`); `Access.scala` (`Access.of`, `mayReorder`); `Assembly.scala` (`contribution`: relaxed edges, `proveLevelsSeparate`); `Engine.scala` (`Scheduler.runOne`: `Rec.merge`, `Rec.stray`); `Model.scala` (`Rec`) |
| Wiki | [Level-Parallel Assembly from Declared Footprints](../../wiki/scheduling/level-parallel-footprints.md), [Functional DSL with a Capability Layer](../../wiki/project/functional-capability-layer.md) (owner decision E4) |
| Steps | `modules/features/test/src/reactors/features/steps/FootprintSteps.scala`, `FootprintReactors.scala`; programs `modules/core/test/src/reactors/FootprintPrograms.scala` |

## Declaring a footprint

```scala
object Quad:
  type Abcd[S] = Rec {
    val a: Int; def withA(v: Int): S
    val b: Int; def withB(v: Int): S
  }
  type A[S] = Rec { val a: Int; def withA(v: Int): S }   // reads a, writes a
  type B[S] = Rec { val b: Int; def withB(v: Int): S }

final class Quad extends Reactor:
  type S <: Quad.Abcd[S]
  def initial: S = Rec.of[S](a = 1, b = 2)
  val t: Timer = Timer(Duration.Zero, 1.ms)
  val oa: Output[Int] = Output[Int]
  val ob: Output[Int] = Output[Int]
  override def timers = Vector(t)
  override def outputs = Vector(oa, ob)
  override def reactions = Vector(
    Reaction[S].on(t).effects(oa).state[Quad.A[S]]((f, _) => (f.withA(f.a + 1), oa := f.a)),
    Reaction[S].on(t).effects(ob).state[Quad.B[S]]((f, _) => (f.withB(f.b + 1), ob := f.b))
  )
```

- `.state[F]` needs `S <: F`; else "Cannot prove". The body sees the state as `F`: `val x` of
  `F` is readable, `def withX` writable. A read of another field does not compile ("value b is
  not a member of").
- Without `.state`, the footprint is all of `S`: the reaction keeps LF's priority order.
- The LF generator infers `.state[F]` from LF bodies (feature 023).

## When two reactions share a level

```mermaid
flowchart TD
  p["two reactions a, b<br/>of one reactor"] --> f{"both declare<br/>.state[F]?"}
  f -- no --> o["priority edge: LF order"]
  f -- yes --> k{"either a mutation, a deadline,<br/>a tardy handler or .throws?"}
  k -- yes --> o
  k -- no --> s{"accesses separate?<br/>(fields, ports, actions,<br/>watchdogs, mode)"}
  s -- no --> o
  s -- yes --> r["edge relaxed: same level possible"]
  r --> l["causality-loop check still<br/>uses the priority edge"]
```

| Program | Levels of the reactions |
|---|---|
| four reactions, each with its own field (`Quad`) | 0, 0, 0, 0 |
| the same four without footprints | 0, 1, 2, 3 |
| the same four, the first with a deadline | 0, 1, 1, 1 |
| two reactions that write field `a` (`Shared`) | 0, 1 |
| two reactors with footprints, connected | 0 (source), 1 (receiver) |

Deadline and tardy handlers see all of `S`, a declared exception may end the reactor, and a
mutation changes the structure: such reactions keep the priority order.

## Run time: merge and stray writes

All reactions of one level start from the same state. Each returns a whole new `S`; the engine
keeps only the fields of the footprint's writes (`Rec.merge`), under one small lock. Port
writes, schedules and mode requests still commit in priority order after the level, so the
outputs do not depend on the worker count.

```mermaid
sequenceDiagram
  participant E as engine
  participant A as reaction 1 (.state[A])
  participant B as reaction 2 (.state[B])
  E->>A: state {a=1, b=2}
  E->>B: state {a=1, b=2}
  A-->>E: {a=2, b=2}, oa := 1
  B-->>E: {a=1, b=3}, ob := 2
  Note over E: merge: a from 1, b from 2 → {a=2, b=3}<br/>commit oa, then ob (priority order)
```

The compiler does not check every write. An updater returns the whole state `S`, so
`f.withA(1).withB(0)` compiles under `.state[A[S]]` and changes `b` (register S7-1). The engine
compares the result with the state the reaction got: a changed field outside the footprint fails
the run with "writes state b, which is not in its footprint (.state)". Without this check the
merge would drop the write silently.

## Rules

- **FootprintIsChecked**: `.state[F]` needs `S <: F`; the body reads only the fields of `F`.
- **SeparateFootprintsShareLevel**: two reactions of one reactor, both with footprints, neither
  a mutation nor with a deadline, tardy handler or `.throws`, with separate accesses, share a
  level. Reactions of different reactors are ordered by their connections.
- **LoopCheckKeepsPriority**: a causality loop through a relaxed priority edge is still an error.
- **StrayWriteFails**: a footprint reaction that changes a field outside its footprint fails the
  run; otherwise all parallel writes are kept.

Invariant:

- **ParallelEqualsSerial**: runs of one program give one output, with or without footprints, for
  1 and 4 workers. The scenario runs 60 random reactors (a menu of separate, overlapping and
  missing footprints) on both runtime families, and `Quad` with heavy bodies 5 times.

## Deviations from upstream

- **Reactions of one reactor may share a level.** LF puts all reactions of one reactor in a total
  order by priority (Lohstroh et al.; reactor-c `lf_reaction_t.index`, lfc's priority edges), so
  they never run in parallel. Here the priority edge between two reactions with separate
  declared accesses is left out for the levels (owner decision E4). Argument: the order of the
  two is not observable, because no write of one meets a read or write of the other (System
  Capybara, theorem 5.7); port writes, schedules and mode requests still commit in priority
  order; the causality-loop check keeps the priority edges, as lfc does. So the outputs equal
  LF's. Programs without `.state[F]` keep LF's order.
- **Stray writes are a run-time error.** LF has no footprints, so it has no such check.
