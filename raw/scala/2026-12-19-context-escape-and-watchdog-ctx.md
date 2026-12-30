# Context escape and the watchdog handler context: experiments

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log;
> lf-lang/lingua-franca `core/src/main/java/org/lflang/generator/c/CWatchdogGenerator.java` (master)
> Collected: 2026-12-19
> Published: 2026-12-19

Probes: `scala-cli compile --server=false -S 3.10.1 --extra-jars out/core/compile.dest/classes
-O -experimental f.scala`, after `./mill core.compile`.

## E53. Which escapes of `Ctx` does capture checking already reject?

Start: `trait Ctx[-E] extends caps.SharedCapability`, bodies are `Ctx[E] ?-> Unit` by value,
`Reactor extends caps.Pure`. Sources with `import language.experimental.captureChecking`:

| Escape | Result |
|---|---|
| `Store.c = Some(summon[Ctx[Nothing]])` (global `var c: Option[Ctx[Nothing]^]`) | rejected: "capability `contextual$1` cannot flow into capture set {any} ... not visible from any in variable c" |
| `logicalAction[Ctx[Nothing]^]()`, body `a.schedule(summon[Ctx[Nothing]])` | rejected: "cannot flow into capture set {any} of value a" |
| `class Box extends caps.Mutable { var c: Option[Ctx[Nothing]^]; update def put(x: Ctx[Nothing]^) }` | rejected inside `put`: "x ... is not visible from any in variable c" |
| `new Thread(() => out.set(1)).start()` | rejected by `BodyCheck`: "java.lang.Thread.start is nondeterministic" |
| `ex.execute(() => out.set(1))`, `ex: java.util.concurrent.Executor` (constructor parameter) | **compiles** |
| `Future(out.set(1))` with `ExecutionContext.Implicits.global` | **compiles** |

Also with `import language.experimental.safe`:

