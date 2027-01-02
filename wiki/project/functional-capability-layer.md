# Functional DSL with a Capability Layer: Design

> Sources: Project owner, 2026-12-29 (request "merge main to PR #8; the functional DSL is how we do things from now on; also exploit the experimental Scala features"; interview answers E1–E8); prototypes on Scala `3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY`, 2026-12-29 (scratchpad, summarized below)
> Raw: none (owner interview and own prototypes)

## Overview

Decision record: ADR [0005 Check reactions with capture checking](../../docs/adr/0005-check-reactions-with-capture-checking.md), ADR [0006 Run separate footprints in parallel](../../docs/adr/0006-run-separate-footprints-in-parallel.md).

Status: **design accepted 2026-12-29, implementation in progress** on PR
https://github.com/sideeffffect/scala-reactors/pull/8.

PR #10 made the DSL functional ([Functional DSL and Model](functional-dsl-proposal.md)): a
reactor is an immutable definition, a body is a pure function `(S, View) => (S, Effects)`, and
only the scheduler kernel is mutable. Its decision D5 left typed effects for "a typed layer
later". This design is that layer. It uses capture checking, separation checking, safe mode and
`saferExceptions` of the pinned Scala nightly. It replaces the imperative capability DSL
`reactors.cap` of PR #8 ([Capability DSL](../scala/capability-dsl.md), now historical), which
broke the rule "functional core, no magic".

The rule from the earlier interview still holds: what the compiler checks is not checked again
at run time.

## Owner decisions (2026-12-29)

