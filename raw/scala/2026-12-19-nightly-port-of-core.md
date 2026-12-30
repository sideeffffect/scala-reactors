# Port of `core` (and the project) to the Scala nightly: errors and fixes

> Source: first-hand compile experiments on scala-reactors, Scala 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY (and 3.10.1 for comparison), Mill 1.4.0, session log
> Collected: 2026-12-19
> Published: 2026-12-19

Phase 1 of the capability redesign: the whole project on the pinned nightly, behaviour unchanged.
Start: merge of `cc/nightly-probes` (0ee81ab) into `docs/safe-scala-capture-checking-research`;
`core` had 88 errors (86 `Engine.scala`, 2 `Model.scala`), see the probes file N2.

## P1. Fast compile loop

Mill shows 10 errors. All of them, with the build's flags, in 14 s:

```sh
V=3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY; R=https://repo.scala-lang.org/artifactory/maven-nightlies
java -Xss8m -cp "$(cs fetch -r $R org.scala-lang:scala3-compiler_3:$V --classpath)" dotty.tools.dotc.Main \
  -classpath "$(cs fetch -r $R org.scala-lang:scala3-library_3:$V --classpath)" -d out-core \
  -color:never -deprecation -feature -unchecked -Wunused:all -language:strictEquality -experimental \
  $(find modules/core/src -name '*.scala')
```

A snippet against the result: add `out-core` to `-classpath`. Later phases (separation checking,
erasure checks) report only after the earlier ones are clean: the count went 88, 89, 32, 3, 12, 1, 0.

## P2. Reaction and handler contexts read the scheduler (57 errors)

`Scheduler.Ctx` and `Scheduler.HandlerCtx` were inner classes of the `Mutable` `Scheduler` and
extend `ReactionContext` (a `Ctx`, so a `caps.SharedCapability`). Every read of the scheduler:

```
Reference `Scheduler.this.rd` is not included in the allowed capture set {any, any²} of the self type of class Ctx.
where:    any  is a root capability classified as SharedCapability in the type of class Ctx
```

`HandlerCtx`: "... not included in the allowed capture set 's3 of the enclosing class HandlerCtx".
3.10.1 did not charge outer reads to the inner class. A shared capability cannot capture a
`Mutable` (Unscoped) one, not even read-only.

