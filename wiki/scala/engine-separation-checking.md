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

## Status per file

| File | Checked | Rule now enforced |
|------|---------|-------------------|
| `modules/core/src/reactors/Dag.scala` (`Dag`, `DagDelta`) | separation checking | immutable: no `var` field compiles ([E72](../../raw/scala/2026-12-19-engine-separation-checking.md)) |

A first pass over all of `Engine.scala` gives 98 errors
([E73](../../raw/scala/2026-12-19-engine-separation-checking.md)); it is converted class by class.

## See Also

- [Safe Mode, Capture Checking and Related Safety Features](safe-mode-and-capture-checking.md)
- [Scala Implementation Gotchas](implementation-gotchas.md)
