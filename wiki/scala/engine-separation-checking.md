# Separation Checking in the Engine (status 2026-12)

> Sources: first-hand compile experiments (3.10.1), 2026-12-19
> Raw: [Engine separation checking experiments](../../raw/scala/2026-12-19-engine-separation-checking.md); [Nightly compiler probes](../../raw/scala/2026-12-19-nightly-compiler-probes.md)

## Overview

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
- **Loops and `match` over read-only `Mutable` elements**: lambdas over them fail ([E78](../../raw/scala/2026-12-19-engine-separation-checking.md)).
- **Store a read-only parameter in a field**: abstract it in a capture-set variable bounded to
  unscoped capabilities, `def attach[C^ <: {caps.any.only[caps.Unscoped]}](rs:
  Vector[Scheduler^{C}])` (`Coordinator.attach`, [E78](../../raw/scala/2026-12-19-engine-separation-checking.md)).
- **Lock helper with a closure over `this`**: `inline def locked(inline body: ...)`; a plain
  method fails ("argument hides capabilities ... overlap with the function prefix",
  [E79](../../raw/scala/2026-12-19-engine-separation-checking.md)).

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

From [N2, N6, N7](../../raw/scala/2026-12-19-nightly-compiler-probes.md):

- `core` does **not** compile: 88 errors (86 in `Engine.scala`, 2 in `Model.scala`). Main
  cause: "update classes": an inner class or lambda of a `Mutable` class is read-only toward its
  owner unless it is an `update class` (57 errors in `Scheduler.Ctx`/`HandlerCtx`); a plain
  `private def` that writes an `Array` field is now rejected (16); arrays with a `.rd` capture
  do not pass to pure `Array` parameters (`toVector`, `forall(done)`; 10).
- Fixed: lambdas over read-only `Mutable` elements (`runs.map(_.peek)`, `opt.map(...)`)
  compile. So the E78 reason to keep `FederateLink.scala` unchecked may be gone (not retried:
  `core` must compile first).
- Unchanged: storing a read-only parameter in a field still needs the capset variable; `set` of a
  local mutable array is still not checked.

## Status per file

| File | Checked | Rule now enforced |
|------|---------|-------------------|
| `modules/core/src/reactors/Dag.scala` (`Dag`, `DagDelta`) | separation checking | immutable: no `var` field compiles ([E72](../../raw/scala/2026-12-19-engine-separation-checking.md)) |
| `modules/core/src/reactors/LevelPool.scala` (`LevelPool`, `LevelPool.Job`) | `LevelPool extends caps.Mutable` | helper threads hold `Runnable^{this.rd}`: they cannot change `est`, `woken`, `current`, nor wake helpers; `planned` and `linger` are read-only. Hatch: `Job.f` untracked ([E74](../../raw/scala/2026-12-19-engine-separation-checking.md)) |

| `modules/core/src/reactors/Engine.scala` (`Program`, `Coordinator`, `Scheduler`, `Scheduler.Priority`) | all four `extends caps.Mutable`, 53 `update def`s | the coordinator holds read-only scheduler views (`runs`): it can only call their thread-safe methods; cross-thread methods (`wakeUnsafe`, `onWake`, `enqueuePhysical`, `settle`, ...) are read-only; a reaction context and a watchdog handler context cannot change the scheduler: their effects are data (`After`, `HandlerOp`) that the driver runs ([E79](../../raw/scala/2026-12-19-engine-separation-checking.md)) |

The first pass over `Engine.scala` gave 98 errors ([E73](../../raw/scala/2026-12-19-engine-separation-checking.md)).

Escape hatches left in `Engine.scala`, each with a comment: `Scheduler.coord` and the `Buffer`
and `HandlerCtx` `var`s are `@caps.unsafe.untrackedCaptures` (a shared reaction context cannot
reach a tracked exclusive field); `unsafeAssumePure` at the DSL boundary (`FederateLink.attach`,
the physical handle, the `Body.Pure` view), whose signatures belong to other files.
`FederateLink.scala` stays unchecked ([E78](../../raw/scala/2026-12-19-engine-separation-checking.md)).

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

## See Also

- [Safe Mode, Capture Checking and Related Safety Features](safe-mode-and-capture-checking.md)
- [Scala Implementation Gotchas](implementation-gotchas.md)
- [Ports as Capabilities](ports-as-capabilities.md): other `Mutable` class gotchas (E80–E95)