Tried: `update class Ctx` (the nightly's new nested-class modifier): the same errors, plus
"Cannot create an instance of update class HandlerCtx of Scheduler.this since the access is in
method handlerError, which is not an update method." An inner class with a constructor parameter
`s: Sched^{}` still reports `Sched.this.rd` at `s.read(i)`.

Works (probe P2/P3): the classes in the companion `object Scheduler`, with a parameter
`s: Scheduler^{}` and `import s.*` (companion access reaches private members);
the scheduler passes `private val view: Scheduler^{} = this.unsafeAssumePure` (in the
constructor `this` is exclusive; in a plain method `this.unsafeAssumePure` fails: "{any} is an
exclusive capture set ... cannot subsume a read-only capture set"). `Scheduler^{}` stays
read-only:

```
s.put(i, 1)   // Cannot call update method put of CtxA.this.s since its capture set {} is read-only.
s.arr(i) = 3  // Cannot call update method update of Array[Int] since its capture set {} is read-only.
```

Constructor parameters the contexts read (`cfg`, `platform`, `coord`) became `private val`s.
`HandlerCtx.applyAll` wrote `stateVal`: now it only returns its ops, and `handlerError` (an
`update def`) applies `ctx.states`.

## P3. Plain methods that write array fields (16 errors)

```
Cannot call update method update of Array[Option[reactors.Tag]]^{Scheduler.this.rd}
since its capture set {Scheduler.this.rd} is read-only.
```

`scheduleAction`, `setPort`, `start`, `triggerBuiltin`, `deliver`, `startFresh`, `transition`,
`handlerError`, then their caller `propagate`, became `private[Scheduler] update def` (all callers
were already update methods). 3.10.1 accepted the writes in a plain `private def`.

## P4. Arrays with a `.rd` capture where a pure `Array` is expected (10 errors)

`ArrayOps` and `wrap*Array` take a pure `Array[T]`; a field of a `Mutable` class is
`Array[T]^{this.f.rd}`; a local array written in a lambda is `^{m.rd}`:

```
Found:    Array[Boolean]^{Coordinator.this.done.rd}
Required: Array[Boolean]
```

Fixes: `filterNot(done)` -> `filterNot(done(_))` (also `filter`, `forall`); `m.toVector` ->
`Vector.tabulate(n)(m(_))`; `net.indices.foreach` -> `(0 until n).foreach`;
`key.exists(p)` -> `(0 until key.length).exists(i => p(key(i)))`;
`o.supervisors.zip(restarts)` -> `zipWithIndex.map((s, i) => s -> restarts(i))`.
`m.iterator.toVector` fails the same way. A local array not captured by a lambda converts fine.

## P5. Lambdas over `this.rd` passed to pure parameters (3 errors)

`Seq.sortBy` takes a pure function:

```
Found:    (rid: Int) ->{Scheduler.this.Priority.rd} (Long, Int)^'s5
Required: Int -> (Long, Int)^'s6
```

`from(...).sortBy(order)` -> `from(...).map(order).sorted.map(_._2)` (`order(rid)` is
`(key, rid)`, so the order is the same); `bufs.sortBy((rid, _) => Priority.order(rid))` ->
`bufs.map(b => (Priority.order(b._1), b)).sortBy(_._1).map(_._2)`.

## P6. Separation: closure arguments overlap the prefix (10 errors)

`Coordinator.locked` is `inline def locked[A](inline body: mutable.BitSet => A)`. On 3.10.1 the
check saw the inlined body; the nightly checks the argument against the signature:

```
Separation failure: argument of type (_$13: BitSet) ->{Coordinator.this, ...} Unit
to method locked: [A](body: scala.collection.mutable.BitSet => A): A
corresponds to capture-polymorphic formal parameter body ... and hides capabilities {Coordinator.this}.
Some of these overlap with the captures of the function prefix
```

Fix: `inline body: mutable.BitSet ->{this} A` (on 3.10.1 this type failed on the read-only
scheduler views, E79; on the nightly it passes). Same for `triggerBuiltin(kind, extra:
ReactionInfo => Boolean)` -> `ReactionInfo ->{this.rd} Boolean`.

## P7. Curried context-function literals (2 errors in core, every body in users)

`Model.scala:618` `BodyCheck.inspect[CtxOf[K, E] ?-> CanThrow[X] ?-> Unit](body, this)`:

```
Found:    (erased x$1: CanThrow[X]^) ?->{contextual$4} Unit
Required: (erased x$1²: CanThrow[X]^) ?-> Unit
```

After that fix, every reaction body in generated code failed the same way. Minimal repro
(`R2.scala`): 3.10.1 compiles all four; the nightly rejects `t2` only:

```scala
import language.experimental.captureChecking
import language.experimental.saferExceptions
trait Ctx[-E] extends caps.SharedCapability
def use(using Ctx[Int]): Unit = ()
def r1(body: (Ctx[Int], CanThrow[Nothing]) ?-> Unit) = ()
def r2(body: Ctx[Int] ?-> CanThrow[Nothing] ?-> Unit) = ()
def r3(body: (Ctx[Int], String) ?-> Unit) = ()
def r4(body: Ctx[Int] ?-> Unit) = ()
def t1 = r1 { use }
def t2 = r2 { use }   // nightly: Found (erased x$1: CanThrow[Nothing]^) ?->{contextual$1} Unit, Required ... ?-> Unit
def t3 = r3 { use }
def t4 = r4 { use }
```

Passing a curried context function *value* where the same curried type is expected
(`def g(body: C ?-> String ?-> Unit): C ?-> String ?-> Unit = body`) fails on both 3.10.1 and the
nightly (the eta-expansion's inner closure captures the outer parameter).

Fix: the body type is one context function of two parameters, `(CtxOf[K, E] & Ctx[E], CanThrow[X])
?-> Unit` (`MutationBuilder`: `(MutCtx[E], CanThrow[X]) ?-> Unit`); `Throwing.run` calls
`body(using c, canThrowAny)`. `body(using c, summon[CanThrow[X]])` fails: "implicit argument to an
erased parameter fails to be a pure expression". User code is unchanged (a block adapts to either
shape). `BodyCheck.applied` already follows a single `apply` with two arguments.

## P8. Closure for a match-type context parameter of a generic class (every body)

With the uncurried body, every `reaction(...) { ... }` still failed, even `{ () }`:

```
Found:    (x$1: reactors.Ctx[Nothing]^, erased x$2: CanThrow[Nothing]^) ?->'s1 Unit
Required: (x$1²: reactors.CtxOf[reactors.LogicalClock, Nothing]^, erased x$2²: CanThrow[Nothing]^) ?-> Unit
Note that capability `any` cannot flow into capture set {}.
where:    any  is a root capability classified as SharedCapability in the type of type CtxOf
```

Minimal repro (`R5.scala`): `class B[E, K <: Clock]: def a4(body: CtxOf[K, E] ?-> Unit)`,
`B[Nothing, L]().a4 { () }` fails on **both** 3.10.1 and the nightly; the same method `inline`
passed on 3.10.1 (inline arguments were not checked) and fails on the nightly. A non-generic
`def r(body: CtxOf[L, Int] ?-> Unit)` passes on both.

Fix (`R7.scala`): `CtxOf[K, E] & Ctx[E]`. The logical clock still rejects a physical-time call
("No given instance of type PCtx[Nothing] was found"); the physical clock still allows it.

## P9. Other modules

- `core.test` `Compile.scala`: `StoreReporter.removeBufferedMessages` takes no context on the
  nightly ("Missing arguments for method apply in trait LinearSeqOps" at
  `.removeBufferedMessages(using NoContext)`); drop the `using`.
- `LevelPool.scala`: `@annotation.nowarn("msg=Catching Throwable")` on `case e: Throwable =>` -> "@nowarn
  annotation does not suppress any warnings" (the nightly does not warn there); removed.
- Every other module compiled unchanged once `core` did (`./mill clean && ./mill -k __.compile`:
  SUCCESS, 1609 tasks, 80 s).
- Full check: `./mill clean && ./mill __.checkFormat` SUCCESS (93 tasks); `./mill -k __.test`
  (429 s, load average 21–28 on a shared 16-core machine): features 1105 scenarios per family
  passed, crosscheck 5 passed, munit 200 tests in 23 suites, 1 failed:
  `literature.carbrake.CarBrakeSuite` (a 30 ms pedal deadline reported "DEADLINE MISSED").
  `./mill literature-zio.test` alone: nightly 1 of 4 runs green, then 2 of 2 green; the base
  (74e2bcf, Scala 3.10.1, separate worktree, same load) 1 of 4 runs green, failing CarBrakeSuite,
  DeadlinesSuite and TrainDoorSuite. Real-time flakiness under load, not a regression.

## P10. `FederateLink.scala` under separation checking (tried, reverted)

`extends caps.Mutable`, `update def` for `onStart`, `close`, `fail`, `rtiFailed`, `attach`,
`receive`, callbacks typed `Either[ReactorError, Long] -> Unit`. No lambda error (the nightly fix
holds), but 5 errors:

```
FederateLink.scala:64  early.foreach((from, f) => c.receive(from, f))  Cannot call update method receive of c since its capture set {c} is read-only.
FederateLink.scala:87  case Some(c) => c.receive(from, other)          ... since its capture set {} is read-only.
Engine.scala:148       link.foreach(_.attach(coord.unsafeAssumePure))  Cannot call update method attach of _$2 since its capture set {_$2} is read-only.
Engine.scala:707       val republish: Runnable^{this} = ...            References {..., any.rd, ...} are not all included in the allowed capture set {Coordinator.this}
Engine.scala:741       l.rtiFailed()                                   Cannot call update method rtiFailed of l since its capture set {l} is read-only.
```

The link is shared by transport threads (`receive`), the runtime (`onStart`, `close`, `fail`)
and the coordinator (`send`, `rtiFailed`), all under its lock or `@volatile`. Making it checked
needs an exclusive `Coordinator^` stored in `target` (untracked or a capset variable), exclusive
`Option[FederateLink^]` fields in `Program` and `Coordinator`, and new types for the
coordinator's runnables: at least three new hatches for no rule the compiler could then enforce
(separation checking has no "guarded by this lock"). Reverted.
