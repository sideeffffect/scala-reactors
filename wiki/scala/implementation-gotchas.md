# Scala Implementation Gotchas

> Sources: First-hand implementation of the runtime and LF tools, Scala 3.10.1, cats-effect 3.7.1, 2026-12-03; features 031–032, 2026-12-06; literature-zio timing tests, 2026-12-19; port to the Scala nightly, 2026-12-19; functional DSL migration of `core`, 2026-12-29
> Raw: [Port of core to the nightly](../../raw/scala/2026-12-19-nightly-port-of-core.md)

## Overview

Compiler errors, macro tricks and cats-effect pitfalls met while building the
[runtime](../project/runtime-implementation.md) and [LF tools](../project/lf-tools.md). Each item
has the symptom and the fix.

## Scala 3 macros (`modules/core/src/reactors/Meta.scala`)

- **Enclosing val name** (`ValName`): walk `Symbol.spliceOwner` up to the first `val`.
  `Expr(ValName(name))` fails ("no given ToExpr"); build it with a quote:
  `'{ ValName(${Expr(name)}) }`.
- **Type name as text** (`TypeName[T]`): `TypeRepr.of[T].show(using Printer.TypeReprShortCode)`.
- **Source text of an argument** (`SourceText.of`): `arg.asTerm.pos.sourceCode`.
  - A context-function argument (`ReactionContext ?=> Unit`, the imperative body form removed
    2026-12-29) arrives as a closure
    (`Block(List(DefDef(...)), Closure)`); take the position of the `DefDef` right-hand side, or
    the text is empty.
  - Pass the context function with its type: `SourceText.of[ReactionContext ?=> Unit](body)`.
    Without it the compiler applies the function to a context first.
  - A constant (inlined literal) has no source position; fall back to
    `tree.show(using Printer.TreeShortCode)`.
- Dedent of captured or LF body text: when the first line starts on its own line, its
  indentation counts too. Before 2026-12-02 `Code.dedent` ignored it and flattened code nested
  under `for ... do` / `if ... then`; often a compile error, sometimes silently wrong.
- `pos.sourceCode` starts at the first token, so a body like `if a then\n    b` lost the column
  of its first line and dedent flattened the nested lines (2026-12-06). Fix in
  `SourceText.sourceImpl`: prefix `"\n" + " " * startColumn` when the code does not start with
  `{`. Found by the LF round trip of the Primary/Backup example.
- An `inline` method that captures source must stay `inline` in every forwarder, or the text is
  that of the forwarder's parameter.
- A by-value body of a curried context type (`Ctx ?-> CanThrow[X] ?-> Unit`) is eta-expanded as
  `body$proxy.apply(c).apply(x)`: follow `apply` chains to the proxy, but only `apply` (a proxy
  such as `Reactor_this` also occurs inside a user body). `BodyCheck.applied`, E50.
  Since the nightly port the body type is uncurried, `(CtxOf[K, E] & Ctx[E], CanThrow[X]) ?->
  Unit` (eta-expansion `body$proxy.apply(c, x)`); the chain case stays for other curried bodies.
  (Old DSL, deleted 2026-12-19; the capability DSL body is `(Context[K], Uses[U], CanThrow[X])
  ?->{C} Unit`.)
- `report.info` from a macro shows only the first diagnostic at one position; debug with
  `println` and `scala-cli --server=false`.
- `report.error` from `BodyCheck` can fire several times for one position (the body is reached on
  more than one path); keep a set of `(pos.start, message)` (E62).
- A hex float literal (`0x1.0p-53`) does not parse in Scala 3; with `strictEquality`, compare
  generic values with `equals` (E65).

## Names and imports

- A test class whose name is also an object of package `reactors` (`Undeclared`) cannot be built
  with its constructor proxy: "shadows outer reference to object Undeclared in package reactors".
  Rename it or use `new` (E65).

- A nested class in an object that defines `tag(...)` sees the object's `tag`, not the DSL's
  top-level `tag`: write `reactors.tag` (E52).

- `import scala.concurrent.duration.*` clashes with the runtime's own `Duration` and
  `Deadline`. Import only `FiniteDuration` and `TimeUnit`.
- A case class field named like a method (`source`) clashes with a `def source`; rename the field.
- Wildcard types in `bank.ports(_.ports(...))` need an explicit cast to `[Any]`.
- A package named `reactors.zio` hides the root `zio` package: in files of `reactors.zio` and in
  files that `import reactors.*`, `import zio.blocks.async.*` fails with "value blocks is not a
  member of reactors.zio". Write `import _root_.zio.blocks...`.
- A keyword is not a valid package segment: `package examples.imports.import` fails with
  "an identifier expected, but 'import' found". Quote it: ``package examples.imports.`import` ``
  (and in imports); the JVM name stays `examples.imports.import`, so reflection needs no quotes.
