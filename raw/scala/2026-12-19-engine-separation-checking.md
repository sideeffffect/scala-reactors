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

## E74. `LevelPool`: helper threads get a read-only view

Rule in the comment: "Only the calling thread calls `run`"; `est` and the per-level wake count are
calling-thread state; helpers only read `current`. Steps and errors:

1. `LevelPool extends caps.Mutable`, `run`/`learn` update methods. The inner `Job` (helpers'
   `Runnable`) then fails: "Read-only method linger accesses exclusive capability
   `LevelPool.this`" — the helper code had exclusive access to the whole pool through the inner
   class (it called `wake`, which writes `current` and `woken`, behind a `lead` flag).
2. `Job extends caps.Mutable` fails twice: `Runnable.run` "is an update method, cannot override a
   read-only method"; and a `Mutable` class cannot keep the level function `f: Int => ...`:
   "Reference `Job.this.f` is not included in the allowed capture set {any} of the self type of
   class Job" (`any` classified `Unscoped`; a function is not).
3. A pool field `current: Job^` fails: "variable current's type Job^ is unclassified, but it is a
   field of class LevelPool which is classified as scala.caps.Unscoped".

What compiles: `Job` moved to the companion (no outer reference), with `f` as
`@caps.unsafe.untrackedCaptures` (one hatch) and the result slots as `AtomicReferenceArray` /
`AtomicLongArray` with `setPlain`/`getPlain` (untracked Java types; same memory semantics as the
old plain arrays, published by `left.decrementAndGet`). The lead's loop (`lead`, with `wake`) is
an update method of the pool; the helper's loop (`Job.work`) has no wake. The helper task is a
closure typed `Runnable^{this.rd}`:

```scala
val helper: Runnable^{this.rd} = () =>
  job.work()
  linger(job) // plain def: reads `current`
```

`Runnable^{ro.rd}` with `val ro: LevelPool = this` fails ("Reference `LevelPool.this.rd` is not
included in the allowed capture set {ro.rd} of the enclosing method linger"): use `this.rd`.
Probes: `woken += 1` in `linger` → "Cannot assign to field woken of LevelPool.this"; `wake(job, 1)`
in the closure → "Reference `LevelPool.this` is not included in the allowed capture set
{LevelPool.this.rd} of an enclosing function literal".

## E75. Two compiler gotchas (3.10.1)

- `private update def m` under `-Wunused:all` warns "unset private variable, consider using an
  immutable val instead" (the update flag is the `var` flag). With `-Werror` it fails. Use
  `private[Owner] update def`.
- **Separation checking leaks into other files**: in a clean build, a separation-checked file that
  calls `Array.clone`/`copyToArray`, or assigns a filled local array to a field after updating it
  (`val g = Array.fill(1)(-1L); g(0) = 3; est = g`), makes every enum of a capture-checked file
  fail: "Found: Array[Policy^{}]^{any} Required: Array[Policy] ... The error occurred for a
  synthesized tree: Policy.$values.clone()". The cached type of `clone` (`Array[T]^{fresh}`)
  is reused. An incremental build does not show it (the enum file is not recompiled). Workaround:
  assign the new array to the field first, then fill it (`est = Array.fill(..)(-1L); est(j) =
  prev(j)`). Reproduce: `scala-cli compile --server=false B.scala Z.scala` with `Z.scala` = a cc
  enum.

Bench (E74), machine shared with other agents (16 cores, load 10–16): `./mill bench.runJmh -f 1
-wi 3 -w 1 -i 5 -r 1 -p shape=heavyW4,fanW4 'ReactionBench.zio'`, base (b7a0538) and new run
alternately three times. `heavyW4` ms/op: base 13.7, 16.3, 14.6; new 14.3, 15.1, 11.6. `fanW4`:
base 65.0, 77.1, 59.1; new 63.1, 77.9, 51.8. No regression. (A first single run showed `zio
heavyW4` 14.0 → 37.6 ± 21.6: noise.)
