# Separation Checking in the Engine (status 2026-12)

> Sources: first-hand compile experiments (3.10.1), 2026-12-19
> Raw: [Engine separation checking experiments](../../raw/scala/2026-12-19-engine-separation-checking.md)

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

## Compiler gotchas (3.10.1)

From [E75](../../raw/scala/2026-12-19-engine-separation-checking.md):

- `private update def` trips `-Wunused` ("unset private variable"): use `private[Owner]`.
- In a clean build, `Array.clone`/`copyToArray` in a separation-checked file (or a filled local
  array assigned to a field) breaks the enum `values` of other capture-checked files
  ("synthesized tree: Policy.$values.clone()"). Assign the field first, then fill it.
- `Runnable.run` (and other Java SAMs) is read-only: an update method cannot implement it.

## Status per file

| File | Checked | Rule now enforced |
|------|---------|-------------------|
| `modules/core/src/reactors/Dag.scala` (`Dag`, `DagDelta`) | separation checking | immutable: no `var` field compiles ([E72](../../raw/scala/2026-12-19-engine-separation-checking.md)) |
| `modules/core/src/reactors/LevelPool.scala` (`LevelPool`, `LevelPool.Job`) | `LevelPool extends caps.Mutable` | helper threads hold `Runnable^{this.rd}`: they cannot change `est`, `woken`, `current`, nor wake helpers; `planned` and `linger` are read-only. Hatch: `Job.f` untracked ([E74](../../raw/scala/2026-12-19-engine-separation-checking.md)) |

A first pass over all of `Engine.scala` gives 98 errors
([E73](../../raw/scala/2026-12-19-engine-separation-checking.md)); it is converted class by class.

## See Also

- [Safe Mode, Capture Checking and Related Safety Features](safe-mode-and-capture-checking.md)
- [Scala Implementation Gotchas](implementation-gotchas.md)