- Generated code cannot use a wildcard import that may be unused (`import p.*` of a preamble
  package): under `-Wunused:all -Werror` it fails the build. Import only the names the file uses.
- In a Cucumber step trait, a `private def program` clashes with a `var program` of the shared
  `World` trait ("private method cannot override variable"): pick a distinct name.

## Traits and initialization

- Class constructor `val` parameters are assigned **before** the superclass and trait
  constructors run. So a trait can read an abstract `val p: Int` in its body, if a class parameter
  implements it. Checked with Scala 3.10.1 (scala-cli): `class A(val x: Int) extends R, B, C` with
  `B, C extends D` prints `D x=5, B, C, A`. The LF generator relies on this
  ([LF Tools](../project/lf-tools.md)).
- A class parameter named like an inherited `def` (`Reactor.name`) needs `override` and then
  clashes with a trait's abstract `val`; the generator rejects such LF parameter names.
- A context bound on a trait that its body does not use gives "unused implicit parameter"
  under `-Wunused:all`. An `@nowarn` on a trait that does use it gives "@nowarn annotation does
  not suppress any warnings". Fix: `-Wconf:msg=unused implicit parameter:s` in the module that
  compiles generated code.
- A lambda parameter that shadows a class member (`bank_index => B(x = bank_index)`) silently
  changes meaning; use `this.x` for the member.

## cats-effect

- **Eager construction:** code that builds an `IO` from mutable state must be inside
  `IO.defer` (or `IO { ... }`). Symptom: reactions ran before the events of the tag were
  applied, and `trace.result()` was read before the run. Fix: `IO.defer(runLevels(...))`,
  `... *> IO(RunResult(trace.result()))`.
- Parallel work with a bound: `IO.parTraverseN(n)(xs)(f)`.
- Waiting for "time or a signal": `IO.race(IO.sleep(d), deferred.get)`, with a fresh
  `Deferred` per wait.
- Calls from foreign threads into a running program: `Dispatcher` (or a thread-safe queue
  drained by the scheduler, as `PhysicalHandle.schedule` does).
- Tests with virtual time: [TestControl](cats-effect-testcontrol.md).
- **`IO.sleep` timers belong to compute workers:** the work-stealing pool keeps each sleep on a
  worker's timer heap, also when called from a thread outside the pool. A blocking call on that
  worker (`Thread.sleep` in a reaction body) delays the wake-up. Found as a flaky watchdog test
  (about 1 in 10 runs); `evalOn` to a separate thread did not help. Fix: a dedicated
  `ScheduledExecutorService` (`Engine.watchdogTimer` in
  `modules/core/src/reactors/Engine.scala`). Cost: that timer follows the real clock under `TestControl`.
  Since 2026-12-29 only real-time watchdogs (and the federate horizon republish) use it; maxwait
  wakes go through `Platform.wakeAfter`, which the Typelevel runtime implements with `IO.sleep`
  (so `TestControl` sees them) and the test `VirtualClock` with a timed queue. This is safe now:
  bodies are pure and real-time enclave loops run on their own threads (`Runtime.onOwnThreads`),
  so no body blocks the compute worker that holds the sleep.
- **A blocking body also strands queued fibers:** a fiber woken from another thread can land in
  the local queue of a compute worker that then runs `Thread.sleep` in a reaction body; it runs
  only after the body (a federate missed a stop grant for 500 ms, Typelevel only, 1 in 13 runs
  under load). Cause: `WorkerThread.schedule` wakes a parked worker only if `notifyShouldWakeup`
  (not enough searching workers); busy workers steal only when their own queue is empty. First
  fix `IO.blocking` per body (`818d291`, the worker hands its queue to a replacement thread) cost
  +21–53 % per trivial reaction. Fix since 2026-12-06: each enclave runs on its own thread in
  real time (`Runtime.onOwnThreads`; parallel reactions on `LevelPool` helper threads, also own),
  so bodies never block a compute worker; 0 of 40
  runs fail under 64 busy loops, 5 of 40 without it. See
  [Runtime Implementation](../project/runtime-implementation.md) Benchmarks. Debug tip: log to an in-memory queue and
  dump it in a shutdown hook; stderr logging changed the timing and hid the race (0 of 37 runs).