- `Future(out.set(1))(using ec)`, `ec: ExecutionContext` parameter: rejected ("Cannot refer to
  method apply in object Future from safe code").
- `ex.execute(() => out.set(1))`, `ex: Executor` parameter: **compiles**. Safe mode checks
  references to static symbols only; `execute` is a method of a value. `Executor` is no capability
  class, so a `caps.Pure` reactor may hold one.

Conclusion: the feature 033 run-time scenario (`Keeper`) compiled only because the feature steps
are compiled without capture checking. In capture-checked code, the holes are library signatures
that are not capture-checked (Java, `scala.concurrent`): a parameter of type `Runnable` accepts a
closure that captures any capability.

## E54. A different capability classifier does not close the hole

```scala
trait C extends caps.ExclusiveCapability:
  def use(): Unit
def body(f: C ?-> Unit): Unit = ()
def ok(ex: java.util.concurrent.Executor) = body { val c = summon[C]; ex.execute(() => c.use()) }
```

Compiles. Storing `summon[C]` in a global `var kept: Option[C^]` is rejected as with
`SharedCapability`. An unchecked parameter is `^{any}` and takes every capability, whatever its
classifier. `any.only[caps.Control]` in a parameter type: "Not found: capability any" (wrong
spelling in 3.10.1; not pursued, because the unchecked library cannot be changed anyway).
Dead end: changing the classifier of `Ctx` buys nothing.

## E55. `BodyCheck`: the context is never a value

Rule in the macro traverser (pre-order): mark as allowed (by identity, `IdentityHashMap`) the
arguments of an `Apply` whose function type is an implicit `MethodType` (`m.isImplicit`), the
qualifier of every `Select`, and the right side of an inliner binding (`isBinding`). Any other
`Ident` with `tpe.widen <:< TypeRepr.of[Ctx[Nothing]]` (every `Ctx[X]`, because `Ctx` is
contravariant) is an error: "reaction context used as a value: it may only be a `using` argument,
so that it cannot outlive its reaction". `summon[Ctx[X]]` inlines to the context's `Ident`
(wrapped in `Inlined`/`Typed`), so `strip` removes those wrappers before the identity check.

Results without capture checking (plain `import reactors.*`):

- rejected: `kept = Some(summon[Ctx[Nothing]])`, `val c = summon[Ctx[Nothing]]`,
  `keep(summon[Ctx[Nothing]])` (explicit parameter).
- accepted: `out.set(1)`, `a.schedule(2)`, `n.update(_ + 1)`, `elapsed`,
  `summon[Ctx[Nothing]].tag`, `List(1, 2).foreach(x => out.set(x))`, a helper
  `def helper(x: Int)(using Ctx[out.type])`, `requestStop()`.
- still compiles (run-time only): `later = Some(() => out.set(1))` (a closure that captures the
  context through an implicit argument), and a helper that stores its `using` context.

Gotcha: the macro runs before capture checking, so its error hides the cc error. Tests of
`LeakRejected` that used `Some(summon[Ctx[Nothing]])` now get the macro error; they were rewritten
with a helper `def grab(using c: Ctx[Nothing]): Ctx[Nothing]^{c} = c` and `box.set(Some(grab))`,
which capture checking still rejects ("cannot flow"), also in a deadline handler.

## E56. `BodyCheck`: no thread hand-off

New owner set in `BodyCheck.reason`: `java.util.concurrent.{Executor, ExecutorService,
ScheduledExecutorService, Executors, ForkJoinPool, CompletableFuture}`, `java.util.Timer`,
`scala.concurrent.{Future, Promise, ExecutionContext, ExecutionContextExecutor}` (and the `$`
module classes). Message: "nondeterministic reaction body: java.util.concurrent.Executor.execute
runs code on another thread".

- `ex.execute` on a `ThreadPoolExecutor` resolves to `ThreadPoolExecutor.execute`, not in the set.
  Fix: also test `s.allOverriddenSymbols` (an `Iterator[Symbol]` in 3.10.1, so no `::`). The error
  names the overridden `Executor.execute`.
- `x == s` on two `Symbol`s fails under `-language:strictEquality` ("Values of types Symbol and
  Symbol cannot be compared"); restructure with `orElse` instead.
- `java.util.concurrent` as a whole cannot be banned: feature 014 uses a `CountDownLatch` in a
  reaction body (a test that forces a lag).

## E57. Upstream: what may a watchdog handler do?

`CWatchdogGenerator.generateInitializationForWatchdog` gives the handler: `self` (the reactor's
state), for each effect a local for an `Action` (`generateActionVariablesInHandler`) or a `Mode`
(`reactor_mode_t*` and a change type, reset or history), and the watchdog itself
(`watchdog_t* w`). No input or output locals. So upstream: state, schedule action effects, switch
mode effects, physical time (it is C), no ports. This runtime already forbade modes (014 doc,
assembly check) without listing it as a deviation; now listed (033 deviation 7, 014).

## E58. `ClockCtx`: the watchdog handler context

```scala
trait ClockCtx[-E] extends Ctx[E]:         // physicalTime, physicalNow(), sleep(d)
trait PhysicalCtx[-E] extends ClockCtx[E]: // checkDeadline(b), updateDeadline(d)
// Reactor.watchdog: handler: ClockCtx[e1.Key | ...] ?-> Unit; effects e1..e4: Action[?]
// Dsl.scala: physicalTime/physicalNow/physicalElapsed/sleep take ClockCtx[Nothing]
```

Safe-mode results:

| Handler | Error |
|---|---|
| `watchdog(5.ms)(updateDeadline(1.ms))` | "No given instance of type reactors.PhysicalCtx[Nothing] was found for parameter c of method updateDeadline" |
| `watchdog(5.ms, out)(out.set(1))` | "Found: (B.this.out : B.this.Out[Int]) Required: reactors.Action[?]" |
| `watchdog(5.ms, m.reset)(setMode(m))` | "Required: reactors.Action[?]" |
| `watchdog(5.ms, v)(v.start())` (`v` a watchdog) | "Required: reactors.Action[?]" |
| `watchdog(5.ms)(out.set(1))` | "No given instance of type reactors.Ctx[(E.this.out : ...) & E.this.out.Group]" |
| `watchdog(5.ms)(setMode(m))` | "No given instance of type reactors.Ctx[(C.this.m.reset : reactors.ModeTransition) & ...]" |
| `watchdog(5.ms, a) { n.update(_ + 1); a.schedule(1); requestStop(); physicalNow - physicalTime }` | compiles |

Side effect: `physicalNow` in a logical reaction now reports "No given instance of type
reactors.ClockCtx[Nothing]" (was `PhysicalCtx`); 033 `PhysicalTimeOnlyInPhysicalReactions` error
text changed to "ClockCtx". A port read in a handler stays a `BodyCheck` error ("undeclared read");
making it a type error would need a read capability on every port read (not done).

## E59. Run-time checks kept

- `LiveContext.open` stays: a closure in a source without capture checking, a helper that stores
  its `using` context, and unchecked-library callbacks can still keep a context. The 033
  run-time scenario now keeps a closure (`later = Some(() => out.set(1))`).
- `Engine.HandlerCtx.no(...)` stays: the untyped `rc` (package-private) and LF programs elaborated
  at run time (`Elaborator`, `watchdogWith` with `EffectRef`s) do not go through the typed
  builders. The 014 run-time scenario for `HandlerEffectsAreOwnActions` now uses an action of a
  child (a port no longer compiles).
