# Separation checking for the engine: experiments

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-19
> Published: 2026-12-19

Goal: put the mutable state of the effect-free engine (`modules/core/src/reactors/`) under capture
and separation checking, so that ownership rules in comments become compile errors. Probes with
scala-cli 3.10.1 (`-experimental`), then in-tree with `./mill core.compile`.

## E70. What `caps.Mutable` checks in 3.10.1

```scala
import language.experimental.captureChecking
import language.experimental.separationChecking

final class S extends caps.Mutable:
  private var n = 0
  private val arr = new Array[Long](4)
  private val bs = java.util.BitSet(4)
  private val q = mutable.Queue.empty[Int]
  def sneakyVar(): Unit = n += 1     // error
  def sneakyArr(): Unit = arr(0) = 1 // error
  def sneakyBs(): Unit = bs.set(1)   // compiles
  def sneakyQ(): Unit = q.enqueue(1) // compiles
  update def ok(): Unit = { n += 1; arr(0) = 1 }

def reader(c: S): Unit = c.ok()      // error
def writer(c: S^): Unit = c.ok()     // ok
```

- `S` without `^` is the read-only view: "Cannot call update method inc of c since its capture set
  {c} is read-only".
- A non-update method that assigns a field: "Cannot assign to field n of S.this since the access is
  in method sneakyVar, which is not an update method". The same for `Array.update`.
- **Not tracked**: `java.util.BitSet`, `java.util.concurrent.*`, atomics, and the Scala mutable
  collections (`mutable.Queue`, `mutable.Map`, `ArrayBuffer`, ...). Their mutators are ordinary
  methods in 3.10.1, so a non-update method may call them.
- `any.rd` is not source syntax in 3.10.1 ("Not found: capability any"); the read-only view is the
  type without `^`.
- Local `var`s and local mutable collections in a method are fine in a file with separation
  checking; only class fields need `Mutable`/`Stateful`.

## E71. Inner classes of a `Mutable` class

```scala
final class Outer extends caps.Mutable:
  private var vals = Array.fill[Any](4)(null)
  update def set(i: Int, v: Any): Unit = vals(i) = v
  def get(i: Int): Any = vals(i)
  final class Inner(val k: Int):          // plain class
    def write(): Unit = set(k, 1)         // compiles
```

A plain inner class captures `Outer.this` exclusively and may call update methods from any method.
With `final class Inner(...) extends caps.Mutable`, the same `write` fails: "Read-only method write
accesses exclusive capability `Outer.this`; method write should be declared an update method to
allow this". So an inner class that must only read its outer is a `Mutable` inner class whose
methods are not update methods.

## E72. `Dag.scala` under separation checking

Adding both imports to `Dag.scala` compiles unchanged: `Dag` and `DagDelta` have no fields that
change, and the local `var`s and local `mutable.Map`/`Queue`/`Stack` of `update`, `build` and
`relevel` are allowed. Probe: a `private var probe = 0` in `Dag` then fails with "Mutable variable
probe is defined in a class that does not extend `Stateful` or `Mutable`". So the comment
"immutable" is now a compiler check.

## E73. Whole `Engine.scala` with capture and separation checking (first pass)

Turning both on for the 2655-line `Engine.scala` gives 98 errors in the first pass (cc reports in
stages, so more follow). Kinds: `var` in non-`Mutable` classes (`Program`, `Coordinator`,
`Scheduler`, `Buffer`); a class with `Array` fields "needs to extend Capability"; `Runnable`
lambdas that capture `Coordinator.this` (`Found: Runnable^{Coordinator.this} Required:
Runnable`); a `Coordinator^{any.rd}` passed where a pure `Coordinator` is required.