| # | Question | Decision |
|---|----------|----------|
| E1 | `reactors.cap` vs the functional DSL | Drop `reactors.cap`. The functional DSL of PR #10 is the only DSL; capture checking is added as its typed layer. Keep the nightly pin, the [compiler-issues register](../scala/capture-checking-compiler-issues.md) and the research. |
| E2 | How the compiler checks what a body may use | Capture sets. Ports, actions, timers, watchdogs and mode transitions are `SharedCapability`; a reaction's declared triggers, sources and effects are the capture set of its pure body; `Effects^{effects}` is its result. The run-time "declared effects only" check goes where the compiler covers it. |
| E3 | Safe mode | All reactor code: generated LF code, `library`, literature, features and test reactors. Program entry points and drivers stay outside. |
| E4 | Parallelism inside one reactor | Yes, by state-field footprints. A reaction may declare the part of `S` it uses; its body sees only that type. The engine runs reactions with disjoint footprints at the same level in parallel and merges their field writes. A deviation from LF, documented. |
| E5 | Kernel (main's D9) | Checked by the compiler: kernel classes extend `caps.Mutable`, mutating methods are `update def`, separation checking on. A public type that leaks kernel state shows `^` and fails. |
| E6 | Faults | `saferExceptions`: a body declares the checked exceptions it may throw; an undeclared one does not compile; supervisor strategies can match on the declared types. |
| E7 | One reactor object at two places | `consume` in `Child`, `Bank` and `Federate`, and the elaboration check stays while scala/scala3#26584 makes `consume` incomplete. |
| E8 | Compiler | The pinned nightly stays (earlier decision). |

## API

```scala
import language.experimental.safe          // reactor code (E3); generated code too

object X:
  type Count[S] = Rec { val count: Int; def withCount(c: Int): S }

final class X extends Reactor:
  type S <: X.Count[S]
  def initial: S = Rec.of[S](count = 1)
  val dbl: Input[Unit] = Input[Unit]       // public element fields need an explicit type (G3)
  val inc: Input[Int] = Input[Int]
  val log: Output[Int] = Output[Int]

  override def inputs = Vector(dbl, inc)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(dbl) { (s, v) => (s.withCount(s.count * 2), Effects.none) },
    Reaction[S].on(inc).effects(log).state[X.Count] { (s, v) =>
      val c = s.count + v.get(inc)
      (s.withCount(c), log := c)
    }
  )
```

- `Reaction[S]` starts an immutable builder. `.on(t…)`, `.uses(s…)`, `.effects(e…)` (1 to 4
  arguments each, chainable) return a new builder whose capture-set type parameter grows by
  exactly the arguments: `Builder[S, {C, t1}, E]`. The body is
  `(F, View) ->{C} (F, Effects^{E})` (`F` is `S`, or `Focused[F]` after `.state`). The builder
  registers nothing (main's rule).
- `.state[F]` (optional): the footprint. `S <: F` is checked; the body reads only the fields of
  `F` (`val x`) and writes only those with an updater (`def withX`), also in a chain. Without
  `.state`, the footprint is all of `S`.
- `port := v`, `action.scheduled(v)`, `mode.reset`, … have type `Effects^{port}` and so on;
  `++` unions the capture sets.
- A helper that a body calls must be in the companion object or a pure function value. A method
  of the reactor captures `this` and does not compile (G2). Plain fields (`step: Int`) stay
  readable.
- `Reactor` extends `SharedCapability` (a class with capability fields must, G1).
- `.throws[E]` (E6): the body gets `CanThrow[E]`; a throw is a fault for the supervisor.
- Mutation bodies, deadline and tardy handlers and watchdog handlers have the same capture-set
  typing.

## Prototype results (nightly 20261218)

All on the pinned nightly, scratchpad probes, 2026-12-29:

- An undeclared port in a body: `Reference Bad.this.other is not included in the allowed capture
  set {Bad.this.inc, Bad.this.log}`.
- A captured `var` of the reactor and a call of a reactor method: rejected (the closure captures
  `this`).
- Safe mode: `println` ("tagged @rejectSafe") and `asInstanceOf` rejected.
- `Reaction[S].on(…).effects(…)`: exact capture sets, because each step's result type names the
  arguments as paths.
- Main's whole `core` compiles on the nightly; with capture checking on, 31 errors (the port).

## Gaps found (also in the compiler-issues register)

- **G1** A class with fields of capability type must extend `Capability`. So `Reactor` is a
  `SharedCapability`. Intended.
- **G2** A body that calls a method of its reactor captures `this`. Helpers go to the companion.
  Intended; matches the earlier "companion helpers" decision.
- **G3** A public field whose inferred type captures a fresh root capability needs an explicit
  type ("does not conform to the type that is externally visible in other compilation units").
  Every public element field gets a type: `val inc: Input[Int] = Input[Int]`. A factory typed
  `Port[T]^{}` hides the capability and loses the check, so it is no workaround. Intended
  (separate compilation).
- **G4** Reach capabilities (`{on*}`) are removed ("Reach capability is no longer supported").
  So a `Vector` of ports cannot name the capture set of its elements.
- **G5** Capture-set type parameters are inferred from all constraints, also from the body: with
  `on: Vector[Ref^{On}]` the body's extra reference widens `On`, and an undeclared port is
  accepted silently. Hence the builder with path-dependent result types.
- **G6** The footprint type cannot come from the lambda parameter: `apply[F >: S](body: (F, View)
  => …)` fixes `F = S` before it types the lambda, and `(s: A[S], v) => …` still conforms. Hence
  `.state[F]`.

## Plan

1. Merge `main` into PR #8: main's functional code and features; `reactors.cap` and its features
   (034, 035) and rules go; nightly pin and wiki research stay. Green.
2. Core: capability elements, builder, typed `Effects`, `.state[F]`, `.throws[E]`, `consume` in
   `Child`; capture checking in `core`; `Compile` test helper back.
3. Kernel: `caps.Mutable`, `update def`, separation checking (E5).
4. Engine: footprint-parallel levels and the field merge (port of PR #8's level-parallel
   assembly to main's engine); run-time effect checks removed where static.
5. Generator: emits the builder, explicit field types, companion helpers, safe-mode import, and
   infers `.state[F]` from LF bodies.
6. Migration of all hand-written reactors (mechanical: field types, builder, helpers).
7. Features 1:1:1: safe DSL and typed effects, footprint parallelism, typed faults, kernel
   rules; compile-fail scenarios.
8. JMH: before/after against main; QuadBench back. Done 2026-12-30: [Capability Layer Benchmarks](../scheduling/capability-layer-benchmarks.md) (Typelevel unchanged, zio trivial +5 to +11 %, half from the nightly).
9. Wiki, PR body.

## Implementation status

Step 2 (core), 2026-12-30:

- **Capture checking per file, not per module** (2b, below). First it was on for all of `core`
  (`build.mill`: `-language:experimental.captureChecking`). It does **not** need `-experimental` on this nightly, and so does not spread to
  the users of `core`; `@caps.assumeSafe` also compiles without it (probe 2026-12-30). The 31
  errors were all "an impure function value stored in a field": fixed with pure arrows in the
  signatures (`Body.Pure`/`Mutate`, `Mode.onReset`, `Reactor.onReset`, `Source.start`,
  `Codec.instance`/`via`, `Transport` latency and `join`, `FederateLink.onStart`, `Rti` finish
  callback, the scheduler's deferred thunks, `LevelPool.run`, `DynamicBank` factory). Non-cc
  callers see no change (`->` and `=>` are the same type without capture checking).
- Under capture checking the warning "Catching Throwable" is not reported, so the `@nowarn` in
  `LevelPool.Job.work` became an unused-`@nowarn` error; removed.

Step 2b (elements as capabilities and the builder), 2026-12-30:

- **Per-file capture checking.** Each DSL file of `core` starts with
  `import language.experimental.captureChecking`; the kernel (`Assembly`, `Engine`, `Instance`,
  `MutationKernel`, `DynamicBank`) does not (`DynamicBank` later moved to the capture-checked
  module `library`, step 3a). Capability elements in kernel collections give about
  190 errors (register S2-2); the kernel gets capture checking with E5 (step 3). The flag in
  `build.mill` is gone.
- **Elements are capabilities (E2, G1).** `TriggerRef`, `SourceRef`, `EffectRef`, `Reactor`,
  `Mode`, `Supervisor` extend `caps.SharedCapability`. Description classes (`Reaction`, `Child`,
  `Connection`, `Effect`, `Mutation.Change`, ...) store **pure views** `X^{}`, made by
  `Untracked` (`Model.scala`, a commented `unsafeAssumePure`). `port := v: Effects^{port}`,
  `action.scheduled(v): Effects^{action}`, `watchdog.started/stopped: Effects^{watchdog}`,
  `Effects.mode(t): Effects^{t}`, `a ++ b: Effects^{a, b}`, `Effects.all[C^]`/`when[C^]`.
- **Builder** (`Builder.scala`, `Throwing.scala`): `Reaction[S].on(..).uses(..).effects(..)`
  (1–4 arguments each, the capture-set parameter grows exactly), `.named`, `.inMode`,
  `.state[F]` (needs `S <:< F`; macro `Footprint.of[F]`: `val x` read, `def withX` write; stored
  in `Reaction.footprint`), `.deadline(d)(h)`, `.deadlineHint`, `.deadlineFault`, `.tardy(h)`,
  `.apply(body)`, `.mutation(body)`, `.throws[E]` (last; gives a `ThrowingBuilder`). Watchdog
  handler: `wd.handler[S].uses(..).effects(..) { (s, v) => ... }`.
- **Old API removed (2026-12-30, branch `pr8-cleanup`).** `Reaction(on = Vector(...))(body)`,
  `Reaction.mutation`, `Reaction.declared` and `Watchdog.onExpiry` are gone from `Model.scala`;
  the last two `onExpiry` users (feature steps) moved to `.handler[S]`. Also removed: the
  unchecked handlers added after the body, `Reaction#deadline(d)(h)` and `Reaction#tardy(h)`;
  their four uses (`DeadlineReactors`, feature 009) moved to the builder's `.deadline(d)(h)`. `Reaction.of` stays, `private[reactors]`, only for reactions built from
  data (the LF `Elaborator`); it is unchecked. Mapping: [Migration Guide](functional-dsl-migration.md).

Deviations from the design, with reasons:

- **Deadline and tardy handlers see the whole state `S`**, not the footprint `F`: they run outside
  the parallel reaction step.
- **`.throws[E]` is `@experimental` and comes last.** `CanThrow` is experimental, and the
  `saferExceptions` import makes its whole file experimental (S2-8); a separate class keeps the
  rest of the builder non-experimental.
- **Mutation effects (`Mutation.effects(e)`) are checked at run time only**: the mutation result
  type is `Mutation[Any]`, without a capture set.
- **Child ports through a field.** A typed body names a child's port as `sub.out` for
  `val sub: Sub = Sub()` and `Child.named("c", sub)`; `c(_.out)` and `c.reactor.out` are not paths
  (S2-6). `Reactor.children` is `Vector[Child[?]]` (S2-5); `Bank(n)(make)` takes
  `Int => R^{caps.fresh}` (S2-1).
- **`DynamicBank` stays on the old API**: the builder used from the same compilation run as
  `Builder.scala` fails (P3-F13). Step 3a: moved to the module `library` on the builder (below).
- **E7 (`consume` children) skipped**: `consume` needs separation checking (step 3), and the
  children are pure views already; the elaboration check stays. Step 3a result below: not
  possible statically (S3-2).

Step 2c (core test reactors), 2026-12-30:

- **Migrated to the builder, capture-checked and in safe mode**: `Fixtures.scala`,
  `FedReactors.scala`, `SupervisionReactors.scala`, `InterplayReactors.scala`,
  `MutationPrograms.scala` (`modules/core/test/src/reactors/`). Mutation bodies are checked too:
  a mutation that connects a child port must declare it.
- **Stayed on the old API until step 6** (all migrated since, see step 6 below), each with a
  header comment:
  `FedPrograms` (federations: `Federate.out(_.port)` selectors, S2-6), `SupervisionPrograms` and
  `InterplayPrograms` (`deterministic` tables of factories, S2-9; `DynamicBank`; mutations that use
  a supervisor or a child port), `MutationDynamicPrograms` (`Rewire`, `Sieve`, `BankTop`, and
  `Undeclared`, whose run-time check capture checking now rejects at compile time),
  `RandomNetworks` (generated reactions). The old objects `export` the migrated reactors, so other
  modules see the same names. The builder cannot be used from such files (S2-10).
- **Body text**: `apply`/`mutation`/handler parameters of the builder are `inline`, else
  `SourceText.of(body)` sees the proxy `body$proxy2` (feature 002 caught it).
- Small API additions for capture-checked code: `Directive.switch(t)` (takes a tracked
  transition), `Supervisor(strategy, children: Child[?]*)`, companions with `@caps.assumeSafe`
  for the annotated enums (an annotation on an `enum` does not cover its cases).

Step 2d (tests of the builder), 2026-12-30:

- `modules/core/test/src/reactors/BuilderSuite.scala` (13 tests) with `BuilderPrograms.scala`
  (capture-checked, safe mode, every builder option). Positive: label, mode, footprint
  (`Footprint(Set("hits"), Set("hits"))` for `.state[HitsOnly]`), deadline handler, hint and
  fault, tardy handler, `uses`, watchdog handler, body text, elaboration. The migrated test reactors
  run on both runtimes in the feature suites.
- Compile-fail snippets (moved to the scenarios of features 013, 034 and 035 in step 7; `Compile.scala`: the Scala 3 compiler on the test classpath,
  `COMPILE_CLASSPATH` in `build.mill`), each with its expected message: undeclared port
  (`Effects^{X.this.out}`), undeclared effect through `++`, captured `var` (`->{n}`), reactor
  method call (`->{..., X.this}`), `println` and `asInstanceOf` in safe mode, `.state[F]` with
  `F` not a supertype of `S` ("Cannot prove"), undeclared checked exception ("The capability to
  throw exception Other is missing").
- **`saferExceptions` tracks checked exceptions only**: a `RuntimeException` (e.g.
  `IllegalArgumentException`) needs no `CanThrow`, so `.throws[E]` checks only `Exception`s that
  are not `RuntimeException`s.
- **Body shape of `.throws`**: `(F, View) ->{C} (CanThrow[X] ?->{C} (S, Effects^{E}))`. With the
  `CanThrow` outside (`CanThrow[X] ?=> (F, View) ->{C} ...`) the inner lambda captures the
  `CanThrow` parameter and fails "Reference `x$1` is not included in the allowed capture set".
- Watchdog handlers may only have actions as effects; the builder accepts any `EffectRef`, the
  elaboration rejects others ("effect out is not an action").

Step 3a (kernel capture-checked), 2026-12-30:

- `Assembly.scala`, `Engine.scala`, `Instance.scala`, `MutationKernel.scala` are capture-checked.
  S2-2 is solved by **pure views in the kernel**: every element type in a kernel collection or
  field is `X^{}` (`Map[Port[?]^{}, Int]`, `Vector[Mode[?]^{}]`, `Instance.definition:
  Reactor^{}`). `Members.of` and `Elaborate` convert the user's elements once (`Untracked`).
  Public lookups (`Assembly.portId`, `findOwner`, `Program.schedule`, `enqueuePhysical`, ...)
  take any view (`X^`) and convert inside: they use identity only.
- A type pattern on a pure view (`case t: Timer => t`) gives `Timer^{any}`, also inside
  `Untracked(...)`; `Untracked.all(xs.collect { ... })` works. `c.members` of a `Child[?]` keeps
  its root (S2-4): use `Child.membersOf(c)`.
- Closures stored by the kernel became data, as in the earlier engine port: `Engine.After`
  (a reaction's side effects outside the tag), `Engine.HandlerOp` (a watchdog handler's effects).
  Wake callbacks are `Engine.Wake = () ->{caps.any.only[caps.SharedCapability]} Unit`.
  `unsafeAssumePure` at the Java boundaries (timer `Runnable`s, the `PhysicalHandle` given to a
  source), each with a comment.
- `DynamicBank.scala` stays unchecked: retried, P3-F13 still blocks the builder in the
  compilation run of `Builder.scala`. It holds no kernel state. Later on 2026-12-30: moved to the module `library` on
  the builder ("Step 3a, `DynamicBank`" below).

Step 3a, separation checking (E5), 2026-12-30:

- Every capture-checked file of `core` is also separation-checked. Mixing the modes in one
  compilation run fails by file order (S3-1 in the
  [register](../scala/capture-checking-compiler-issues.md)).
- `Engine.Program`, `Coordinator`, `Scheduler` (and its `Priority`), `LevelPool` and
  `StructureLog` extend `caps.Mutable`; the methods that change them are `update def`
  (63 in `Engine.scala`, found by the compiler: all `update` modifiers were removed and re-added
  only where it asked). Array fields are typed `Array[T]^`.
- The patterns of the old engine port (74d3e2c) carried over: the scheduler keeps the shared
  coordinator untracked (`@caps.unsafe.untrackedCaptures coord: Coordinator^`; its methods are
  synchronized); the coordinator keeps pure views of the schedulers and calls only their
  thread-safe methods (`wakeUnsafe`, `inboxFloor`, `settle`); `locked` is `inline` with
  `body: BitSet ->{this} A` (a plain call is a separation failure); `sortBy(order)` over an
  object that reads mutable state becomes `map(order).sorted`.
- Hatches, each with a comment: `Buffer` fields (written by a plain `Ctx` on one thread), a
  body's `Ctx` and a handler's view (`unsafeAssumePure` for the call), the `Wake` callback
  (stored pure: it uses only shared capabilities), `Assembly.log` (shared under its lock),
  `Rti` and `FederateLink` fields (lock-guarded objects that a transport calls through a stored
  callback), `Frame.Msg.payload` (a frame owns its bytes). `FederateLink.attach` takes a pure
  delivery function instead of the coordinator.

Step 3a, `DynamicBank` (P3-F13), 2026-12-30: on the typed builder, capture-checked,
separation-checked and safe, in the new module `library` (after `core`; `core.test` and
`examples-common.test` depend on it). In `core` it compiles incrementally but fails from a clean
build (P3-F13: "References {C, E} are not all included in the allowed capture set {}"); an
explicit builder type does not help. `make` is now `I -> Responder[O]^{caps.fresh}` (pure, fresh results, as `Bank.apply`); `Responder.response` is a `val` (a `def` result is `fresh` and does not match the implementers' `val`). `core` has no
old-API reactor left.

Step 3a, E7 (`consume` children), 2026-12-30: **not possible statically, run-time check kept.**
Probes (S3-2 in the [register](../scala/capture-checking-compiler-issues.md)): `consume r: R^`
does not track a `Reactor` (a `SharedCapability`): two `Child(w)` compile. A reactor cannot be
exclusive (classifier rule; F3 for consuming fields), and `consume` would also forbid the step 6
pattern `xR.p` after `Child(xR)`. So `Child`, `Bank` and `Federate` take no `consume`;
`Instance.tree` keeps "reactor ... is used at more than one place" (comment cites #26665, #26584,
#27533). `modules/core/test/src/reactors/ChildConsumeSuite.scala` pins the compiler behaviour
(consume no-op on reactors; control: consume rejects an exclusive value with the same options).
The run-time error moved to feature 034, rule `ReactorAtOnePlace`.

Step 6 (hand-written reactors), 2026-12-30 (branch `pr8-handwritten`, agent H):

- **Every hand-written reactor is on the builder, capture-checked and in safe mode**: features
  steps (`*Reactors.scala` next to each `*Steps.scala`; bank parents included), core tests
  (`FedReactors`, `InterplayReactors`, `MutationPrograms`, `RandomReactors`, `ModeReactors`),
  `DeterminismNetworks`, literature-zio (15 examples), `bench` (`BenchReactors.scala`),
  examples-common test `ResilientDsl`. Only `DynamicBank` (core library, P3-F13) stays on the old
  API (later on 2026-12-30: on the builder in the module `library`, step 3a). Files without capture checking now hold only data: factory tables (`deterministic`,
  `programs`; S2-9), step definitions, drivers.
- **Drivers apart (E3)**: literature `X.scala` holds the reactors; `XMain.scala` (no safe mode)
  holds the `@main`, the costs (`*Costs`, `BodyTime.Virtual`) and threads (`keyboard`,
  `pedalPresses`), which a reactor takes as a `Source[T]` parameter.
- **Compile-fail scenarios** for run-time checks that became static: 002 (undeclared read and
  write), 010 (undeclared mode transition), 012 (`ConnectionAdded.1`), 014 (undeclared watchdog
  start and stop), 011 (`ReactionWritesBankInputs.2`, write through a named member; S6-2).
- **Footprints** where reactions use disjoint fields: `StateReset` (010), `RandomSource`
  (reflex), `HeartbeatBully.Node`. A body that returns `s` unchanged cannot take a footprint (it
  must return `S`).
- **Small core additions**: `Elements.map/tabulate` (pure views of made elements, S2-9),
  `Federate.port(p)`, `Bank.views` (S6-1), `ReactionBuilder.supervises(sup)` (a mutation body
  that calls `Mutation.supervise`; no dependency).
- **Patterns**: a child is two fields (`val xR: X = X(); val x: Child.One[X] = Child(xR)`) and
  bodies use `xR.p`; a bank port that a body writes is a field (`BankPorts`) declared and written
  through `channels`; helpers go to the companion (S6-7); explicit type arguments for folds and
  `collect` (S6-3, S6-6). Compiler issues S6-1–S6-7 are in the
  [register](../scala/capture-checking-compiler-issues.md).

Step 5 (LF tools), 2026-12-30 (branch `pr8-generator`, agent G):

- **Generated Scala is capture-checked and in safe mode** (feature 023
  `GeneratedCodeIsCaptureChecked`; [LF Tools](lf-tools.md)). The main object moves to its own file
  `X.main.scala` without safe mode (E3): `LfMain` and `println` are not safe code. All 133
  generated example files compile under `-Werror` and the tpolecat flags.
- **Reactions use the builder** with the LF text passed as a string: `withCode(code)(body)`,
  `mutationWithCode`, `deadlineWithCode`, `tardyWithCode`, watchdog `withCode`, and `declared` (no
  body). The inline `apply` would record the generated text, not the LF text.
- **Footprint inference (E4)** in the generator: `.state[Rec { val x: T; def withX(v: T): S }]`
  when every use of `s` is a field read or update (feature 023 `FootprintIsInferred`,
  `NoFootprintWhenUnknown`). 118 reactions in 78 example files.
- **An undeclared write does not compile** (feature 023 `UndeclaredEffectDoesNotCompile`; the
  scenario compiles generated code with `reactors.Compile`, `COMPILE_CLASSPATH` in
  `FeaturesModule.test`).

Core additions for step 5 (outside the generator, needed by it):

- `Bank.ports` and `Federate.out/in` became extensions with a dependent selector (register S5-1).
- `Connection.of[C^](left*)(right*)` for multi connections; `LfExtra.source/method/state`
  factories that take tracked values.
- `ReactionBuilder.connects(p..)` returns `Connecting`, which only allows `mutation`: the ports
  join the capture set, not the dependencies (012: a mutation may rewire static children).
- `Mutation.create` returns a pure handle `Mutation[R^{}]` (register S5-5).
- `@caps.assumeSafe` on `Federation` (register S5-4).

Deviations and limits:

- LF methods are companion functions of their arguments; they cannot see the state or elements
  (A1/A6: a call of an own method is charged `this`).
- A single child is two fields (`c`, `c_child`), so `c.p` is a tracked path (S5-2, S5-3). Bank
  member ports `b(i).p` stay untracked (run-time check); hand-written code declares a `BankPorts`
  field and writes its `channels` (step 6).
- The footprint covers the main body only; deadline and tardy handlers see all of `S`, as in the
  builder.

Step 3a, footprint parallelism (E4), 2026-12-30:

- Reactions of one reactor with separate `.state[F]` footprints (and separate port, action,
  watchdog and mode effects) share a level and run in parallel; the engine merges their field
  writes (`Rec.merge`). No `.state` means all of `S`. Mutations, deadlines, tardy handlers and
  `.throws` keep the priority order. Details and evidence:
  [Level-Parallel Assembly from Declared Footprints](../scheduling/level-parallel-footprints.md).
- **Deviation from LF**: LF orders all reactions of one reactor by priority. The order of two
  reactions with separate accesses is not observable, port effects still commit in priority
  order, and the causality-loop check keeps the priority edges, so the outputs equal LF's.

Cleanup and E2 status, 2026-12-30 (branch `pr8-cleanup`; the list of holes is out of date, see
"Review" below):

- **The old reaction API is removed** (see step 2b above). Every snippet in the feature documents,
  the wiki and the bully README uses the builder; the historical DSL articles got a status note
  and a mapping table ([Migration Guide](functional-dsl-migration.md)).
- **E2: the run-time effect checks stay.** The checks in `Engine.scala` `Ctx` ("does not
  declare", "not among its effects", "not among its triggers", "sets mode ... without declaring
  it") and `MutationKernel.checkDeclared` are not redundant, because the static check has holes:
  - a write to a bank member `b(i).p` (feature 011 deviation) or through `c.reactor.p` (register
    S5-3);
  - a port reached through a method call or field result (S6-2);
  - a reaction built from data by the LF `Elaborator` (`Reaction.of`, S7-3);
  - a mutation's `.connects(out)` of an own output (S7-2): it compiles, `checkDeclared` rejects it;
  - footprint writes through chained `withX` (`Rec.stray`, S7-1).
  A comment above `Ctx` names them. `RuntimeCheckSuite` (core) pins S7-2 and S7-3: each program
  compiles and fails at run time with "is not among its effects"
  ([raw](../../raw/scala/2026-12-30-static-holes-runtime-checks.md)). The owner rule "what the
  compiler checks need not be checked again" does not apply while these holes exist. A check
  could go only if every hole closed; none has a compiler fix to wait for (all are ours).
- **`MutationKernel.checkDeclared` is not covered statically**: the mutation result type is
  `Mutation[Any]` (no capture set of effects), and `.connects` cannot tell an own output from a
  child port by type.

Step 7, E6 (typed faults), 2026-12-30 (branch `pr8-features`):

- **Done: supervisors decide by exception type.** `Fault.Crashed.error` is `Thrown(text, types)`:
  plain data, the class name and superclass names (nearest first), computed in the kernel where
  it catches the exception (`Thrown.of`). `Strategy.onCrash[X](d)` (a `ClassTag` gives the JVM
  name) and `onCrashOf(name, d)` add crash rules. Precedence: the crash rule of the nearest type,
  whatever the rule order; then the `FaultKind` rule; then the default. Crash rules do not decide
  other kinds (an `Escalated` crash). `Thrown` prints as its text, so traces and goldens did not
  change.
- **Feature 013** has the rules `BodyThrowsCheckedException` (an undeclared checked exception does
  not compile: "The capability to throw exception Overheated is missing") and `CrashRuleDecides`,
  7 scenarios on both families.
- **Findings** (register S8-1, S8-2): a `.throws` file is experimental and so is every referrer
  (`@experimental` on `TypedFaultSteps`, `AllSteps`, the Typelevel `Glue`); safe code cannot make
  `java.io` exceptions, so reactors declare their own checked exceptions.
- **No LF form for crash rules**: the exporter reports them instead of dropping them.

Step 7, features 034 and 035, 2026-12-30 (branch `pr8-features`):

- **034 capability-typed reactions** (rules `BodyCapturesOnlyDeclaredElements`,
  `EffectsWithinDeclaredEffects`, `ReactorCodeIsSafe`, `UndeclaredWriteFailsAtRunTime`,
  `ReactorAtOnePlace`; 13 scenario runs per family): captured `var`, reactor method, undeclared
  port through a companion helper, `++` with an undeclared effect, `println` and `asInstanceOf`
  in safe mode do not compile; `println` outside safe mode does; a write through `c.reactor.in`
  compiles and the engine rejects it when undeclared (E2 holes, linked to "Cleanup and E2
  status" above); one reactor object as two children is an elaboration error (E7).
- **035 footprint parallelism** (rules `FootprintIsChecked`, `SeparateFootprintsShareLevel`,
  `LoopCheckKeepsPriority`, `StrayWriteFails`, invariant `ParallelEqualsSerial`; 11 scenarios
  per family): levels for separate, missing, overlapping footprints, a deadline and two connected
  reactors; the stray write; the random property on both families.
- **Kernel rules**: E5 (separation checking) is not observable by a program, so it has no rule
  (stated in the 034 spec and document); E7 is `ReactorAtOnePlace`. Nothing went to
  `features/out-of-scope.json` (it holds categories only).
- **Ported and deleted**: `FootprintParallelSuite` (all cases in 035), the compile-fail cases of
  `BuilderSuite` (in 002, 013, 034, 035) and the run-time case of `ChildConsumeSuite` (034).

Review of the whole layer, 2026-12-30 (PR 8):

Hostile probes ([raw](../../raw/scala/2026-12-30-capability-review-probes.md)) found programs that
compiled and must not. Closed in the types:

- **`View` is an `ExclusiveCapability`.** It was a plain trait, so a body could send it to a port.
- **State fields are pure.** `withX(v: T): S` returns the pure `S`, so it hides a capability in `v`.
  `Rec.of` rejects a field type with a root capability: `Option[View]`, `() => Int`, `Option[Actor]`.
- **`Focused[F]`** closes S7-1: a chained `withX` cannot leave the footprint. `F` is now a type
  constructor in `.state[F]` (`.state[X.Count]`, not `.state[X.Count[S]]`).
- **`Child`, `Bank`, `Federate` are `SharedCapability`** and their members are charged to them
  (S5-3, S6-2). New builder steps: `.on(b)(_.p)`, `.uses(b)(_.p)`, `.effects(b)(_.p)` for a bank
  and `.deletes(c)` for a mutation.
- **`Mutation[A]^{E}`**: a mutation carries the capture set of its effects; before, its result type
  was `Mutation[Any]`. `Effects` and `Rec.unsafe` have no public constructor.

What stays at run time (comment above `Ctx` in `Engine.scala`):

- elements made from data (`Elements`), other ports of a declared bank, `Reaction.of`,
  `.connects` of an own output (S7-2, S7-3);
- a hidden state field by its name (`Rec.focused`);
- a read of the view after its body, through a `LazyList` (S9-3).

Safe mode accepts randomness, wall-clock calls of `java.time`, and mutable or lazy collections in
messages (S9-2, S9-3, S9-4). The DSL's macros reject them (`SafeGaps.scala`, 2026-12-30): direct
calls in a body, and the types of ports, actions and state fields. The user hits the error at the
declaration. Helpers, type parameters and private fields are not seen
([raw](../../raw/scala/2026-12-30-nightly-recheck-and-missed-features.md)).

**Users write whole programs in safe mode** (owner requirement, 2026-12-30; it replaces the E3 rule that
entry points stay outside). `RunConfig`, `BodyTime`, `Assembly`, `Path`, `Transport`, `Runtime` and
`LfMain` are `@assumeSafe`. The macros reject a runtime in a reaction body (`SafeGaps.scala`, feature
034 `SafeCodeRunsPrograms`). `IOApp` (and zio-blocks `.block`, needed until 2027-01-01) are not ours, so safe code cannot call
them. In `runtime-typelevel` the tagged objects are in the capture-checked `Safe.scala` and inherit
from traits in `Runtime.scala`
([raw](../../raw/scala/2026-12-30-user-code-in-safe-mode.md)).

**Lesson:** a capability class in a public type is checked only if each function that gives it out
says so in its result type. `X^{}` in a result removes the check without a warning. Search the
public API for `^{}` and for a missing `^` in a review.

## See Also

- [Functional DSL and Model](functional-dsl-proposal.md): the base design (D1–D9)
- [Functional DSL: Migration Guide](functional-dsl-migration.md)
- [Capture-Checking Compiler Issues](../scala/capture-checking-compiler-issues.md)
- [Capability DSL](../scala/capability-dsl.md): the imperative design this replaces
- [Safe Mode and Capture Checking](../scala/safe-mode-and-capture-checking.md)
