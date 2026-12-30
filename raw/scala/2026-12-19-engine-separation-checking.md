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

## E76. A callback any thread may call: `Wake`

`Scheduler.waiter` stored a `() => Unit`. Calling a stored `() => Unit` from a read-only method is
an exclusive use (`() => Unit` is `() ->{any} Unit`), so `wakeUnsafe` (called by other threads)
had to be an update method. Fix: `type Wake = () ->{caps.any.only[caps.SharedCapability]} Unit`
(in `object Engine`). A probe confirmed that a closure that captures a `Mutable` object does not
conform to `Wake`; a closure over shared capabilities (a driver's `Dispatcher`) does.
`caps.any.only[caps.SharedCapability]` is source syntax (unlike `any.rd`).

## E77. Classifier limits that shaped `Engine.scala`

- A `Mutable` class may hold only `Unscoped` fields; `Unscoped` and `SharedCapability` cannot be
  combined in one class.
- `Ctx` (a reaction context) extends `ReactionContext`, a `SharedCapability`. An inner shared
  class cannot reference an outer `Mutable` object that has a tracked exclusive field
  (`coord: Coordinator^`), and cannot hold a `Mutable` field (`buf: Buffer^`). So:
  `Scheduler.coord` is `@caps.unsafe.untrackedCaptures` (the coordinator is lock-guarded and
  shared by all schedulers), and `Buffer` stays a plain class with six untracked `var`s.
- `Buffer.after` held closures that call scheduler methods. Replaced by data: `enum After`
  (`Physical`, `StartWatchdog`, `StopWatchdog`), run by `Scheduler.runAfter`.
- The watchdog handler context (`HandlerCtx`) collected `() => Unit` effects:
  `ArrayBuffer[() => Unit]` "hides enclosing instance of class Scheduler". Replaced by data:
  `enum HandlerOp` (`Physical(handle, v, extra)`, `Logical`, `Stop`), run by `Scheduler.runOp`.
- 3.10.1 charges the capabilities of a closure in a method body to the method's callers:
  `runOp` calling `schedulePhysical` (whose body passes a closure to `platform.submit`) failed
  with "References {Scheduler.this.rd, reactors.Engine, any.only[SharedCapability]} are not all
  included in the allowed capture set {Scheduler.this.rd}". Storing the physical handle
  (`handleOf(a)`, made pure with `unsafeAssumePure`) in `HandlerOp.Physical` and calling
  `h.schedule` avoids it.

## E78. Lambdas over read-only `Mutable` elements

`schedulers.foreach(_.release())`-style lambdas over a `Vector[Scheduler]` (read-only elements)
fail with a self-contradictory message (the lambda's own type is "not included" in itself). Loops
(`while`) and `match` (instead of `Option.flatMap`/`foreach`) work. `FederateLink.scala` was
tried as a `Mutable` class and reverted: the coordinator's lambdas over `link` fail the same way.

Storing a read-only parameter in a field also fails: in
`update def attach(rs: Vector[Scheduler])`, `runs = ... rs(k) ...` gives "Local any in the type
of parameter rs leaks into capture scope of method attach", and after the store every use of
`runs` reports the same. `consume`, `unsafeAssumePure` on the element (it instantiates a fresh
exclusive root) and an untracked `runs` do not help. A capture-set variable bounded to unscoped
capabilities does: `update def attach[C^ <: {caps.any.only[caps.Unscoped]}](rs:
Vector[Scheduler^{C}])`. Without the bound: "capability `C` is not classified as trait Unscoped".

## E79. `Engine.scala` result

`Program`, `Coordinator`, `Scheduler` and `Scheduler.Priority` extend `caps.Mutable`; 53
`update def`s. The 98 first-pass errors are gone. Fixes in the separation phase:

- `Coordinator.locked(body: BitSet => A)` called with closures over `Coordinator.this` failed
  ("argument hides capabilities {Coordinator.this} ... overlap with the function prefix"); typing
  `body` as `BitSet ->{this} A` failed on the read-only scheduler views (`any.rd`). `inline def
  locked(inline body: ...)` passes: the check sees the inlined body.
- `attach`: capture-set variable (E78).
- `HandlerCtx`: `HandlerOp` (E77).

Escape hatches left (each with a comment in the code): `Scheduler.coord` untracked; six `Buffer`
vars and `HandlerCtx.slept` untracked (a shared context cannot hold a tracked `var`);
`unsafeAssumePure` for `FederateLink.attach` (not capture-checked), the physical handle
(`Context.scala` returns a pure handle), and the `Body.Pure` view (`LiveContext` takes a pure
`View`). No `asInstanceOf` or `@caps.assumeSafe` was removable in `Engine.scala`: the casts read
`Any`-typed engine slots (state, action values), and the `assumeSafe`s mark calls into
non-safe-mode code.

Bench: `./mill bench.runJmh -f 1 -wi 3 -w 1 -i 5 -r 1 -p shape=heavyW4,fanW4
'ReactionBench.(zio|typelevelVirtual)'`, base 3c0d2df and new alternated three times, ms/op
(shared machine, load 5–6):

| Benchmark | base | new |
|-----------|------|-----|
| zio heavyW4 | 11.8, 11.7, 12.1 | 11.9, 11.7, 12.1 |
| zio fanW4 | 52.3, 52.9, 55.6 | 52.6, 52.1, 53.6 |
| typelevelVirtual heavyW4 | 16.4, 16.1, 16.3 | 19.0, 16.4, 18.4 |
| typelevelVirtual fanW4 | 320, 325, 391 | 435, 321, 347 |

zio: no change. typelevelVirtual heavyW4 looked 0–15% slower; three more alternated runs of it
alone, under heavier load, gave base 53.8, 26.6, 58.5 and new 34.3, 73.6, 85.7 (errors ±18 to
±182): noise dominates. Both families run the same engine code, and zio is unchanged, so no
regression is assumed; re-measure on a quiet machine.