- **A fiber or task per reaction costs more than a trivial body** (2026-12-06). `IO.parTraverseN`
  on an own `ThreadPoolExecutor` parked pool threads ~4 times per level of 10 (JFR
  `jdk.ThreadPark` with threshold 0: 453 584 parks in 4 s for `fanW4`, 1 372 for `fan`; nearly all
  in `ThreadPoolExecutor.getTask` → `LinkedBlockingQueue.poll`, 93 k on the queue's lock).
  zio-blocks `Async.start(body)` is `new Thread` per call (JFR `jdk.ThreadStart`: 120 010 for
  `fanW4` vs 60 for `fan`). Fix: `LevelPool` (caller runs, shared index, wake helpers only for
  enough work). See [Runtime Implementation](../project/runtime-implementation.md) Parallel levels.
- **Do not shut down a pool that a fiber ran on with `evalOn`.** First version of
  `Runtime.onOwnThreads`: `Resource.make(newFixedThreadPool)(_.shutdown()).use(io.evalOn(_))`.
  019 "connect across enclaves fails" hung every time (the whole Typelevel suite hung for 30 min):
  a rejected mutation fails one enclave, `parTraverse` cancels the other; most likely a fiber resumed on
  a pool that was shut down, the `RejectedExecutionException` lost it, and `unsafeRunSync` waited
  forever (not seen directly: the jstack showed no pool threads and the main thread in
  `unsafeRunSync`; the fix below cured it). Fix: no
  `shutdown`; a `ThreadPoolExecutor` with `allowCoreThreadTimeOut(true)` (threads end after 1 s
  idle).
- `Dispatcher.parallel(await = false)` drops tasks still queued at release and reports
  `IllegalStateException: supervisor already shutdown`. For a wake-up from any thread, keep the
  callback of an `IO.async` and call it directly; no dispatcher needed.
- Mill: `./mill core.testOnly X` does not exist; use `./mill core.test.testOnly X`.
- Race hunting: run the program 300 times with `parTraverseN(8)` (import
  `cats.effect.syntax.all.*`) and print the first trace that differs.

## Workflow

- In package `reactors`, a `Runtime` object that moved to another package resolves to
  `java.lang.Runtime` (auto-imported); import `reactors.typelevel.Runtime` explicitly.
- Shell: an unquoted heredoc (`<<EOF`) runs backtick text as a command. A Scala comment with
  `` `import x.given` `` started ImageMagick `import`, which waits for a mouse click: the tool call
  hung. Use `<<'EOF'` or the file-edit tool.
- Killing test JVMs: `pkill -f MillTestRunnerMain` also matches (and kills) the shell that runs
  it; kill the PIDs from `jps -l` instead. A hung test: `jstack <pid>` shows the waiting thread.
- After `scalafmt` changes a file, text-based patches made from the old text do not apply.
  Re-read the file first; make patch scripts assert that each replacement matched.

- `Console.out` (used by `println`) is bound to `System.out` when `Console` is first used. A
  test that calls `System.setOut` before that sees `println` output go to the redirect forever,
  and a later report vanishes. Call `Console.flush()` before the first redirect
  (`FeatureRunner`); capture output with `Console.withOut` instead.

## Warnings (Scala 3.10.1, `-Wunused:all -Werror`)

- An `@nowarn("msg=...")` that suppresses nothing is itself an error ("@nowarn annotation does
  not suppress any warnings"). So generated code cannot add `@nowarn` for a warning that may or
  may not happen (an LF program's context bound, used in one reactor and unused in another);
  `examples-*` keep a module-level `-Wconf` instead (`build.mill`, `ExamplesModule`).
- `catch { case t: Throwable => }` warns "Catching Throwable" on 3.10.1 (not on the nightly);
  `case t =>` does not, and catches the same. Inside an `inline def` the warning lands in the caller's code (see
  [ZIO Blocks](zio-blocks.md)).

## Scala nightly (3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY)

From the [port of the project](../../raw/scala/2026-12-19-nightly-port-of-core.md) (P7–P9):

- A curried context-function literal whose inner closure uses the outer parameter
  (`r2(body: Ctx ?-> CanThrow[X] ?-> Unit)`, `r2 { use }`) fails: "Found: ... ?->{contextual$1}
  Unit, Required: ... ?-> Unit". 3.10.1 accepted it (P7; probably unsound there, fixed by
  scala/scala3#27775, see [Compiler Issues](capture-checking-compiler-issues.md)). Use one context function
  of two parameters, `(Ctx, CanThrow[X]) ?-> Unit`; user blocks do not change.
- A closure for a context parameter whose type is a match type over a class type parameter
  (`class B[E, K]: def a(body: CtxOf[K, E] ?-> Unit)`, `B[Nothing, L]().a { () }`) fails on
  3.10.1 and the nightly: the closure gets the reduced parameter type with a fresh capability.
  On 3.10.1 an `inline` method hid it. Fix: intersect with the bound, `CtxOf[K, E] & Ctx[E]` (P8).
  (Old DSL, deleted 2026-12-19: the capability DSL uses marker type arguments, no match type.)
- Arguments of `inline` methods are now capture- and separation-checked against the signature,
  before inlining. The `inline def` workarounds of 3.10.1 (E79 `locked`, probe A3) are gone.
- `erased` parameters need a pure argument: `body(using c, summon[CanThrow[X]])` fails ("implicit
  argument to an erased parameter fails to be a pure expression"); pass the stable given
  (`canThrowAny`).
- Compiler API: `StoreReporter.removeBufferedMessages` takes no context any more.
- `case e: Throwable =>` no longer warns, so `@nowarn("msg=Catching Throwable")` there is an error.

## JVM warm-up

- On a cold JVM, the first real-time tag of a run starts late: about 31 ms measured, against
  3 ms on a warm JVM (`literature-zio` `CalSuite`, 2026-12-19). The lag does not depend on the
  work of the reactions: it is class loading and JIT. With 12 test JVMs starting at once on 16
  cores, tag (0, 0) was more than 100 ms late.
- So a deadline of 30 ms at tag 0 fails on the first run only. Fix: one warm-up run of the same
  program in `beforeAll`, plus times scaled up from the source (×4 or ×10) so the margin is at
  least 100 ms. Federations: `Run.federation` uses `startDelay = 1.sec`, as reactor-c's
  `DELAY_START`.
- Warm up each program, not one program per suite. The warm-up is per code path: after a
  `DeadlineTest` run, the first `PeriodicDeadline` run (3 workers, `LevelPool`) still began tag
  (0, 0) 74 ms late on an idle machine and 247 ms late with 16 busy loops on 16 cores
  (`literature-zio` `DeadlinesSuite`, 2026-12-29). Measure the lag with a reaction that writes
  `v.physicalTime - v.tag.time`.
- Do not drop the cold first run in loops that look for races: it is often the only run that
  shows them ([Deflake Real-Time Scenarios](../skills/deflake-real-time-scenarios.md)).

## Functional DSL (2026-12-29)

- The expected type does not reach a call that a method chain follows: in
  `override def reactions = Vector(Reaction(...){ (s, v) => s.n }.named("x"))` the body's `s` is
  `Any`. Write `Reaction[S](...)` / `Reaction.mutation[S](...)` explicitly
  ([Migration Guide](../project/functional-dsl-migration.md)). Since 2026-12-30 this arguments
  form is removed; the typed builder `Reaction[S].on(...)...` always names `S` and puts the body
  last ([Functional Capability Layer](../project/functional-capability-layer.md)).
- `-Wsafe-init` rejects passing `this` (or a method of `this`) to another object in a constructor:
  a `MultiPort` whose channels point back to it needs `lazy val channels`; a constructor that
  registers `receive` with a transport needs `(receive(_, _): @unchecked)`.
- `type S <: Rec { val n: Int; def withN(v: Int): S }` (self reference in the bound of an abstract
  type member) compiles under `-Werror`; an alias `type Shape[S] = Rec {...}` helps reuse.
- Cucumber glue classes fail `-Wsafe-init` ("Could not verify that the method argument is
  transitively initialized"): `When(...) { ... }` in the constructor passes a closure over a
  partly built `this`. Silence exactly that message per test module (`-Wconf:msg=...:s`); every
  module with a glue class needs it (`features-*` and `crosscheck`).
- A hung federation run that a timeout cancels prints "RTI: federate i reports an error and has
  exited" for each federate: `Runtime.runFederate` sends `Failed` in its `Resource` release on
  cancel. Do not read it as the cause; check whether the federates ended at all (decentralized
  zero-delay loop in fast mode: [Federation Implementation](../project/federation-implementation.md)).
- A `BodyTime.Virtual` cost keyed by a wrong fqn is a silent zero: the scenario may still pass.
  Log the hits once (`COSTHIT fqn tag`) when you add a cost, and remove the log. Federate reactions
  have the same fqn as in the twin (`main.sender.send`); a watchdog's fqn is `owner.name`
  (`main.w.wd`). A mutation check (set the cost to 0) shows which scenarios depend on it: of the
  four federation ports, only one scenario failed without its cost (2026-12-29).
- New `@obligation:rule-failure.R.n` tags fail `ObligationTagLintSuite` unless the scenario title
  head names rule `R` ("rule A, B — ..."): see [Allium Features](../project/allium-features.md).

## See Also

- [Capture-Checking Compiler Issues and Upstream Status](capture-checking-compiler-issues.md)
- [Scala 3 Features for a Reactor DSL](scala3-features-for-reactor-dsl.md)
- [cats-parse Gotchas](cats-parse-gotchas.md)
- [Scala Project Setup](project-setup.md)
- [Separation Checking in the Engine](engine-separation-checking.md): the nightly's `Mutable` rules
- [ZIO Blocks](zio-blocks.md)
- [Deterministic Supervision](../project/deterministic-supervision.md)
- [Deflake Real-Time Scenarios](../skills/deflake-real-time-scenarios.md): physical races in tests, cold-JVM first runs
- [Literature Examples](../project/literature-examples.md): where the warm-up numbers come from
