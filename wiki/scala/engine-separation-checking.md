# Separation Checking in the Engine (status 2026-12-30)

> Sources: first-hand compile experiments (3.10.1), 2026-12-19; port to the nightly (3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY), 2026-12-19; step 3a re-application to the functional-DSL kernel, 2026-12-30
> Raw: [S3-1 Array signatures and file order](../../raw/scala/2026-12-30-separation-checking-array-order.md); [Engine separation checking experiments](../../raw/scala/2026-12-19-engine-separation-checking.md); [Nightly compiler probes](../../raw/scala/2026-12-19-nightly-compiler-probes.md); [Port of core to the nightly](../../raw/scala/2026-12-19-nightly-port-of-core.md); [Phase 2b probes](../../raw/scala/2026-12-19-phase2b-cap-dsl.md)

## Overview

> **Status 2026-12-29:** the engine this article describes was replaced by `main`'s engine of the functional DSL in the merge. Decision E5 ([Functional DSL with a Capability Layer](../project/functional-capability-layer.md)) re-applies `caps.Mutable`, `update def` and separation checking to that kernel; the patterns and gotchas below stay valid.
>
> **Status 2026-12-30 (step 3a):** done. Every capture-checked file of `core` is separation-checked (mixing modes fails by file order, S3-1 in the [register](capture-checking-compiler-issues.md)). `Program`, `Coordinator`, `Scheduler`, `LevelPool`, `StructureLog` are `caps.Mutable`; 63 `update def`s in `Engine.scala`, chosen by the compiler. `FederateLink` and `Rti` are checked too: lock-guarded objects that a transport calls through a stored callback, so their fields are untracked. New patterns: the coordinator keeps pure views of the schedulers (`Scheduler^{}`, only thread-safe methods); a `Wake` is stored pure; `FederateLink.attach` takes a delivery function. Details: [Functional DSL with a Capability Layer](../project/functional-capability-layer.md), "Step 3a, separation checking".

The core engine (`modules/core/src/reactors/`) keeps mutable state in a few classes. Comments
stated who may change it ("only its driver loop changes it"). This work moves those rules into the
compiler with **separation checking** (`import language.experimental.separationChecking`, which
implies capture checking), file by file. Behaviour does not change: `update` and `Mutable` are
erased.

## What the compiler checks (3.10.1)

From [E70–E71](../../raw/scala/2026-12-19-engine-separation-checking.md):

- A class with a `var` field must extend `caps.Mutable` (or `caps.Stateful`), else the `var` needs
  `@caps.unsafe.untrackedCaptures`.
- In a `Mutable` class, only an `update def` may assign a field or update an `Array` field. A plain
  `def` is checked to be read-only.
- The type without `^` (`c: S`) is a read-only view: calling an update method on it fails. `S^` is
  the exclusive view.
- A `Mutable` inner class's plain methods cannot call update methods of the outer object. A plain
  (not `Mutable`) inner class can.
- Local `var`s and local mutable collections are allowed.

What it does **not** check in 3.10.1:

- Mutators of `java.util.BitSet`, `java.util.concurrent.*`, atomics, and Scala mutable collections
  (`mutable.Map`, `ArrayBuffer`, `Queue`): they are not update methods, so a plain `def` may call
  them. Only `var` and `Array` writes are tracked.
- `any.rd` is not source syntax; use the type without `^`.
- Disjoint ownership (each thread writes its own index of one array) and "under this lock". Use
  untracked Java types (`AtomicLongArray` with `setPlain`) or a hatch.

## Patterns that work

- **Read-only view for other threads**: give a helper a closure typed `Runnable^{this.rd}` from an
  update method; it may call only plain methods of the owner
  ([E74](../../raw/scala/2026-12-19-engine-separation-checking.md)).
- **Shared per-task object outside the owner**: a nested class in the companion, not an inner
  class (an inner class captures the owner exclusively).
- A `Mutable` class cannot have a field that captures a function or a non-`Unscoped` object
  (`f: Int => R`, `current: Job^`). Keep such fields in a plain class, or mark them
  `@caps.unsafe.untrackedCaptures`.
- **Callback any thread may call**: type it `() ->{caps.any.only[caps.SharedCapability]} Unit`
  (`Engine.Wake`). A read-only method may call it; a closure over a `Mutable` object does not
  conform ([E76](../../raw/scala/2026-12-19-engine-separation-checking.md)).
- **Effects as data, not closures**: a closure that calls a scheduler method hides the
  scheduler. `Engine.After` (reaction side effects) and `Engine.HandlerOp` (watchdog handler
  effects) are enums run by `Scheduler.runAfter` / `Scheduler.runOp` ([E77](../../raw/scala/2026-12-19-engine-separation-checking.md)).
- **Loops and `match` over read-only `Mutable` elements**: lambdas over them fail on 3.10.1
  ([E78](../../raw/scala/2026-12-19-engine-separation-checking.md)); they compile on the nightly.
- **Store a read-only parameter in a field**: abstract it in a capture-set variable bounded to
  unscoped capabilities, `def attach[C^ <: {caps.any.only[caps.Unscoped]}](rs:
  Vector[Scheduler^{C}])` (`Coordinator.attach`, [E78](../../raw/scala/2026-12-19-engine-separation-checking.md)).
- **Lock helper with a closure over `this`**: `inline def locked(inline body: BitSet ->{this}
  A)`. An untyped `BitSet => A` fails ("argument hides capabilities ... overlap with the function
  prefix", [E79](../../raw/scala/2026-12-19-engine-separation-checking.md)); on 3.10.1 the
  `inline` alone hid it, on the nightly the explicit capture set is needed
  ([P6](../../raw/scala/2026-12-19-nightly-port-of-core.md)).
- **A shared capability that reads a `Mutable` object** (reaction context reads the scheduler):
  a class outside the `Mutable` class with a `Scheduler^{}` view parameter, made once in the
  constructor ([P2](../../raw/scala/2026-12-19-nightly-port-of-core.md)).

## Compiler gotchas (3.10.1)

From [E75](../../raw/scala/2026-12-19-engine-separation-checking.md):

- `private update def` trips `-Wunused` ("unset private variable"): use `private[Owner]`.
- In a clean build, `Array.clone`/`copyToArray` in a separation-checked file (or a filled local
  array assigned to a field) breaks the enum `values` of other capture-checked files
  ("synthesized tree: Policy.$values.clone()"). Assign the field first, then fill it.
- `Runnable.run` (and other Java SAMs) is read-only: an update method cannot implement it.
- The capabilities of a closure in a method body are charged to the method's callers: calling
  `schedulePhysical` (which passes a closure to `platform.submit`) from an update method fails
  ([E77](../../raw/scala/2026-12-19-engine-separation-checking.md)).
- An inner `SharedCapability` class (a reaction context) cannot reference an outer `Mutable`
  object with a tracked exclusive field, nor hold a `Mutable` field ([E77](../../raw/scala/2026-12-19-engine-separation-checking.md)).

## Nightly compiler (3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY)

The project builds on the pinned nightly since 2026-12-19 (phase 1 of the
[Capability Redesign](../project/capability-redesign.md)). `core` had 88 errors
([N2](../../raw/scala/2026-12-19-nightly-compiler-probes.md)). New rules and their fixes
([P2–P6](../../raw/scala/2026-12-19-nightly-port-of-core.md)):

| Rule (nightly) | Errors | Fix |
|---|---|---|
| An inner class charges its reads of the outer `Mutable` object to its own capture set; a `SharedCapability` class cannot capture a `Mutable` one, not even `.rd` | 57 | `Ctx`, `HandlerCtx` moved to the companion `object Scheduler`, with a read-only view parameter `s: Scheduler^{}` and `import s.*`. `update class` does not help (same errors, and creating one needs an update method) |
| A plain method cannot write an `Array` field (3.10.1 allowed it) | 16 | 9 more `private[Scheduler] update def`s (62 in all) |
| `ArrayOps` and `wrap*Array` take a pure `Array`; a field (`^{f.rd}`) or a local array written in a lambda does not conform | 10 | index lambdas: `filterNot(done(_))`, `Vector.tabulate(n)(m(_))`, `(0 until n).foreach` |
| `sortBy` takes a pure function | 3 | `map(order).sorted.map(_._2)`; key the pairs first |
| `inline` arguments are separation-checked against the signature | 10 | `locked(inline body: BitSet ->{this} A)`, `extra: ReactionInfo ->{this.rd} Boolean` |

- `Scheduler^{}` is a read-only view: no update method, no array write
  ("Cannot call update method ... since its capture set {} is read-only"). It is made once, in
  the constructor, where `this` is exclusive: `private val view: Scheduler^{} =
  this.unsafeAssumePure`. In a plain method `this.unsafeAssumePure` fails (it wants an exclusive
  argument).
- Lambdas over read-only `Mutable` elements compile now (probe C2). `FederateLink.scala` was
  tried again and reverted ([P10](../../raw/scala/2026-12-19-nightly-port-of-core.md)): it is a
  lock-guarded object of several threads, and checking it needs at least three new hatches for no
  rule the compiler could enforce.
- Unchanged: storing a read-only parameter in a field still needs the capset variable; `set` of a
  local mutable array is still not checked.

## Status per file

| File | Checked | Rule now enforced |
|------|---------|-------------------|
| `modules/core/src/reactors/Dag.scala` (`Dag`, `DagDelta`) | separation checking | immutable: no `var` field compiles ([E72](../../raw/scala/2026-12-19-engine-separation-checking.md)) |
| `modules/core/src/reactors/LevelPool.scala` (`LevelPool`, `LevelPool.Job`) | `LevelPool extends caps.Mutable` | helper threads hold `Runnable^{this.rd}`: they cannot change `est`, `woken`, `current`, nor wake helpers; `planned` and `linger` are read-only. Hatch: `Job.f` untracked ([E74](../../raw/scala/2026-12-19-engine-separation-checking.md)) |

| `modules/core/src/reactors/Engine.scala` (`Program`, `Coordinator`, `Scheduler`, `Scheduler.Priority`) | all four `extends caps.Mutable`, 62 `update def`s (53 on 3.10.1) | the coordinator holds read-only scheduler views (`runs`): it can only call their thread-safe methods; cross-thread methods (`wakeUnsafe`, `onWake`, `enqueuePhysical`, `settle`, ...) are read-only; a reaction context and a watchdog handler context cannot change the scheduler: their effects are data (`After`, `HandlerOp`) that the driver runs ([E79](../../raw/scala/2026-12-19-engine-separation-checking.md)) |

The first pass over `Engine.scala` gave 98 errors ([E73](../../raw/scala/2026-12-19-engine-separation-checking.md)).

Escape hatches left in `Engine.scala`, each with a comment: `Scheduler.coord` and the `Buffer`
and `HandlerCtx` `var`s are `@caps.unsafe.untrackedCaptures` (a shared reaction context cannot
reach a tracked exclusive field); `unsafeAssumePure` at the DSL boundary (`FederateLink.attach`,
the physical handle, the `Body.Pure` view), whose signatures belong to other files; since the
nightly also `Scheduler.view` (the contexts' read-only view, above).
`FederateLink.scala` stays unchecked ([E78](../../raw/scala/2026-12-19-engine-separation-checking.md),
[P10](../../raw/scala/2026-12-19-nightly-port-of-core.md)).

## Counts (comment-free code, base 3c0d2df vs this branch)

| File | `var` | `asInstanceOf` | `@caps.assumeSafe` | unsafe hatches | `update def` |
|------|-------|----------------|--------------------|----------------|--------------|
| `Engine.scala` | 68 → 69 | 11 → 10 | 6 → 6 | 0 → 12 | 0 → 53 |
| `LevelPool.scala` | 11 → 12 | 0 | 0 | 0 → 1 | 0 → 4 |
| `Dag.scala` | 3 → 3 | 0 | 0 | 0 | 0 |

The `var` count grows by local loop variables (loops replace lambdas over read-only views). One
`asInstanceOf` became a type pattern (`case a: AssemblyError` in mutation rejection). The
other `asInstanceOf`s read `Any`-typed engine slots (state, port and action values, queue
entries); the `@caps.assumeSafe`s mark the run-result case classes so safe code may call
their `apply`. Neither is a separation-checking matter.

## Phase 2b: separation checking for users

The engine's own separation checking is unchanged. Phase 2b uses it on the user side: `par`
demands separate reactions, split views and `Mut.delete` use `consume`, and the engine skips the
per-access checks for cap reactions. See
[Level-Parallel Assembly](../scheduling/level-parallel-footprints.md) and the compiler findings
F1–F7 in the [phase 2b raw file](../../raw/scala/2026-12-19-phase2b-cap-dsl.md).

## See Also

- [Capture-Checking Compiler Issues and Upstream Status](capture-checking-compiler-issues.md)
- [Safe Mode, Capture Checking and Related Safety Features](safe-mode-and-capture-checking.md)
- [Scala Implementation Gotchas](implementation-gotchas.md)
- [Ports as Capabilities](ports-as-capabilities.md): other `Mutable` class gotchas (E80–E95)
- [Level-Parallel Assembly](../scheduling/level-parallel-footprints.md)
